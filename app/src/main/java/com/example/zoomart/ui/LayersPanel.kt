package com.example.zoomart.ui

import android.content.ClipData
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.TextView
import androidx.collection.LruCache
import androidx.appcompat.app.AlertDialog
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.example.zoomart.R
import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.LayerBlend
import com.example.zoomart.model.LayerData
import com.example.zoomart.model.ShapeData
import com.example.zoomart.model.StrokeData
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Layers panel v2 (P2.4). Per row: active radio, tappable name (rename
 * dialog), visibility checkbox, LOCK toggle (locked rows show a padlock),
 * DUPLICATE, blend-mode cycle button (Normal -> Multiply -> Screen ->
 * Overlay), Up/Dn reorder buttons, delete, and an opacity slider whose
 * release records ONE undo step (pre-drag -> released value).
 *
 * The rows section collapses behind a header chevron. Every mutation goes
 * through an undoable DrawingDocument command (P2.1) so the toolbar's
 * Undo/Redo covers layer changes too.
 *
 * Reorder is Up/Dn buttons as the MVP; true long-press drag reorder is a
 * listed gap (docs/P2_LAYERS_V2.md).
 *
 * U-overhaul: dark-glass restyle (transparent body — the FloatingPanel
 * shell supplies the scrim; light text; glass buttons with spring press
 * feedback), the chevron collapse is spring-animated, and document
 * mutations REQUEST scene repaints via
 * [ZoomableCanvasView.requestSceneRepaint] — the decoupling rule: panels
 * never call invalidate() themselves.
 */
class LayersPanel(
    context: Context,
    private val view: ZoomableCanvasView,
    private val onChanged: () -> Unit,
) : LinearLayout(context) {

    private val listContainer = LinearLayout(context).apply { orientation = VERTICAL }
    private val chevron = Button(context)
    private val headerBlendBtn = Button(context)
    private val headerOpacityLabel = TextView(context)
    private val headerOpacityTrack: ActiveOpacityTrackView

    /** P2.4: collapse state of the rows section. */
    var collapsed = false
        private set

    /** True while the rows section is expanded (test/inspection hook). */
    val rowsVisible: Boolean get() = !collapsed

    /** Pre-drag opacity of the slider being dragged (records the undo step's "before"). */
    private var pendingOpacityStart: Float? = null

    /** Persistent row holders keyed by stable LayerData.id for O(1) layer switching & minimal diffs. */
    private val rowHoldersById = HashMap<Long, LayerRowHolder>()
    private val orderedHolders = ArrayList<LayerRowHolder>()
    private val activeRowBgDrawable: Drawable by lazy {
        StudioOverlayTokens.studioCardBackground(resources.displayMetrics.density, active = true)
    }
    private val thumbnailCache = LayerThumbnailCache(maxEntries = 32)
    private var suppressNextRefresh = false
    private var lastHeaderBlendName: String? = null
    private var lastHeaderOpacityPct: Int = -1
    private var lastBoundActiveLayerIndex: Int = -1

    internal var rowCreationCountForTest: Int = 0
        private set
    internal var lastRefreshRebuiltRowViewsForTest: Boolean = false
        private set
    internal fun thumbnailCacheMissCountForTest(): Int = thumbnailCache.missCount
    internal fun thumbnailCacheHitCountForTest(): Int = thumbnailCache.hitCount

    init {
        orientation = VERTICAL
        // U-overhaul: transparent glass body — the shell provides the scrim
        setBackgroundColor(0x00000000)
        val pad = (resources.displayMetrics.density * 10).toInt()
        setPadding(pad, pad, pad, pad)

        // header: title + 11-mode Blend dropdown + collapse/expand chevron
        val d = resources.displayMetrics.density
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = context.getString(R.string.layers_title)
            textSize = 16f
            setTextColor(GlassStyle.TEXT_PRIMARY)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        headerBlendBtn.apply {
            text = context.getString(R.string.blend_fmt, LayerBlend.NORMAL.displayName)
            textSize = 11.5f
            isAllCaps = false
            minWidth = 0; minimumWidth = 0
            minHeight = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            background = StudioOverlayTokens.chipBackground(d, false, cornerDp = 8f)
            setTextColor(StudioOverlayTokens.ACCENT_AMBER)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            contentDescription = context.getString(R.string.active_layer_blend_a11y)
            setOnClickListener { showAllBlendModesPicker() }
        }
        Springs.attachPressFeedback(headerBlendBtn)
        header.addView(headerBlendBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            rightMargin = (6 * d).toInt()
        })
        chevron.apply {
            textSize = 14f
            minWidth = (48 * d).toInt()
            minimumWidth = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.collapse_layers_a11y)
            GlassStyle.button(this)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
            setOnClickListener {
                collapsed = !collapsed
                syncChevron()
                animateCollapse()
                Springs.pulse(this)
            }
        }
        Springs.attachPressFeedback(chevron)
        header.addView(chevron, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Header active-layer opacity bar (Sketchbook Tablet sleek glass track)
        val activeOpRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * d).toInt(), 0, (6 * d).toInt())
        }
        headerOpacityLabel.apply {
            text = context.getString(R.string.opacity_pct_fmt, 100)
            textSize = 11.5f
            setTextColor(GlassStyle.TEXT_SECONDARY)
        }
        headerOpacityTrack = ActiveOpacityTrackView(
            context = context,
            onStart = { pendingOpacityStart = doc().activeLayer.opacity },
            onScrub = { value01 ->
                val active = doc().activeLayer
                active.opacity = value01
                headerOpacityLabel.text = context.getString(R.string.opacity_pct_fmt, (value01 * 100f).toInt())
                view.requestSceneRepaint()
            },
            onEnd = {
                val before = pendingOpacityStart
                pendingOpacityStart = null
                if (before != null) {
                    doc().setLayerOpacity(doc().activeLayerIndex, doc().activeLayer.opacity, before)
                }
                refresh()
                onChanged()
            },
        )
        activeOpRow.addView(headerOpacityLabel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            rightMargin = (8 * d).toInt()
        })
        activeOpRow.addView(headerOpacityTrack, LayoutParams(0, (48 * d).toInt(), 1f))
        addView(activeOpRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        addView(listContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // P5 gap: long-press drag reorder for layers with tactile lift spring.
        listContainer.setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DROP -> {
                    val fromIndex = (event.localState as? Int) ?: return@setOnDragListener false
                    val toIndex = layerIndexAtY(event.y)
                    if (fromIndex != toIndex && toIndex >= 0) {
                        doc().moveLayer(fromIndex, toIndex)
                        refresh()
                        view.requestSceneRepaint()
                        onChanged()
                    }
                    true
                }
                DragEvent.ACTION_DRAG_ENDED -> {
                    for (i in 0 until listContainer.childCount) {
                        val child = listContainer.getChildAt(i)
                        if (child.scaleX != 1f || child.elevation != 0f) {
                            Springs.springScale(child, 1f)
                            child.elevation = 0f
                        }
                    }
                    true
                }
                else -> true
            }
        }

        val addButton = Button(context).apply {
            text = context.getString(R.string.add_layer_btn)
            minimumHeight = (48 * d).toInt()
            GlassStyle.button(this)
            setOnClickListener {
                doc().addLayerAboveActive()
                refresh()
                onChanged()
                Springs.pulse(this)
            }
        }
        Springs.attachPressFeedback(addButton)
        addView(addButton, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun doc(): DrawingDocument = view.viewModel.document

    /** P2.4/U3: chevron label; collapse/expand springs the rows section. */
    private fun syncChevron() {
        chevron.text = if (collapsed) "\u25BC" else "\u25B2" // down / up chevron
    }

    private fun animateCollapse() {
        if (collapsed) {
            Springs.fadeThenGone(listContainer)
        } else {
            Springs.fadeBackIn(listContainer)
        }
    }

    /** Small touch-friendly button (default Material buttons are 88dp wide). */
    private fun compactButton(label: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            textSize = 11f
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            GlassStyle.button(this)
            val d = resources.displayMetrics.density
            minimumWidth = (48 * d).toInt(); minimumHeight = (48 * d).toInt()
            contentDescription = when (label) {
                context.getString(R.string.layer_dup_short) -> context.getString(R.string.dup_layer_a11y)
                context.getString(R.string.layer_dn_short) -> context.getString(R.string.move_down_a11y)
                context.getString(R.string.layer_up_short) -> context.getString(R.string.move_up_a11y)
                context.getString(R.string.layer_x_short) -> context.getString(R.string.delete_layer_a11y)
                else -> label
            }
            setPadding((d * 12).toInt(), (d * 4).toInt(), (d * 12).toInt(), (d * 4).toInt())
            setOnClickListener { onClick(); Springs.pulse(this) }
        }

    private fun blendLabel(blend: LayerBlend): String = blend.displayName

    /** Opens a dialog exposing all 11 Sketchbook blend modes for the active layer. */
    private fun showAllBlendModesPicker() {
        val document = doc()
        val idx = document.activeLayerIndex
        val modes = LayerBlend.entries
        val names = modes.map { it.displayName }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.blend_mode_title_fmt, document.activeLayer.name))
            .setSingleChoiceItems(names, document.activeLayer.blend.ordinal) { dialog, which ->
                document.setLayerBlend(idx, modes[which])
                refresh()
                view.requestSceneRepaint()
                onChanged()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    /** P2.4: tap-the-name rename dialog (blank input keeps the old name). */
    private fun showRenameDialog(index: Int, layer: LayerData) {
        val input = EditText(context).apply {
            id = android.R.id.edit
            setText(layer.name)
            setSelection(text.length)
            hint = context.getString(R.string.layer_name_hint)
            setSingleLine()
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.rename_layer_title)
            .setView(input)
            .setPositiveButton(R.string.ok_action) { _, _ ->
                doc().renameLayer(index, input.text.toString())
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    fun refresh() {
        if (suppressNextRefresh) return
        val probeOn = com.example.zoomart.util.LatencyProbes.enabled
        val tRef0 = if (probeOn) android.os.SystemClock.elapsedRealtimeNanos() else 0L
        com.example.zoomart.util.LatencyProbes.beginTrace("ZoomArt.LayersPanel.refresh")
        syncChevron()
        val document = doc()
        val activeLayer = document.activeLayer
        val activeIdx = document.activeLayerIndex
        updateHeader(activeLayer)

        val targetVis = if (collapsed) GONE else VISIBLE
        if (listContainer.visibility != targetVis) listContainer.visibility = targetVis
        if (collapsed) {
            lastRefreshRebuiltRowViewsForTest = false
            com.example.zoomart.util.LatencyProbes.endTrace()
            if (probeOn) {
                com.example.zoomart.util.LatencyProbes.record(
                    com.example.zoomart.util.LatencyProbes.layersRefreshNs,
                    android.os.SystemClock.elapsedRealtimeNanos() - tRef0,
                )
            }
            return
        }

        val layers = document.layers
        val sameOrder = orderedHolders.size == layers.size &&
            layers.indices.all { i -> orderedHolders[i].layerId == layers[i].id }
        lastRefreshRebuiltRowViewsForTest = !sameOrder
        if (!sameOrder) {
            rebuildListOrder(layers)
        }
        for (i in 0 until layers.size) {
            orderedHolders[i].bind(i, layers[i], isActive = (i == activeIdx))
        }
        lastBoundActiveLayerIndex = activeIdx
        com.example.zoomart.util.LatencyProbes.endTrace()
        if (probeOn) {
            com.example.zoomart.util.LatencyProbes.record(
                com.example.zoomart.util.LatencyProbes.layersRefreshNs,
                android.os.SystemClock.elapsedRealtimeNanos() - tRef0,
            )
        }
    }

    private fun updateHeader(activeLayer: LayerData) {
        val blendName = activeLayer.blend.displayName
        if (blendName != lastHeaderBlendName) {
            lastHeaderBlendName = blendName
            headerBlendBtn.text = context.getString(R.string.blend_fmt, blendName)
        }
        val activePct = (activeLayer.opacity * 100f).toInt().coerceIn(0, 100)
        if (activePct != lastHeaderOpacityPct) {
            lastHeaderOpacityPct = activePct
            headerOpacityLabel.text = context.getString(R.string.opacity_pct_fmt, activePct)
            headerOpacityTrack.value01 = activeLayer.opacity
        }
    }

    /** O(1) active-layer UI highlight swap — zero view rebuild, zero thumb re-render, zero duplicate refresh(). */
    private fun refreshActiveSelectionOnly(newActiveIndex: Int) {
        val document = doc()
        val prevIdx = lastBoundActiveLayerIndex
        updateHeader(document.activeLayer)
        if (prevIdx in orderedHolders.indices && prevIdx != newActiveIndex) {
            orderedHolders[prevIdx].setActiveState(false)
        }
        if (newActiveIndex in orderedHolders.indices) {
            orderedHolders[newActiveIndex].setActiveState(true)
        }
        lastBoundActiveLayerIndex = newActiveIndex
    }

    private fun rebuildListOrder(layers: List<LayerData>) {
        val activeIds = HashSet<Long>(layers.size * 2)
        for (l in layers) activeIds.add(l.id)
        val staleIter = rowHoldersById.entries.iterator()
        while (staleIter.hasNext()) {
            val e = staleIter.next()
            if (!activeIds.contains(e.key)) {
                thumbnailCache.evictLayer(e.key)
                staleIter.remove()
            }
        }
        listContainer.removeAllViews()
        orderedHolders.clear()
        for (i in 0 until layers.size) {
            val layer = layers[i]
            val holder = rowHoldersById[layer.id] ?: createRowHolder(layer.id).also {
                rowHoldersById[layer.id] = it
                rowCreationCountForTest++
            }
            orderedHolders.add(holder)
            listContainer.addView(holder.card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            listContainer.addView(holder.opacityRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private inner class LayerRowHolder(val layerId: Long) {
        var boundIndex: Int = 0
        lateinit var boundLayer: LayerData
        var isScrubbingOpacity: Boolean = false

        private val d = resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val radio = RadioButton(context).apply {
            setOnClickListener {
                val pOn = com.example.zoomart.util.LatencyProbes.enabled
                val tClick0 = if (pOn) android.os.SystemClock.elapsedRealtimeNanos() else 0L
                val idx = boundIndex
                val document = doc()
                if (idx in document.layers.indices) {
                    document.setActiveLayer(idx)
                    refreshActiveSelectionOnly(idx)
                    view.requestSceneRepaint()
                    suppressNextRefresh = true
                    try {
                        onChanged()
                    } finally {
                        suppressNextRefresh = false
                    }
                }
                if (pOn) {
                    com.example.zoomart.util.LatencyProbes.record(
                        com.example.zoomart.util.LatencyProbes.layerSwitchClickNs,
                        android.os.SystemClock.elapsedRealtimeNanos() - tClick0,
                    )
                }
            }
        }
        val thumb = LayerThumbView(context, thumbnailCache) { !view.isDrawing }
        val nameTv = TextView(context).apply {
            setTextColor(GlassStyle.TEXT_PRIMARY)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            minimumHeight = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                val idx = boundIndex
                val document = doc()
                if (idx in document.layers.indices) {
                    showRenameDialog(idx, document.layers[idx])
                }
            }
        }
        val visibleCb = CheckBox(context).apply {
            minWidth = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            setOnClickListener {
                if (::boundLayer.isInitialized) {
                    boundLayer.isVisible = isChecked
                    lastVisible = isChecked
                    view.requestSceneRepaint()
                    onChanged()
                }
            }
        }
        val lockBtn = compactButton("") {
            val idx = boundIndex
            val document = doc()
            if (idx in document.layers.indices) {
                document.setLayerLocked(idx, !document.layers[idx].locked)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }
        }
        val alphaBtn = compactButton("") {
            val idx = boundIndex
            val document = doc()
            if (idx in document.layers.indices) {
                document.setLayerAlphaLock(idx, !document.layers[idx].alphaLock)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }
        }
        val clipBtn = compactButton("") {
            val idx = boundIndex
            val document = doc()
            if (idx in document.layers.indices) {
                document.setLayerClippingMask(idx, !document.layers[idx].clippingMask)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }
        }
        val dupBtn = compactButton(context.getString(R.string.layer_dup_short)) {
            doc().duplicateLayer(boundIndex)
            refresh()
            view.requestSceneRepaint()
            onChanged()
        }
        val blendBtn = compactButton("") {
            val idx = boundIndex
            val document = doc()
            if (idx in document.layers.indices) {
                document.setLayerBlend(idx, document.layers[idx].blend.cycled())
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }
        }
        val upBtn = compactButton(context.getString(R.string.layer_up_short)) {
            val idx = boundIndex
            doc().moveLayer(idx, idx - 1)
            refresh()
            view.requestSceneRepaint()
            onChanged()
        }.apply {
            contentDescription = context.getString(R.string.move_up_a11y)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
        }
        val dnBtn = compactButton(context.getString(R.string.layer_dn_short)) {
            val idx = boundIndex
            doc().moveLayer(idx, idx + 1)
            refresh()
            view.requestSceneRepaint()
            onChanged()
        }.apply {
            contentDescription = context.getString(R.string.move_down_a11y)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
        }
        val delBtn = compactButton(context.getString(R.string.layer_x_short)) {
            doc().removeLayer(boundIndex)
            refresh()
            view.requestSceneRepaint()
            onChanged()
        }.apply {
            contentDescription = context.getString(R.string.delete_layer_a11y)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
        }
        val card: LinearLayout
        val opacityRow: LinearLayout
        val opacitySeek = SeekBar(context).apply {
            max = 100
            minimumHeight = (48 * d).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && ::boundLayer.isInitialized) {
                        boundLayer.opacity = p / 100f // live preview, no undo entry
                        lastOpacityPct = p
                        this@LayerRowHolder.thumb.setLayerOpacityOnly(boundLayer.opacity)
                        if (boundIndex == doc().activeLayerIndex) {
                            lastHeaderOpacityPct = p
                            headerOpacityLabel.text = context.getString(R.string.opacity_pct_fmt, p)
                            headerOpacityTrack.value01 = boundLayer.opacity
                        }
                        view.requestSceneRepaint()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    isScrubbingOpacity = true
                    if (::boundLayer.isInitialized) pendingOpacityStart = boundLayer.opacity
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isScrubbingOpacity = false
                    val before = pendingOpacityStart
                    pendingOpacityStart = null
                    if (before != null && ::boundLayer.isInitialized) {
                        doc().setLayerOpacity(boundIndex, boundLayer.opacity, before)
                    }
                    onChanged()
                }
            })
        }

        private var lastActive: Boolean? = null
        private var lastRawName: String? = null
        private var lastDisplayName: String? = null
        private var lastVisible: Boolean? = null
        private var lastLocked: Boolean? = null
        private var lastAlphaLock: Boolean? = null
        private var lastClipping: Boolean? = null
        private var lastBlend: LayerBlend? = null
        private var lastOpacityPct: Int = -1

        init {
            row.addView(radio, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            row.addView(thumb, LayoutParams((34 * d).toInt(), (34 * d).toInt()).apply {
                rightMargin = (8 * d).toInt()
            })
            row.setOnLongClickListener {
                row.tag = boundIndex
                Springs.tick(row)
                Springs.springScale(row, 1.03f, stiffness = 520f, damping = 0.72f)
                row.elevation = 6f * d
                val clip = ClipData("layer", arrayOf("text/plain"), ClipData.Item(""))
                row.startDragAndDrop(clip, View.DragShadowBuilder(row), boundIndex, 0)
                true
            }
            row.addView(nameTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            row.addView(visibleCb, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            val actions = LinearLayout(context).apply { orientation = HORIZONTAL }
            actions.addView(lockBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            actions.addView(alphaBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            actions.addView(clipBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            actions.addView(dupBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            actions.addView(blendBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            actions.addView(upBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            actions.addView(dnBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            actions.addView(delBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            card = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                addView(
                    HorizontalScrollView(context).apply { addView(actions) },
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
                )
            }

            opacityRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = context.getString(R.string.layer_opacity_inline)
                    setTextColor(GlassStyle.TEXT_SECONDARY)
                }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                addView(opacitySeek, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
        }

        fun setActiveState(isActive: Boolean) {
            if (lastActive == isActive) return
            lastActive = isActive
            radio.isChecked = isActive
            row.background = if (isActive) activeRowBgDrawable else null
        }

        fun bind(index: Int, layer: LayerData, isActive: Boolean) {
            boundIndex = index
            boundLayer = layer
            setActiveState(isActive)

            if (lastRawName != layer.name) {
                lastRawName = layer.name
                radio.contentDescription = context.getString(R.string.activate_layer_a11y, layer.name)
                nameTv.contentDescription = context.getString(R.string.rename_layer_a11y, layer.name)
                alphaBtn.contentDescription = context.getString(R.string.layer_alpha_lock_a11y, layer.name)
                clipBtn.contentDescription = context.getString(R.string.layer_clip_a11y, layer.name)
                visibleCb.contentDescription = context.getString(R.string.visibility_layer_a11y, layer.name)
                opacitySeek.contentDescription = context.getString(
                    R.string.slider_a11y_fmt,
                    layer.name + " " + context.getString(R.string.atelier_opacity),
                )
            }

            val flags = if (!layer.clippingMask && !layer.locked && !layer.alphaLock) {
                ""
            } else {
                buildString {
                    if (layer.clippingMask) append("↳ ")
                    if (layer.locked) append("\uD83D\uDD12 ")
                    if (layer.alphaLock) append("α ")
                }
            }
            val displayName = flags + layer.name +
                if (layer.strokes.isEmpty()) "" else " (" + layer.strokes.size + ")"
            if (displayName != lastDisplayName) {
                lastDisplayName = displayName
                nameTv.text = displayName
            }

            if (lastVisible != layer.isVisible) {
                lastVisible = layer.isVisible
                visibleCb.isChecked = layer.isVisible
            }
            if (lastLocked != layer.locked) {
                lastLocked = layer.locked
                lockBtn.text = context.getString(if (layer.locked) R.string.layer_unlock else R.string.layer_lock)
            }
            if (lastAlphaLock != layer.alphaLock) {
                lastAlphaLock = layer.alphaLock
                alphaBtn.text = context.getString(if (layer.alphaLock) R.string.layer_alpha_on else R.string.layer_alpha_lock)
            }
            if (lastClipping != layer.clippingMask) {
                lastClipping = layer.clippingMask
                clipBtn.text = context.getString(if (layer.clippingMask) R.string.layer_clip_on else R.string.layer_clip)
            }
            if (lastBlend != layer.blend) {
                lastBlend = layer.blend
                val label = blendLabel(layer.blend)
                blendBtn.text = label
                blendBtn.contentDescription = context.getString(R.string.blend_fmt, label)
            }
            val pct = (layer.opacity * 100f).toInt()
            if (pct != lastOpacityPct && !isScrubbingOpacity) {
                lastOpacityPct = pct
                opacitySeek.progress = pct
            }
            thumb.bindLayer(layer)
        }
    }

    private fun createRowHolder(layerId: Long): LayerRowHolder = LayerRowHolder(layerId)

    /** P5 gap: given a Y coordinate in listContainer space, return the index
     *  of the layer row closest to it (rows are at even child indices; opacity
     *  rows are at odd indices). */
    private fun layerIndexAtY(y: Float): Int {
        val count = listContainer.childCount
        var bestLayer = -1
        var bestDist = Float.MAX_VALUE
        for (i in 0 until count step 2) {
            val child = listContainer.getChildAt(i)
            val center = (child.top + child.bottom) / 2f
            val dist = abs(y - center)
            if (dist < bestDist) {
                bestDist = dist
                bestLayer = i / 2
            }
        }
        return bestLayer.coerceIn(0, listContainer.childCount / 2 - 1)
    }

    internal class LayerThumbnailCache(maxEntries: Int = 32) {
        data class ThumbKey(
            val layerId: Long,
            val contentRevision: Long,
            val width: Int,
            val height: Int,
        )

        private data class CachedEntry(
            val key: ThumbKey,
            val bitmap: Bitmap,
        )

        private val lru = LruCache<ThumbKey, Bitmap>(maxEntries)
        private val latestByLayer = HashMap<Long, Bitmap>()
        private val inFlight = HashSet<ThumbKey>()
        private val mainHandler = Handler(Looper.getMainLooper())
        private val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "layer-thumb-worker").apply { isDaemon = true }
        }

        @Volatile
        var missCount: Int = 0
            private set

        @Volatile
        var hitCount: Int = 0
            private set

        @Synchronized
        fun getCached(key: ThumbKey): Bitmap? {
            val bmp = lru.get(key)
            if (bmp != null && !bmp.isRecycled) {
                hitCount++
                return bmp
            }
            return null
        }

        @Synchronized
        fun latestForLayer(layerId: Long): Bitmap? =
            latestByLayer[layerId]?.takeIf { !it.isRecycled }

        @Synchronized
        fun evictLayer(layerId: Long) {
            latestByLayer.remove(layerId)
            val snapshotKeys = lru.snapshot().keys
            for (k in snapshotKeys) {
                if (k.layerId == layerId) {
                    lru.remove(k)
                }
            }
        }

        fun requestRenderAsync(
            key: ThumbKey,
            density: Float,
            allStrokesBoundsSource: List<StrokeData>,
            lastShapesBoundsSource: List<ShapeData>,
            canRunNow: () -> Boolean,
            onReady: () -> Unit,
        ) {
            synchronized(this) {
                val existing = lru.get(key)
                if (existing != null && !existing.isRecycled) return
                if (!inFlight.add(key)) return
                missCount++
            }
            if (!canRunNow()) {
                synchronized(this) { inFlight.remove(key) }
                mainHandler.postDelayed({ onReady() }, 48L)
                return
            }
            val strokesSnap = ArrayList(allStrokesBoundsSource)
            val shapesSnap = ArrayList(lastShapesBoundsSource)
            executor.execute {
                try {
                    val bmp = renderThumbnailBitmap(key.width, key.height, density, strokesSnap, shapesSnap)
                    synchronized(this@LayerThumbnailCache) {
                        lru.put(key, bmp)
                        latestByLayer[key.layerId] = bmp
                        inFlight.remove(key)
                    }
                    mainHandler.post(onReady)
                } catch (_: Throwable) {
                    synchronized(this@LayerThumbnailCache) {
                        inFlight.remove(key)
                    }
                }
            }
        }

        companion object {
            fun renderThumbnailBitmap(
                w: Int,
                h: Int,
                density: Float,
                allStrokes: List<StrokeData>,
                allShapes: List<ShapeData>,
            ): Bitmap {
                val bmp = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                if (allStrokes.isNotEmpty() || allShapes.isNotEmpty()) {
                    var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
                    var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
                    for (i in 0 until allStrokes.size) {
                        val s = allStrokes[i]
                        if (s.points.isEmpty()) continue
                        minX = minOf(minX, s.minX); maxX = maxOf(maxX, s.maxX)
                        minY = minOf(minY, s.minY); maxY = maxOf(maxY, s.maxY)
                    }
                    for (i in 0 until allShapes.size) {
                        val b = allShapes[i].bbox()
                        minX = minOf(minX, b[0]); minY = minOf(minY, b[1])
                        maxX = maxOf(maxX, b[2]); maxY = maxOf(maxY, b[3])
                    }
                    if (maxX > minX || maxY > minY) {
                        val pad = 4f * density
                        val spanX = (maxX - minX).coerceAtLeast(1f)
                        val spanY = (maxY - minY).coerceAtLeast(1f)
                        val sc = minOf((w - pad * 2) / spanX, (h - pad * 2) / spanY)
                        val ox = (w - spanX * sc) * 0.5f - minX * sc
                        val oy = (h - spanY * sc) * 0.5f - minY * sc
                        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeCap = Paint.Cap.ROUND
                            strokeWidth = 1.6f * density
                        }
                        val strokeStart = (allStrokes.size - 24).coerceAtLeast(0)
                        for (si in strokeStart until allStrokes.size) {
                            val s = allStrokes[si]
                            if (s.points.size < 2) continue
                            strokePaint.color = s.brush.color
                            strokePaint.alpha = (s.brush.opacity * 255f).toInt().coerceIn(40, 255)
                            for (i in 1 until s.points.size) {
                                canvas.drawLine(
                                    s.points[i - 1].x * sc + ox, s.points[i - 1].y * sc + oy,
                                    s.points[i].x * sc + ox, s.points[i].y * sc + oy,
                                    strokePaint,
                                )
                            }
                        }
                        val shapeStart = (allShapes.size - 12).coerceAtLeast(0)
                        for (shi in shapeStart until allShapes.size) {
                            val sh = allShapes[shi]
                            strokePaint.color = if (sh.fillOn) sh.fillColor else sh.outlineColor
                            strokePaint.alpha = 255
                            canvas.drawRect(
                                minOf(sh.x0, sh.x1) * sc + ox, minOf(sh.y0, sh.y1) * sc + oy,
                                maxOf(sh.x0, sh.x1) * sc + ox, maxOf(sh.y0, sh.y1) * sc + oy,
                                strokePaint,
                            )
                        }
                    }
                }
                return bmp
            }
        }
    }

    /** Lightweight miniature thumbnail preview for each layer row backed by async revision cache. */
    private class LayerThumbView(
        context: Context,
        private val cache: LayerThumbnailCache,
        private val canRenderAsync: () -> Boolean,
    ) : View(context) {
        private val d = resources.displayMetrics.density
        private val checkerA = Paint().apply { color = 0xFF12363D.toInt() }
        private val checkerB = Paint().apply { color = 0xFF0C262B.toInt() }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * d
            color = StudioOverlayTokens.PANEL_BORDER
        }
        private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

        private var layerRef: LayerData? = null
        private var boundLayerId: Long = -1L
        private var boundRevision: Long = -1L
        private var boundOpacity: Float = 1f

        fun bindLayer(layer: LayerData) {
            val changedContent = boundLayerId != layer.id || boundRevision != layer.contentRevision
            val changedOpacity = abs(boundOpacity - layer.opacity) > 0.005f
            layerRef = layer
            boundLayerId = layer.id
            boundRevision = layer.contentRevision
            boundOpacity = layer.opacity
            if (changedContent || changedOpacity) {
                invalidate()
            }
        }

        fun setLayerOpacityOnly(opacity: Float) {
            if (abs(boundOpacity - opacity) > 0.005f) {
                boundOpacity = opacity
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val probeOn = com.example.zoomart.util.LatencyProbes.enabled
            val t0 = if (probeOn) android.os.SystemClock.elapsedRealtimeNanos() else 0L
            val w = width.toFloat(); val h = height.toFloat()
            val cell = (6 * d).coerceAtLeast(3f)
            var y = 0f; var rowIdx = 0
            while (y < h) {
                var x = 0f; var colIdx = 0
                while (x < w) {
                    canvas.drawRect(x, y, (x + cell).coerceAtMost(w), (y + cell).coerceAtMost(h),
                        if ((rowIdx + colIdx) % 2 == 0) checkerA else checkerB)
                    x += cell; colIdx++
                }
                y += cell; rowIdx++
            }

            val layer = layerRef
            if (layer != null && width > 0 && height > 0) {
                val key = LayerThumbnailCache.ThumbKey(layer.id, layer.contentRevision, width, height)
                val cached = cache.getCached(key)
                val toDraw = cached ?: cache.latestForLayer(layer.id)
                if (toDraw != null) {
                    bitmapPaint.alpha = (boundOpacity * 255f).toInt().coerceIn(40, 255)
                    canvas.drawBitmap(toDraw, 0f, 0f, bitmapPaint)
                }
                if (cached == null) {
                    cache.requestRenderAsync(
                        key = key,
                        density = d,
                        allStrokesBoundsSource = layer.strokes,
                        lastShapesBoundsSource = layer.shapes,
                        canRunNow = canRenderAsync,
                    ) {
                        if (isAttachedToWindow &&
                            boundLayerId == layer.id &&
                            boundRevision == layer.contentRevision
                        ) {
                            invalidate()
                        }
                    }
                }
            }
            canvas.drawRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, borderPaint)
            if (probeOn) {
                com.example.zoomart.util.LatencyProbes.record(
                    com.example.zoomart.util.LatencyProbes.layerThumbDrawNs,
                    android.os.SystemClock.elapsedRealtimeNanos() - t0,
                )
            }
        }
    }

    /** Sleek dark-glass active-layer opacity scrubber track in the Layers header. */
    private class ActiveOpacityTrackView(
        context: Context,
        private val onStart: () -> Unit,
        private val onScrub: (Float) -> Unit,
        private val onEnd: () -> Unit,
    ) : View(context) {
        private val d = resources.displayMetrics.density
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = StudioOverlayTokens.PANEL_BORDER
            style = Paint.Style.FILL
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = StudioOverlayTokens.ACCENT_AMBER
            style = Paint.Style.FILL
        }
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = StudioOverlayTokens.TEXT_PRIMARY
            style = Paint.Style.FILL
        }

        var value01: Float = 1f
            set(value) {
                field = value.coerceIn(0f, 1f)
                ViewCompat.setStateDescription(this, context.getString(R.string.opacity_pct_fmt, (field * 100f).toInt()))
                invalidate()
            }

        init {
            isFocusable = true
            contentDescription = context.getString(R.string.active_layer_opacity_a11y)
            ViewCompat.setStateDescription(this, context.getString(R.string.opacity_pct_fmt, (value01 * 100f).toInt()))
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                    info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
                    info.rangeInfo = AccessibilityNodeInfoCompat.RangeInfoCompat.obtain(
                        AccessibilityNodeInfoCompat.RangeInfoCompat.RANGE_TYPE_PERCENT,
                        0f, 100f, value01 * 100f
                    )
                }

                override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                    when (action) {
                        AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD -> {
                            onStart()
                            val next = (value01 + 0.05f).coerceIn(0f, 1f)
                            value01 = next
                            onScrub(next)
                            onEnd()
                            return true
                        }
                        AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD -> {
                            onStart()
                            val next = (value01 - 0.05f).coerceIn(0f, 1f)
                            value01 = next
                            onScrub(next)
                            onEnd()
                            return true
                        }
                    }
                    return super.performAccessibilityAction(host, action, args)
                }
            })
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val pad = 7f * d
            val cy = h * 0.5f
            val r = 2.5f * d
            val leftX = pad
            val rightX = (w - pad).coerceAtLeast(leftX + 1f)
            val thumbX = leftX + (rightX - leftX) * value01
            canvas.drawRoundRect(leftX, cy - r, rightX, cy + r, r, r, trackPaint)
            canvas.drawRoundRect(leftX, cy - r, thumbX, cy + r, r, r, fillPaint)
            canvas.drawCircle(thumbX, cy, 6f * d, thumbPaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val pad = 7f * d
            val span = (width - pad * 2f).coerceAtLeast(1f)
            val v = ((event.x - pad) / span).coerceIn(0f, 1f)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onStart()
                    value01 = v
                    onScrub(v)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    value01 = v
                    onScrub(v)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    value01 = v
                    onScrub(v)
                    onEnd()
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return false
        }
    }
}
