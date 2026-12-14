package com.example.zoomart.ui

import android.content.ClipData
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.example.zoomart.R
import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.LayerBlend
import com.example.zoomart.model.LayerData
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens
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
        syncChevron()
        val document = doc()
        val activeLayer = document.activeLayer
        headerBlendBtn.text = context.getString(R.string.blend_fmt, activeLayer.blend.displayName)
        val activePct = (activeLayer.opacity * 100f).toInt().coerceIn(0, 100)
        headerOpacityLabel.text = context.getString(R.string.opacity_pct_fmt, activePct)
        headerOpacityTrack.value01 = activeLayer.opacity

        listContainer.visibility = if (collapsed) GONE else VISIBLE
        listContainer.removeAllViews()
        if (collapsed) return

        val d = resources.displayMetrics.density
        document.layers.forEachIndexed { index, layer ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            if (index == document.activeLayerIndex) {
                row.background = StudioOverlayTokens.studioCardBackground(d, active = true)
            }

            row.addView(RadioButton(context).apply {
                contentDescription = context.getString(R.string.activate_layer_a11y, layer.name)
                isChecked = index == document.activeLayerIndex
                setOnClickListener {
                    document.setActiveLayer(index)
                    refresh()
                    onChanged()
                }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            // Miniature live layer preview thumbnail
            row.addView(LayerThumbView(context, layer), LayoutParams((34 * d).toInt(), (34 * d).toInt()).apply {
                rightMargin = (8 * d).toInt()
            })

            // P5 gap: long-press on a row starts a drag reorder with tactile lift.
            row.setOnLongClickListener {
                row.tag = index
                Springs.tick(row)
                Springs.springScale(row, 1.03f, stiffness = 520f, damping = 0.72f)
                row.elevation = 6f * d
                val clip = ClipData("layer", arrayOf("text/plain"), ClipData.Item(""))
                row.startDragAndDrop(clip, View.DragShadowBuilder(row), index, 0)
                true
            }

            row.addView(TextView(context).apply {
                val flags = buildString {
                    if (layer.clippingMask) append("↳ ")
                    if (layer.locked) append("\uD83D\uDD12 ")
                    if (layer.alphaLock) append("α ")
                }
                text = flags + layer.name +
                    if (layer.strokes.isEmpty()) "" else " (" + layer.strokes.size + ")"
                setTextColor(GlassStyle.TEXT_PRIMARY)
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                minimumHeight = (48 * resources.displayMetrics.density).toInt(); gravity = Gravity.CENTER_VERTICAL
                contentDescription = context.getString(R.string.rename_layer_a11y, layer.name)
                minHeight = (48 * resources.displayMetrics.density).toInt()
                setOnClickListener { showRenameDialog(index, layer) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

            row.addView(CheckBox(context).apply {
                contentDescription = context.getString(R.string.visibility_layer_a11y, layer.name)
                minWidth = (48 * resources.displayMetrics.density).toInt()
                minHeight = (48 * resources.displayMetrics.density).toInt()
                isChecked = layer.isVisible
                setOnClickListener {
                    layer.isVisible = isChecked
                    view.requestSceneRepaint()
                    onChanged()
                }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            val actions = LinearLayout(context).apply { orientation = HORIZONTAL }
            actions.addView(compactButton(context.getString(if (layer.locked) R.string.layer_unlock else R.string.layer_lock)) {
                doc().setLayerLocked(index, !layer.locked)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            actions.addView(compactButton(context.getString(if (layer.alphaLock) R.string.layer_alpha_on else R.string.layer_alpha_lock)) {
                doc().setLayerAlphaLock(index, !layer.alphaLock)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }.apply { contentDescription = context.getString(R.string.layer_alpha_lock_a11y, layer.name) },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            actions.addView(compactButton(context.getString(if (layer.clippingMask) R.string.layer_clip_on else R.string.layer_clip)) {
                doc().setLayerClippingMask(index, !layer.clippingMask)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }.apply { contentDescription = context.getString(R.string.layer_clip_a11y, layer.name) },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            actions.addView(compactButton(context.getString(R.string.layer_dup_short)) {
                doc().duplicateLayer(index)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }.apply { contentDescription = context.getString(R.string.dup_layer_a11y) },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            actions.addView(compactButton(blendLabel(layer.blend)) {
                doc().setLayerBlend(index, layer.blend.cycled())
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }.apply { contentDescription = context.getString(R.string.blend_fmt, blendLabel(layer.blend)) },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            actions.addView(compactButton(context.getString(R.string.layer_up_short)) {
                doc().moveLayer(index, index - 1)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }.apply {
                contentDescription = context.getString(R.string.move_up_a11y)
                setTextColor(StudioOverlayTokens.ICON_CYAN)
            },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            actions.addView(compactButton(context.getString(R.string.layer_dn_short)) {
                doc().moveLayer(index, index + 1)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }.apply {
                contentDescription = context.getString(R.string.move_down_a11y)
                setTextColor(StudioOverlayTokens.ICON_CYAN)
            },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            actions.addView(compactButton(context.getString(R.string.layer_x_short)) {
                doc().removeLayer(index)
                refresh()
                view.requestSceneRepaint()
                onChanged()
            }.apply {
                contentDescription = context.getString(R.string.delete_layer_a11y)
                setTextColor(StudioOverlayTokens.ICON_CYAN)
            },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            val card=LinearLayout(context).apply {
                orientation=VERTICAL
                addView(row,LayoutParams(-1,-2))
                addView(android.widget.HorizontalScrollView(context).apply { addView(actions) },LayoutParams(-1,-2))
            }
            listContainer.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            val opacityRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            opacityRow.addView(TextView(context).apply {
                text = context.getString(R.string.layer_opacity_inline)
                setTextColor(GlassStyle.TEXT_SECONDARY)
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            opacityRow.addView(SeekBar(context).apply {
                max = 100
                progress = (layer.opacity * 100f).toInt()
                minimumHeight = (48 * resources.displayMetrics.density).toInt()
                contentDescription = context.getString(R.string.slider_a11y_fmt, layer.name + " " + context.getString(R.string.atelier_opacity))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        if (fromUser) {
                            layer.opacity = p / 100f // live preview, no undo entry
                            view.requestSceneRepaint()
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {
                        pendingOpacityStart = layer.opacity
                    }
                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        val before = pendingOpacityStart
                        pendingOpacityStart = null
                        if (before != null) {
                            // P2.1: one undoable step per drag (before -> released)
                            doc().setLayerOpacity(index, layer.opacity, before)
                        }
                        onChanged()
                    }
                })
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            listContainer.addView(opacityRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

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

    /** Lightweight miniature thumbnail preview for each layer row. */
    private class LayerThumbView(
        context: Context,
        private val layer: LayerData,
    ) : View(context) {
        private val d = resources.displayMetrics.density
        private val checkerA = Paint().apply { color = 0xFF12363D.toInt() }
        private val checkerB = Paint().apply { color = 0xFF0C262B.toInt() }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * d
            color = StudioOverlayTokens.PANEL_BORDER
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 1.6f * d
        }

        override fun onDraw(canvas: Canvas) {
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

            if (layer.strokes.isNotEmpty() || layer.shapes.isNotEmpty()) {
                var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
                var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
                for (s in layer.strokes) {
                    if (s.points.isEmpty()) continue
                    minX = minOf(minX, s.minX); maxX = maxOf(maxX, s.maxX)
                    minY = minOf(minY, s.minY); maxY = maxOf(maxY, s.maxY)
                }
                for (sh in layer.shapes) {
                    val b = sh.bbox()
                    minX = minOf(minX, b[0]); minY = minOf(minY, b[1])
                    maxX = maxOf(maxX, b[2]); maxY = maxOf(maxY, b[3])
                }
                if (maxX > minX || maxY > minY) {
                    val pad = 4f * d
                    val spanX = (maxX - minX).coerceAtLeast(1f)
                    val spanY = (maxY - minY).coerceAtLeast(1f)
                    val sc = minOf((w - pad * 2) / spanX, (h - pad * 2) / spanY)
                    val ox = (w - spanX * sc) * 0.5f - minX * sc
                    val oy = (h - spanY * sc) * 0.5f - minY * sc
                    for (s in layer.strokes.takeLast(24)) {
                        if (s.points.size < 2) continue
                        strokePaint.color = s.brush.color
                        strokePaint.alpha = (s.brush.opacity * layer.opacity * 255f).toInt().coerceIn(40, 255)
                        for (i in 1 until s.points.size) {
                            canvas.drawLine(
                                s.points[i - 1].x * sc + ox, s.points[i - 1].y * sc + oy,
                                s.points[i].x * sc + ox, s.points[i].y * sc + oy,
                                strokePaint,
                            )
                        }
                    }
                    for (sh in layer.shapes.takeLast(12)) {
                        strokePaint.color = if (sh.fillOn) sh.fillColor else sh.outlineColor
                        strokePaint.alpha = (layer.opacity * 255f).toInt().coerceIn(60, 255)
                        canvas.drawRect(
                            minOf(sh.x0, sh.x1) * sc + ox, minOf(sh.y0, sh.y1) * sc + oy,
                            maxOf(sh.x0, sh.x1) * sc + ox, maxOf(sh.y0, sh.y1) * sc + oy,
                            strokePaint,
                        )
                    }
                }
            }
            canvas.drawRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, borderPaint)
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
