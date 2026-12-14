package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.example.zoomart.R
import com.example.zoomart.model.BrushPreset
import com.example.zoomart.model.QuickToolsConfig
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens

/**
 * Floating dark-glass Quick Tools & Favorites popover anchored to the top pill's
 * Quick Tools button. Surfaces:
 *  - Pinned Favorites shelf (tap to activate, unpin, drag-and-drop & up/down reorder)
 *  - Dynamically ranked Recent & Frequent tools with configurable count (4..8)
 *  - Secondary unobtrusive access to Custom Brush Studio & Customize HUD
 */
class QuickToolsPopoverView(
    context: Context,
    private val onSelectPreset: (BrushPreset) -> Unit,
    private val onOpenBrushStudio: () -> Unit,
    private val onOpenCustomizeHud: () -> Unit,
    private val onConfigChanged: (QuickToolsConfig) -> Unit,
) : FrameLayout(context) {

    private val d = resources.displayMetrics.density
    private val card: LinearLayout
    private val bodyScroll: ScrollView
    private val pinnedContainer: LinearLayout
    private val recentContainer: LinearLayout
    private val countLabel: TextView
    private var anchorView: View? = null
    private var scrimDownActive = false

    var config: QuickToolsConfig = QuickToolsConfig()
        private set

    var availablePresets: List<BrushPreset> = emptyList()
        private set

    var activePresetId: String = ""
        private set

    val isOpen: Boolean get() = visibility == VISIBLE

    init {
        visibility = GONE
        isClickable = true
        setBackgroundColor(0x440D0C0B)
        setOnClickListener { close() }

        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = StudioOverlayTokens.studioModalBackground(d)
            GlassStyle.applySpatialElevation(this, GlassStyle.Z_FLOATING_PANEL, cornerRadiusDp = 18f)
            val p = (12 * d).toInt()
            setPadding(p, (10 * d).toInt(), p, (10 * d).toInt())
            isClickable = true
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.paneTitle = context.getString(R.string.quick_tools_title)
                }
            })
        }

        // ----- Header -----
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(context).apply {
            text = context.getString(R.string.quick_tools_title)
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            ViewCompat.setAccessibilityHeading(this, true)
        }
        val customizeBtn = smallIconChip("⚙", context.getString(R.string.quick_tools_customize_a11y)) {
            close()
            onOpenCustomizeHud()
        }
        val closeBtn = smallIconChip("✕", context.getString(R.string.quick_tools_close_a11y)) {
            close()
        }
        header.addView(titleTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(customizeBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (4 * d).toInt()
        })
        header.addView(closeBtn)
        card.addView(header)

        // ----- Scrollable Body (Pinned Favorites + Recent/Frequent) -----
        val scrollBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val pinnedHeader = TextView(context).apply {
            text = context.getString(R.string.quick_tools_pinned_header)
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.ACCENT_TEAL)
            setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
            ViewCompat.setAccessibilityHeading(this, true)
        }
        scrollBody.addView(pinnedHeader)
        pinnedContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scrollBody.addView(pinnedContainer)

        val recentHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * d).toInt(), 0, (4 * d).toInt())
        }
        val recentHeader = TextView(context).apply {
            text = context.getString(R.string.quick_tools_recent_header)
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.ACCENT_AMBER)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        val decBtn = smallIconChip("−", context.getString(R.string.quick_tools_recent_dec_a11y)) {
            val next = config.withRecentCount(config.recentCount - 1)
            updateData(next, availablePresets, activePresetId)
            onConfigChanged(next)
        }
        countLabel = TextView(context).apply {
            text = context.getString(R.string.quick_tools_recent_count_fmt, config.recentCount)
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
            setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0)
        }
        val incBtn = smallIconChip("+", context.getString(R.string.quick_tools_recent_inc_a11y)) {
            val next = config.withRecentCount(config.recentCount + 1)
            updateData(next, availablePresets, activePresetId)
            onConfigChanged(next)
        }
        recentHeaderRow.addView(recentHeader, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        recentHeaderRow.addView(decBtn)
        recentHeaderRow.addView(countLabel)
        recentHeaderRow.addView(incBtn)
        scrollBody.addView(recentHeaderRow)

        recentContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scrollBody.addView(recentContainer)

        bodyScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            addView(scrollBody)
        }
        card.addView(bodyScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ----- Secondary Footer: Edit / Brush Studio -----
        val studioBtn = Button(context).apply {
            text = context.getString(R.string.quick_tools_edit_studio)
            textSize = 12.5f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            background = StudioOverlayTokens.chipBackground(d, false, cornerDp = 10f)
            setTextColor(StudioOverlayTokens.ACCENT_TEAL)
            setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                close()
                onOpenBrushStudio()
            }
        }
        card.addView(studioBtn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = (8 * d).toInt()
        })

        val dm = resources.displayMetrics
        val initW = computeCardWidth(dm.widthPixels)
        addView(card, LayoutParams(initW, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
    }

    fun updateData(
        newConfig: QuickToolsConfig,
        presets: List<BrushPreset>,
        currentActivePresetId: String,
    ) {
        config = newConfig.normalized()
        availablePresets = presets
        activePresetId = currentActivePresetId
        countLabel.text = context.getString(R.string.quick_tools_recent_count_fmt, config.recentCount)
        rebuildLists()
    }

    fun openAnchored(anchor: View?, parentW: Int = width, parentH: Int = height) {
        anchorView = anchor
        rebuildLists()
        visibility = VISIBLE
        adaptToViewport(
            parentW.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels,
            parentH.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels,
        )
        Springs.showPopFromAnchor(card, 0f, -12f * d)
        post {
            val pw = (parent as? View)?.width ?: width
            val ph = (parent as? View)?.height ?: height
            if (pw > 0 && ph > 0) adaptToViewport(pw, ph)
        }
    }

    fun close() {
        visibility = GONE
        anchorView = null
    }

    fun adaptToViewport(viewportW: Int, viewportH: Int) {
        if (viewportW <= 0 || viewportH <= 0) return
        val cardW = computeCardWidth(viewportW)
        val maxBodyH = computeBodyMaxHeight(viewportH)
        val scrollLp = bodyScroll.layoutParams
        if (scrollLp != null && scrollLp.height != maxBodyH) {
            scrollLp.height = maxBodyH
            bodyScroll.layoutParams = scrollLp
        }
        val lp = (card.layoutParams as? LayoutParams)
            ?: LayoutParams(cardW, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
        lp.width = cardW
        lp.gravity = Gravity.TOP or Gravity.START

        val margin = (10 * d).toInt()
        val estCardH = card.measuredHeight.takeIf { it > 0 } ?: minOf(viewportH - margin * 2, (420 * d).toInt())
        var targetLeft = (viewportW - cardW) / 2
        var targetTop = (58 * d).toInt()

        val anchor = anchorView
        if (anchor != null && anchor.isAttachedToWindow) {
            val anchorLoc = IntArray(2)
            val overlayLoc = IntArray(2)
            anchor.getLocationInWindow(anchorLoc)
            this.getLocationInWindow(overlayLoc)
            val ax = anchorLoc[0] - overlayLoc[0]
            val ay = anchorLoc[1] - overlayLoc[1]
            targetLeft = ax + anchor.width / 2 - cardW / 2
            val belowY = ay + anchor.height + (8 * d).toInt()
            targetTop = if (belowY + estCardH <= viewportH - margin) {
                belowY
            } else {
                (ay - estCardH - (8 * d).toInt()).coerceAtLeast(margin)
            }
        }
        val maxLeft = (viewportW - cardW - margin).coerceAtLeast(0)
        val maxTop = (viewportH - estCardH - margin).coerceAtLeast(0)
        val clampedLeft = targetLeft.coerceIn(margin.coerceAtMost(maxLeft), maxLeft)
        lp.leftMargin = 0
        lp.marginStart = if (layoutDirection == LAYOUT_DIRECTION_RTL) {
            (viewportW - cardW - clampedLeft).coerceAtLeast(0)
        } else {
            clampedLeft
        }
        lp.topMargin = targetTop.coerceIn(margin.coerceAtMost(maxTop), maxTop)
        card.layoutParams = lp
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) adaptToViewport(w, h)
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (visibility == VISIBLE) return true
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scrimDownActive = true
                return true
            }
            MotionEvent.ACTION_MOVE -> return true
            MotionEvent.ACTION_UP -> {
                if (scrimDownActive) {
                    scrimDownActive = false
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                scrimDownActive = false
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun computeCardWidth(viewportW: Int): Int {
        val margin = (20 * d).toInt()
        val avail = (viewportW - margin).coerceAtLeast((220 * d).toInt().coerceAtMost(viewportW))
        return minOf((360 * d).toInt(), avail)
    }

    private fun computeBodyMaxHeight(viewportH: Int): Int =
        minOf((320 * d).toInt(), (viewportH * 0.52f).toInt().coerceAtLeast((140 * d).toInt()))

    private fun rebuildLists() {
        val byId = availablePresets.associateBy { it.id }
        pinnedContainer.removeAllViews()
        val pinnedList = config.pinnedPresetIds.mapNotNull { byId[it] }
        if (pinnedList.isEmpty()) {
            pinnedContainer.addView(TextView(context).apply {
                text = context.getString(R.string.quick_tools_no_pins)
                textSize = 11.5f
                setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
                setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            })
        } else {
            pinnedList.forEachIndexed { idx, preset ->
                pinnedContainer.addView(
                    buildPresetRow(
                        preset = preset,
                        isPinnedSection = true,
                        index = idx,
                        total = pinnedList.size,
                    ),
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = (4 * d).toInt()
                    },
                )
            }
        }

        recentContainer.removeAllViews()
        val recentList = config.rankedRecentAndFrequent(availablePresets)
        recentList.forEachIndexed { idx, preset ->
            recentContainer.addView(
                buildPresetRow(
                    preset = preset,
                    isPinnedSection = false,
                    index = idx,
                    total = recentList.size,
                ),
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (4 * d).toInt()
                },
            )
        }
    }

    private fun buildPresetRow(
        preset: BrushPreset,
        isPinnedSection: Boolean,
        index: Int,
        total: Int,
    ): LinearLayout {
        val selected = preset.id == activePresetId
        val pinned = config.isPinned(preset.id)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (48 * d).toInt()
            background = StudioOverlayTokens.studioCardBackground(d, selected)
            setPadding((8 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
            contentDescription = context.getString(R.string.quick_tools_select_a11y, preset.name)
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                onSelectPreset(preset)
                close()
            }
        }

        if (isPinnedSection) {
            val dragHandle = TextView(context).apply {
                text = "≡"
                textSize = 16f
                gravity = Gravity.CENTER
                minWidth = (48 * d).toInt()
                minHeight = (48 * d).toInt()
                contentDescription = context.getString(R.string.hud_drag_reorder_a11y, preset.name)
                setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
                setOnLongClickListener { v ->
                    val clip = ClipData.newPlainText("pinned_idx", index.toString())
                    val shadow = View.DragShadowBuilder(row)
                    v.startDragAndDrop(clip, shadow, index, 0)
                    true
                }
            }
            row.setOnDragListener { _, event ->
                when (event.action) {
                    DragEvent.ACTION_DROP -> {
                        val fromIdx = (event.localState as? Int)
                            ?: event.clipData?.getItemAt(0)?.text?.toString()?.toIntOrNull()
                            ?: -1
                        if (fromIdx in 0 until total && fromIdx != index) {
                            val next = config.movePinned(fromIdx, index)
                            updateData(next, availablePresets, activePresetId)
                            onConfigChanged(next)
                        }
                        true
                    }
                    else -> true
                }
            }
            row.addView(dragHandle)
        }

        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
        }
        val titleTv = TextView(context).apply {
            text = preset.name
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.create(Typeface.SANS_SERIF, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (selected) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_PRIMARY)
        }
        @SuppressLint("SetTextI18n")
        val subTv = TextView(context).apply {
            val sizeText = context.getString(R.string.size_px_fallback, preset.spec.baseWidthWorld.toInt())
            text = "${preset.category.shortLabel} · $sizeText"
            textSize = 10.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
        }
        infoCol.addView(titleTv)
        infoCol.addView(subTv)
        row.addView(infoCol, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        if (isPinnedSection) {
            if (index > 0) {
                row.addView(smallIconChip("↑", context.getString(R.string.quick_tools_move_up_a11y, preset.name)) {
                    val next = config.movePinned(index, index - 1)
                    updateData(next, availablePresets, activePresetId)
                    onConfigChanged(next)
                })
            }
            if (index < total - 1) {
                row.addView(smallIconChip("↓", context.getString(R.string.quick_tools_move_down_a11y, preset.name)) {
                    val next = config.movePinned(index, index + 1)
                    updateData(next, availablePresets, activePresetId)
                    onConfigChanged(next)
                })
            }
        }

        val pinBtn = smallIconChip(
            glyph = if (pinned) "★" else "☆",
            desc = context.getString(
                if (pinned) R.string.quick_tools_unpin_a11y else R.string.quick_tools_pin_a11y,
                preset.name,
            ),
            accent = pinned,
        ) {
            val next = config.togglePin(preset.id)
            updateData(next, availablePresets, activePresetId)
            onConfigChanged(next)
        }.apply {
            alpha = if (pinned) 1f else 0.48f
        }
        row.addView(pinBtn)
        return row
    }

    private fun smallIconChip(
        glyph: String,
        desc: String,
        accent: Boolean = false,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        text = glyph
        textSize = 15f
        gravity = Gravity.CENTER
        minWidth = (48 * d).toInt()
        minHeight = (48 * d).toInt()
        contentDescription = desc
        setTextColor(StudioOverlayTokens.ICON_CYAN)
        if (accent) {
            setShadowLayer(3.0f * d, 0f, 1.0f * d, 0xE6050D10.toInt())
        }
        setBackgroundColor(Color.TRANSPARENT)
        Springs.attachPressFeedback(this)
        setOnClickListener {
            GlassStyle.selectionTap(context)
            onClick()
        }
    }
}
