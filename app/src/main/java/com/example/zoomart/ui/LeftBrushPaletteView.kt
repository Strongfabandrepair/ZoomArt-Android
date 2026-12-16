package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.widget.TextViewCompat
import com.example.zoomart.R
import com.example.zoomart.model.BrushCategory
import com.example.zoomart.model.BrushLibraryCatalog
import com.example.zoomart.model.BrushPreset
import com.example.zoomart.model.EraserMode
import com.example.zoomart.model.HudResponsivePolicy
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens
import kotlin.math.roundToInt

/**
 * Sketchbook Tablet Left Floating Brush Palette & Expandable Brush Library Drawer.
 *
 * Vertical strip on the left edge featuring:
 *  - Quick-access Sketchbook category slots (Pencil, Marker/Copic, Paint, Smudge/Eraser, Custom)
 *  - Expandable categorized Brush Library Drawer with per-preset Edit -> Brush Studio launch
 *  - Bottom pinned Quick-Color Swatch + Colorless Blender toggle
 */
class LeftBrushPaletteView(
    context: Context,
    private val onSelectPreset: (BrushPreset) -> Unit,
    private val onOpenBrushStudio: (BrushPreset?) -> Unit,
    private val onOpenColorPicker: () -> Unit,
    private val onToggleColorlessBlender: (Boolean) -> Unit,
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private val prefs = context.getSharedPreferences("zoomart_panels", Context.MODE_PRIVATE)
    private val dragHandle: LinearLayout
    private val stripScroll: ScrollView
    private val strip: LinearLayout
    private var stripAllowedVisible: Boolean = true
    private var drawerOnLeft: Boolean = false
    private var lastDrawerShiftPx: Int = 0
    private val dividerView: View
    private val swatchFrame: FrameLayout
    private val collapseBtn: TextView
    private val slotViews = LinkedHashMap<BrushCategory, LinearLayout>()
    private val slotGlyphs = LinkedHashMap<BrushCategory, TextView>()
    private val slotLabels = LinkedHashMap<BrushCategory, AppCompatTextView>()
    private var lastViewportW: Int = resources.displayMetrics.widthPixels
    private var lastViewportH: Int = resources.displayMetrics.heightPixels
    private var currentSlotWidthPx: Int = (52 * d).toInt()
    private var currentSlotHeightPx: Int = (48 * d).toInt()
    internal var compactLabelModeForTest: Boolean = false
        private set
    private val drawerContainer: LinearLayout
    private val drawerScroll: ScrollView
    private val drawerList: LinearLayout
    private val drawerTitle: TextView
    private val colorDot: View
    private val blenderChip: TextView

    var onLongPressCustomize: (() -> Unit)? = null
    var onCollapseRequested: (() -> Unit)? = null
    var onEraserModeChanged: ((EraserMode) -> Unit)? = null

    var eraserMode: EraserMode = EraserMode.MASK
        set(value) {
            if (field != value) {
                field = value
                if (drawerOpen && activeCategory == BrushCategory.SMUDGE_ERASE) {
                    rebuildDrawer()
                }
            }
        }

    var selectivelyHidden: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value) setDrawerOpen(false)
                applyDesiredVisibility()
            }
        }

    var customPresets: List<BrushPreset> = emptyList()
        set(value) {
            field = value
            if (drawerOpen) rebuildDrawer()
        }

    var activePresetId: String = BrushLibraryCatalog.DEFAULT_PRESET_ID
        set(value) {
            field = value
            refreshSlotHighlight()
            if (drawerOpen) rebuildDrawer()
        }

    var activeCategory: BrushCategory = BrushCategory.PENCILS
        internal set

    var drawerOpen: Boolean = false
        private set

    var colorlessBlenderActive: Boolean = false
        set(value) {
            field = value
            blenderChip.background = if (value) {
                StudioOverlayTokens.chipBackground(d, true, cornerDp = 10f)
            } else {
                StudioOverlayTokens.recessedWellBackground(d, cornerDp = 10f)
            }
            blenderChip.setTextColor(StudioOverlayTokens.ICON_CYAN)
            blenderChip.setShadowLayer(
                if (value) 3.5f * d else 0f,
                0f,
                if (value) 1.2f * d else 0f,
                if (value) 0xE6051014.toInt() else Color.TRANSPARENT,
            )
            Springs.setRestTranslationZ(blenderChip, if (value) 2f * d else 0f)
        }

    var activeToolIsBrushMode: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                refreshSlotHighlight()
            }
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false

        // ----- Left vertical strip inside ScrollView so split-screen / short heights remain reachable -----
        stripScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
        }
        strip = object : LinearLayout(context) {
            override fun onHoverEvent(event: MotionEvent): Boolean = visibility == VISIBLE
        }.apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            clipChildren = false
            clipToPadding = false
            background = StudioOverlayTokens.verticalStripBackground(d)
            GlassStyle.applySpatialElevation(this, GlassStyle.Z_DOCKED_HUD, cornerRadiusDp = 16f)
            val p = (6 * d).toInt()
            setPadding(p, (8 * d).toInt(), p, (8 * d).toInt())
        }

        dragHandle = createDragHandle()
        strip.addView(dragHandle, LayoutParams((48 * d).toInt(), (22 * d).toInt()).apply {
            bottomMargin = (2 * d).toInt()
        })

        val quickSlots = listOf(
            Triple(BrushCategory.PENCILS, "✎", context.getString(R.string.slot_pencil)),
            Triple(BrushCategory.MARKERS, "▬", context.getString(R.string.slot_copic)),
            Triple(BrushCategory.AIRBRUSH_PAINT, "◍", context.getString(R.string.slot_paint)),
            Triple(BrushCategory.SMUDGE_ERASE, "≋", context.getString(R.string.slot_smudge)),
            Triple(BrushCategory.CUSTOM, "✦", context.getString(R.string.slot_studio)),
        )
        for ((cat, glyph, label) in quickSlots) {
            val slot = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                minimumWidth = (48 * d).toInt()
                minimumHeight = (48 * d).toInt()
                setPadding((4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt())
                contentDescription = categoryLabel(cat)
                Springs.attachPressFeedback(this)
                setOnClickListener {
                    GlassStyle.selectionTap(context)
                    if (cat == BrushCategory.CUSTOM && customPresets.isEmpty()) {
                        onOpenBrushStudio(BrushLibraryCatalog.byId(activePresetId, customPresets))
                    } else if (drawerOpen && activeCategory == cat) {
                        setDrawerOpen(false)
                    } else {
                        activeCategory = cat
                        setDrawerOpen(true)
                    }
                }
                setOnLongClickListener {
                    onLongPressCustomize?.invoke()
                    onLongPressCustomize != null
                }
            }
            val glyphTv = TextView(context).apply {
                text = glyph
                textSize = 16f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(StudioOverlayTokens.ICON_CYAN)
            }
            val labelTv = AppCompatTextView(context).apply {
                text = label
                textSize = HudResponsivePolicy.LEFT_PALETTE_TABLET_LABEL_SP
                maxLines = 1
                setHorizontallyScrolling(false)
                ellipsize = null
                includeFontPadding = false
                gravity = Gravity.CENTER
                setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            }
            slotGlyphs[cat] = glyphTv
            slotLabels[cat] = labelTv
            slot.addView(glyphTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            slot.addView(labelTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            slotViews[cat] = slot
            strip.addView(slot, LayoutParams((52 * d).toInt(), (48 * d).toInt()).apply {
                bottomMargin = (4 * d).toInt()
            })
        }

        // Subtle divider before pinned color swatch
        dividerView = View(context).apply {
            setBackgroundColor(StudioOverlayTokens.PANEL_BORDER)
        }
        strip.addView(dividerView, LayoutParams((36 * d).toInt(), maxOf(1, d.toInt())).apply {
            topMargin = (2 * d).toInt()
            bottomMargin = (6 * d).toInt()
        })

        // Pinned Quick-Color Swatch (48dp target)
        swatchFrame = FrameLayout(context).apply {
            contentDescription = context.getString(R.string.quick_color_swatch)
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                onOpenColorPicker()
            }
            setOnLongClickListener {
                onLongPressCustomize?.invoke()
                onLongPressCustomize != null
            }
        }
        colorDot = View(context).apply {
            background = StudioOverlayTokens.swatchCircleBackground(Color.BLACK, d)
        }
        swatchFrame.addView(colorDot, FrameLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt(), Gravity.CENTER))
        strip.addView(swatchFrame, LayoutParams((48 * d).toInt(), (48 * d).toInt()))

        // Colorless / Transparent Blender Toggle (48dp target, recessed enamel well)
        blenderChip = TextView(context).apply {
            text = "∅"
            textSize = 14f
            gravity = Gravity.CENTER
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.colorless_blender_toggle)
            background = StudioOverlayTokens.recessedWellBackground(d, cornerDp = 10f)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                colorlessBlenderActive = !colorlessBlenderActive
                onToggleColorlessBlender(colorlessBlenderActive)
            }
            setOnLongClickListener {
                onLongPressCustomize?.invoke()
                onLongPressCustomize != null
            }
        }
        strip.addView(blenderChip, LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
            topMargin = (4 * d).toInt()
        })

        // Selective collapse button (48x48dp touch target, Atelier cyan icon token)
        collapseBtn = TextView(context).apply {
            text = "‹"
            textSize = 18f
            gravity = Gravity.CENTER
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.collapse_left_rail_a11y)
            background = StudioOverlayTokens.recessedWellBackground(d, cornerDp = 10f)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                onCollapseRequested?.invoke()
            }
        }
        strip.addView(collapseBtn, LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
            topMargin = (4 * d).toInt()
        })

        stripScroll.addView(strip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(stripScroll, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        // ----- Expandable Brush Library Drawer -----
        drawerContainer = object : LinearLayout(context) {
            override fun onHoverEvent(event: MotionEvent): Boolean = visibility == VISIBLE
        }.apply {
            orientation = VERTICAL
            isClickable = true
            background = StudioOverlayTokens.studioModalBackground(d)
            GlassStyle.applySpatialElevation(this, GlassStyle.Z_FLOATING_PANEL, cornerRadiusDp = 18f)
            val p = (10 * d).toInt()
            setPadding(p, p, p, p)
            visibility = GONE
        }

        val drawerHeader = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        drawerTitle = TextView(context).apply {
            text = context.getString(R.string.brushes_title)
            textSize = 13.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        val studioShortcut = TextView(context).apply {
            text = context.getString(R.string.studio_shortcut)
            textSize = 11.5f
            gravity = Gravity.CENTER
            minHeight = (48 * d).toInt()
            setTextColor(StudioOverlayTokens.ACCENT_AMBER)
            background = StudioOverlayTokens.chipBackground(d, true, cornerDp = 8f)
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
            setOnClickListener {
                setDrawerOpen(false)
                onOpenBrushStudio(BrushLibraryCatalog.byId(activePresetId, customPresets))
            }
        }
        val closeDrawerBtn = TextView(context).apply {
            text = "✕"
            textSize = 14f
            gravity = Gravity.CENTER
            minWidth = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.close_drawer_a11y)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
            background = StudioOverlayTokens.chipBackground(d, active = false, cornerDp = 8f)
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                setDrawerOpen(false)
            }
        }
        drawerHeader.addView(drawerTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        drawerHeader.addView(studioShortcut, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        drawerHeader.addView(closeDrawerBtn)
        drawerContainer.addView(drawerHeader, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (8 * d).toInt()
        })

        drawerList = LinearLayout(context).apply { orientation = VERTICAL }
        drawerScroll = ScrollView(context).apply { addView(drawerList) }
        val dm = resources.displayMetrics
        val initW = computeDrawerWidth(dm.widthPixels)
        val initH = computeDrawerHeight(dm.heightPixels)
        drawerContainer.addView(drawerScroll, LayoutParams(initW, initH))

        addView(drawerContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            leftMargin = (8 * d).toInt()
        })

        applyResponsiveSlotLayout(dm.widthPixels, dm.heightPixels)
        refreshSlotHighlight()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createDragHandle(): LinearLayout {
        var downRawX = 0f
        var downRawY = 0f
        var startLeft = 0
        var startTop = 0
        var dragging = false
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.panel_drag_handle)
            val grip = View(context).apply {
                background = GlassStyle.gripBackground(d)
            }
            addView(grip, LayoutParams((28 * d).toInt(), (4 * d).toInt()))
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        downRawX = event.rawX
                        downRawY = event.rawY
                        val lp = this@LeftBrushPaletteView.layoutParams as? FrameLayout.LayoutParams
                        startLeft = if (lp != null && lp.gravity == (Gravity.TOP or Gravity.START)) lp.leftMargin else left
                        startTop = if (lp != null && lp.gravity == (Gravity.TOP or Gravity.START)) lp.topMargin else top
                        if (lp != null) {
                            lp.gravity = Gravity.TOP or Gravity.START
                            lp.leftMargin = startLeft
                            lp.topMargin = startTop
                            this@LeftBrushPaletteView.layoutParams = lp
                        }
                        dragging = true
                        GlassStyle.pressTap(context)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!dragging) return@setOnTouchListener false
                        val lp = this@LeftBrushPaletteView.layoutParams as? FrameLayout.LayoutParams ?: return@setOnTouchListener true
                        val p = this@LeftBrushPaletteView.parent as? View
                        val pw = p?.width ?: resources.displayMetrics.widthPixels
                        val ph = p?.height ?: resources.displayMetrics.heightPixels
                        val viewW = width.takeIf { it > 0 } ?: stripScroll.measuredWidth
                        val viewH = height.takeIf { it > 0 } ?: stripScroll.measuredHeight
                        val maxX = (pw - viewW).coerceAtLeast(0)
                        val maxY = (ph - viewH).coerceAtLeast(0)
                        lp.gravity = Gravity.TOP or Gravity.START
                        lp.leftMargin = (startLeft + (event.rawX - downRawX).toInt()).coerceIn(0, maxX)
                        lp.topMargin = (startTop + (event.rawY - downRawY).toInt()).coerceIn(0, maxY)
                        this@LeftBrushPaletteView.layoutParams = lp
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (dragging) {
                            dragging = false
                            parent?.requestDisallowInterceptTouchEvent(false)
                            clampToParent()
                            saveCurrentPosition()
                            v.performClick()
                        }
                        true
                    }
                    else -> false
                }
            }
        }
    }

    internal fun dragHandleViewForTest(): View = dragHandle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post {
            restorePosition()
            clampToParent()
        }
    }

    private fun restorePosition() {
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        val savedX = prefs.getInt(PREF_LEFT_PALETTE_X, -1)
        val savedY = prefs.getInt(PREF_LEFT_PALETTE_Y, -1)
        val p = parent as? View ?: return
        if (savedX >= 0 && savedY >= 0 && p.width > 0 && p.height > 0) {
            val viewW = width.takeIf { it > 0 } ?: measuredWidth
            val viewH = height.takeIf { it > 0 } ?: measuredHeight
            lp.gravity = Gravity.TOP or Gravity.START
            lp.leftMargin = savedX.coerceIn(0, (p.width - viewW).coerceAtLeast(0))
            lp.topMargin = savedY.coerceIn(0, (p.height - viewH).coerceAtLeast(0))
            layoutParams = lp
        }
    }

    private fun saveCurrentPosition() {
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.gravity == (Gravity.TOP or Gravity.START)) {
            val savedX = if (drawerOpen && drawerOnLeft) {
                (lp.leftMargin + lastDrawerShiftPx).coerceAtLeast(0)
            } else {
                lp.leftMargin
            }
            prefs.edit()
                .putInt(PREF_LEFT_PALETTE_X, savedX)
                .putInt(PREF_LEFT_PALETTE_Y, lp.topMargin)
                .apply()
        }
    }

    fun clampToParent() {
        val p = parent as? View ?: return
        val pw = p.width
        val ph = p.height
        if (pw <= 0 || ph <= 0) return
        val viewW = width.takeIf { it > 0 } ?: measuredWidth
        val viewH = height.takeIf { it > 0 } ?: measuredHeight
        val lp = layoutParams as? FrameLayout.LayoutParams
        if (lp != null && lp.gravity == (Gravity.TOP or Gravity.START)) {
            val maxX = (pw - viewW).coerceAtLeast(0)
            val maxY = (ph - viewH).coerceAtLeast(0)
            val cx = lp.leftMargin.coerceIn(0, maxX)
            val cy = lp.topMargin.coerceIn(0, maxY)
            if (cx != lp.leftMargin || cy != lp.topMargin) {
                lp.leftMargin = cx
                lp.topMargin = cy
                layoutParams = lp
            }
        } else if (viewW > 0 && viewH > 0) {
            val curLeft = left
            val curTop = top
            if (curLeft < 0 || curTop < 0 || curLeft + viewW > pw || curTop + viewH > ph) {
                if (lp != null) {
                    lp.gravity = Gravity.TOP or Gravity.START
                    lp.leftMargin = curLeft.coerceIn(0, (pw - viewW).coerceAtLeast(0))
                    lp.topMargin = curTop.coerceIn(0, (ph - viewH).coerceAtLeast(0))
                    layoutParams = lp
                }
            }
        }
    }

    private fun categoryLabel(cat: BrushCategory): String = cat.displayName

    private fun computeDrawerWidth(viewportW: Int): Int {
        val maxAvail = (viewportW - (88 * d).toInt()).coerceAtLeast((140 * d).toInt())
        return minOf((228 * d).toInt(), (viewportW * 0.72f).toInt().coerceAtLeast((140 * d).toInt()), maxAvail)
    }

    private fun computeDrawerHeight(viewportH: Int): Int =
        minOf((360 * d).toInt(), (viewportH * 0.56f).toInt().coerceAtLeast((120 * d).toInt()))

    internal fun slotLabelViewsForTest(): List<AppCompatTextView> = slotLabels.values.toList()

    private fun applyResponsiveSlotLayout(viewportW: Int, viewportH: Int) {
        if (viewportW <= 0 || viewportH <= 0) return
        lastViewportW = viewportW
        lastViewportH = viewportH
        val compact = HudResponsivePolicy.isCompactFormFactor(viewportW, viewportH, d)
        compactLabelModeForTest = compact
        strip.background = StudioOverlayTokens.verticalStripBackground(d, cornerDp = 16f, ornate = !compact)
        drawerContainer.background = StudioOverlayTokens.studioModalBackground(d, ornate = !compact)
        val fontScale = resources.configuration.fontScale.coerceAtLeast(0.85f)
        val minTap = (48f * d).roundToInt()

        if (!compact) {
            currentSlotWidthPx = HudResponsivePolicy.computeLeftPaletteSlotWidthPx(false, d, fontScale)
            currentSlotHeightPx = minTap
            val hPad = (4f * d).roundToInt()
            val vPad = (6f * d).roundToInt()
            for ((cat, slot) in slotViews) {
                slot.setPadding(hPad, vPad, hPad, vPad)
                slotGlyphs[cat]?.textSize = 16f
                slotLabels[cat]?.let { tv ->
                    TextViewCompat.setAutoSizeTextTypeWithDefaults(tv, TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE)
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, HudResponsivePolicy.LEFT_PALETTE_TABLET_LABEL_SP)
                    tv.maxLines = 1
                    tv.ellipsize = null
                    val llp = (tv.layoutParams as? LayoutParams) ?: LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    llp.width = LayoutParams.MATCH_PARENT
                    llp.height = LayoutParams.WRAP_CONTENT
                    tv.layoutParams = llp
                }
                (slot.layoutParams as? LayoutParams)?.let { lp ->
                    if (lp.width != currentSlotWidthPx || lp.height != currentSlotHeightPx) {
                        lp.width = currentSlotWidthPx
                        lp.height = currentSlotHeightPx
                        slot.layoutParams = lp
                    }
                }
            }
            return
        }

        val compactHPad = (2f * d).roundToInt()
        val compactVPad = (3f * d).roundToInt()
        val minSp = HudResponsivePolicy.LEFT_PALETTE_COMPACT_MIN_LABEL_SP
        val maxSp = HudResponsivePolicy.LEFT_PALETTE_COMPACT_MAX_LABEL_SP
        val sampleLabel = slotLabels.values.firstOrNull()
        val measurePaint = TextPaint(sampleLabel?.paint)
        val minPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, minSp.toFloat(), resources.displayMetrics)
        val maxPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, maxSp.toFloat(), resources.displayMetrics)

        val minWidths = ArrayList<Float>(slotLabels.size)
        val maxWidths = ArrayList<Float>(slotLabels.size)
        for (tv in slotLabels.values) {
            val s = tv.text?.toString().orEmpty()
            measurePaint.textSize = minPx
            minWidths.add(measurePaint.measureText(s))
            measurePaint.textSize = maxPx
            maxWidths.add(measurePaint.measureText(s))
        }
        val longestAtMinSp = minWidths.maxOrNull() ?: 0f
        currentSlotWidthPx = HudResponsivePolicy.computeLeftPaletteSlotWidthPx(
            compact = true,
            density = d,
            fontScale = fontScale,
            longestLabelPxAtMinSp = longestAtMinSp,
        )
        val innerWidthPx = (currentSlotWidthPx - compactHPad * 2).toFloat().coerceAtLeast(1f)
        val syncedMaxSp = HudResponsivePolicy.computeSyncedCompactLabelMaxSp(
            labelWidthsAtMaxSp = maxWidths,
            innerWidthPx = innerWidthPx,
            minSp = minSp,
            maxSp = maxSp,
        )
        val effectiveMaxSp = maxOf(minSp + 1, syncedMaxSp)
        val labelHeightPx = (14f * d * fontScale.coerceIn(0.9f, 1.5f)).roundToInt().coerceAtLeast((13f * d).roundToInt())
        val glyphSizeSp = if (fontScale > 1.3f) 14f else 15f
        currentSlotHeightPx = maxOf(minTap, (compactVPad * 2 + (glyphSizeSp * d) + labelHeightPx + 2f * d).roundToInt())

        for ((cat, slot) in slotViews) {
            slot.setPadding(compactHPad, compactVPad, compactHPad, compactVPad)
            slotGlyphs[cat]?.textSize = glyphSizeSp
            slotLabels[cat]?.let { tv ->
                tv.maxLines = 1
                tv.setHorizontallyScrolling(false)
                tv.ellipsize = null
                tv.includeFontPadding = false
                val llp = (tv.layoutParams as? LayoutParams) ?: LayoutParams(LayoutParams.MATCH_PARENT, labelHeightPx)
                llp.width = LayoutParams.MATCH_PARENT
                llp.height = labelHeightPx
                tv.layoutParams = llp
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                    tv,
                    minSp,
                    effectiveMaxSp,
                    1,
                    TypedValue.COMPLEX_UNIT_SP,
                )
            }
            (slot.layoutParams as? LayoutParams)?.let { lp ->
                if (lp.width != currentSlotWidthPx || lp.height != currentSlotHeightPx) {
                    lp.width = currentSlotWidthPx
                    lp.height = currentSlotHeightPx
                    slot.layoutParams = lp
                }
            }
        }
    }

    fun adaptToViewport(parentW: Int, parentH: Int) {
        if (parentW <= 0 || parentH <= 0) return
        applyResponsiveSlotLayout(parentW, parentH)
        val lp = drawerScroll.layoutParams ?: return
        val targetW = computeDrawerWidth(parentW)
        val targetH = computeDrawerHeight(parentH)
        if (lp.width != targetW || lp.height != targetH) {
            lp.width = targetW
            lp.height = targetH
            drawerScroll.layoutParams = lp
        }
        clampToParent()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val p = parent as? View
        val pw = p?.measuredWidth?.takeIf { it > 0 } ?: MeasureSpec.getSize(widthMeasureSpec)
        val ph = p?.measuredHeight?.takeIf { it > 0 } ?: MeasureSpec.getSize(heightMeasureSpec)
        if (pw > 0 && ph > 0 && (pw != lastViewportW || ph != lastViewportH)) {
            applyResponsiveSlotLayout(pw, ph)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val p = parent as? View
        if (p != null && p.width > 0 && p.height > 0) {
            adaptToViewport(p.width, p.height)
        }
    }

    fun isPointOnHud(localX: Float, localY: Float): Boolean {
        if (visibility != VISIBLE) return false
        if (stripScroll.visibility == VISIBLE &&
            localX >= stripScroll.left && localX <= stripScroll.right &&
            localY >= stripScroll.top && localY <= stripScroll.bottom
        ) {
            return true
        }
        if (drawerContainer.visibility == VISIBLE &&
            localX >= drawerContainer.left && localX <= drawerContainer.right &&
            localY >= drawerContainer.top && localY <= drawerContainer.bottom
        ) {
            return true
        }
        return false
    }

    fun setActiveColor(color: Int) {
        colorDot.background = StudioOverlayTokens.swatchCircleBackground(color, d)
    }

    fun desiredVisibility(): Int = if (!selectivelyHidden && (stripAllowedVisible || drawerOpen)) VISIBLE else GONE

    fun isStripConfiguredVisible(): Boolean = stripAllowedVisible

    /**
     * Routes visibility changes through the owning overlay (`OverlayLayer.setHudWidgetVisibility`) so closing the
     * drawer or re-applying customization cannot resurrect the strip while Hide UI / fullscreen is active.
     */
    var visibilityApplier: ((Int) -> Unit)? = null

    private fun applyDesiredVisibility() {
        val target = desiredVisibility()
        val applier = visibilityApplier
        if (applier != null) applier(target) else visibility = target
    }

    fun toggleDrawer(category: BrushCategory? = null) {
        if (category != null) activeCategory = category
        setDrawerOpen(!drawerOpen || category != null)
    }

    fun setDrawerOpen(open: Boolean) {
        val wasOpen = drawerOpen
        drawerOpen = open
        val p = parent as? View
        val pw = p?.width ?: 0
        val frameLp = layoutParams as? FrameLayout.LayoutParams
        val gap = (8 * d).toInt()
        if (open && !wasOpen) {
            val stripW = stripScroll.measuredWidth.takeIf { it > 0 } ?: (64 * d).toInt()
            val curLeft = if (frameLp != null && frameLp.gravity == (Gravity.TOP or Gravity.START)) frameLp.leftMargin else left
            val openLeftward = pw > 0 && (curLeft + stripW / 2) > pw / 2
            drawerOnLeft = openLeftward
            removeAllViews()
            if (openLeftward) {
                addView(drawerContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = gap
                })
                addView(stripScroll, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                val drawerW = (drawerScroll.layoutParams?.width ?: computeDrawerWidth(pw)) + (20 * d).toInt()
                val shift = drawerW + gap
                lastDrawerShiftPx = shift
                if (frameLp != null) {
                    frameLp.gravity = Gravity.TOP or Gravity.START
                    frameLp.leftMargin = (curLeft - shift).coerceAtLeast(0)
                    frameLp.topMargin = if (frameLp.topMargin > 0) frameLp.topMargin else top
                    layoutParams = frameLp
                }
            } else {
                lastDrawerShiftPx = 0
                addView(stripScroll, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                addView(drawerContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = gap
                })
            }
        } else if (!open && wasOpen && drawerOnLeft) {
            drawerOnLeft = false
            removeAllViews()
            addView(stripScroll, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(drawerContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                leftMargin = gap
            })
            if (frameLp != null && frameLp.gravity == (Gravity.TOP or Gravity.START) && lastDrawerShiftPx > 0) {
                val stripW = stripScroll.measuredWidth.takeIf { it > 0 } ?: (64 * d).toInt()
                val maxX = if (pw > 0) (pw - stripW).coerceAtLeast(0) else Int.MAX_VALUE
                frameLp.leftMargin = (frameLp.leftMargin + lastDrawerShiftPx).coerceIn(0, maxX)
                layoutParams = frameLp
            }
            lastDrawerShiftPx = 0
        }
        drawerContainer.visibility = if (open) VISIBLE else GONE
        if (open && !wasOpen) {
            Springs.showPopFromAnchor(drawerContainer, if (drawerOnLeft) 10f * d else -10f * d, 0f)
        }
        stripScroll.visibility = if (stripAllowedVisible) VISIBLE else GONE
        applyDesiredVisibility()
        if (open) rebuildDrawer()
        clampToParent()
        refreshSlotHighlight()
    }

    fun applyCustomization(config: com.example.zoomart.model.HudConfig) {
        strip.removeAllViews()
        strip.addView(dragHandle, LayoutParams((48 * d).toInt(), (22 * d).toInt()).apply {
            bottomMargin = (2 * d).toInt()
        })
        var addedCategorySlot = false
        var addedUtilitySlot = false
        val lpSlot = { LayoutParams(currentSlotWidthPx, currentSlotHeightPx).apply { bottomMargin = (4 * d).toInt() } }
        val lpUtil = { LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply { topMargin = (4 * d).toInt() } }

        for (item in config.leftPalette) {
            if (item.placement != com.example.zoomart.model.HudPlacement.HUD) continue
            when (com.example.zoomart.model.LeftPaletteItemId.fromId(item.id)) {
                com.example.zoomart.model.LeftPaletteItemId.PENCILS -> {
                    slotViews[BrushCategory.PENCILS]?.let { strip.addView(it, lpSlot()); addedCategorySlot = true }
                }
                com.example.zoomart.model.LeftPaletteItemId.MARKERS -> {
                    slotViews[BrushCategory.MARKERS]?.let { strip.addView(it, lpSlot()); addedCategorySlot = true }
                }
                com.example.zoomart.model.LeftPaletteItemId.AIRBRUSH_PAINT -> {
                    slotViews[BrushCategory.AIRBRUSH_PAINT]?.let { strip.addView(it, lpSlot()); addedCategorySlot = true }
                }
                com.example.zoomart.model.LeftPaletteItemId.SMUDGE_ERASE -> {
                    slotViews[BrushCategory.SMUDGE_ERASE]?.let { strip.addView(it, lpSlot()); addedCategorySlot = true }
                }
                com.example.zoomart.model.LeftPaletteItemId.CUSTOM -> {
                    slotViews[BrushCategory.CUSTOM]?.let { strip.addView(it, lpSlot()); addedCategorySlot = true }
                }
                com.example.zoomart.model.LeftPaletteItemId.COLOR_SWATCH -> {
                    if (addedCategorySlot && !addedUtilitySlot) {
                        strip.addView(dividerView, LayoutParams((36 * d).toInt(), maxOf(1, d.toInt())).apply {
                            topMargin = (2 * d).toInt()
                            bottomMargin = (6 * d).toInt()
                        })
                    }
                    strip.addView(swatchFrame, LayoutParams((48 * d).toInt(), (48 * d).toInt()))
                    addedUtilitySlot = true
                }
                com.example.zoomart.model.LeftPaletteItemId.COLORLESS_BLENDER -> {
                    if (addedCategorySlot && !addedUtilitySlot) {
                        strip.addView(dividerView, LayoutParams((36 * d).toInt(), maxOf(1, d.toInt())).apply {
                            topMargin = (2 * d).toInt()
                            bottomMargin = (6 * d).toInt()
                        })
                    }
                    strip.addView(blenderChip, lpUtil())
                    addedUtilitySlot = true
                }
                null -> Unit
            }
        }
        strip.addView(collapseBtn, LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
            topMargin = (4 * d).toInt()
        })
        stripAllowedVisible = (addedCategorySlot || addedUtilitySlot) && config.leftPaletteVisible
        stripScroll.visibility = if (stripAllowedVisible) VISIBLE else GONE
        applyResponsiveSlotLayout(lastViewportW, lastViewportH)
        applyDesiredVisibility()
        refreshSlotHighlight()
    }

    private fun refreshSlotHighlight() {
        val currentCat = BrushLibraryCatalog.byId(activePresetId, customPresets)?.category ?: activeCategory
        for ((cat, slot) in slotViews) {
            val active = (drawerOpen && cat == activeCategory) || (!drawerOpen && activeToolIsBrushMode && cat == currentCat)
            slot.background = if (active) {
                StudioOverlayTokens.chipBackground(d, true, cornerDp = 10f)
            } else {
                StudioOverlayTokens.recessedWellBackground(d, cornerDp = 10f)
            }
            Springs.setRestTranslationZ(slot, if (active) 2f * d else 0f)
            val glyphTv = slot.getChildAt(0) as? TextView
            val labelTv = slot.getChildAt(1) as? TextView
            glyphTv?.setTextColor(StudioOverlayTokens.ICON_CYAN)
            glyphTv?.background = if (active) {
                android.graphics.drawable.GradientDrawable().apply {
                    setColor(0x96071A20.toInt())
                    cornerRadius = 10f * d
                    setStroke(maxOf(1, d.toInt()), 0x4D4EDCE6)
                }
            } else {
                null
            }
            glyphTv?.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            labelTv?.setTextColor(if (active) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_SECONDARY)
        }
    }

    private fun rebuildDrawer() {
        drawerTitle.text = categoryLabel(activeCategory)
        drawerList.removeAllViews()
        if (activeCategory == BrushCategory.SMUDGE_ERASE) {
            drawerList.addView(createEraserModeRow(), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (8 * d).toInt()
            })
        }
        val presets = BrushLibraryCatalog.byCategory(activeCategory, customPresets)
        if (presets.isEmpty()) {
            drawerList.addView(TextView(context).apply {
                text = context.getString(R.string.no_custom_brushes)
                textSize = 12f
                setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
                setPadding((8 * d).toInt(), (16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt())
            })
            return
        }
        for (preset in presets) {
            val selected = preset.id == activePresetId
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = (48 * d).toInt()
                background = StudioOverlayTokens.studioCardBackground(d, selected)
                setPadding((10 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
                Springs.attachPressFeedback(this)
                setOnClickListener {
                    GlassStyle.selectionTap(context)
                    activePresetId = preset.id
                    onSelectPreset(preset)
                    setDrawerOpen(false)
                }
            }
            val textCol = LinearLayout(context).apply { orientation = VERTICAL }
            val titleRow = TextView(context).apply {
                val badge = if (preset.spec.glazeMode) context.getString(R.string.glaze_badge) else ""
                text = preset.name + badge
                textSize = 12.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_PRIMARY)
            }
            val descRow = TextView(context).apply {
                text = preset.description.ifEmpty {
                    context.getString(R.string.size_px_fallback, preset.spec.baseWidthWorld.toInt())
                }
                textSize = 10f
                maxLines = 2
                setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            }
            textCol.addView(titleRow)
            textCol.addView(descRow)

            val editBtn = TextView(context).apply {
                text = "⚙"
                textSize = 14f
                gravity = Gravity.CENTER
                minWidth = (48 * d).toInt()
                minHeight = (48 * d).toInt()
                contentDescription = context.getString(R.string.edit_preset_a11y, preset.name)
                setTextColor(StudioOverlayTokens.ICON_CYAN)
                setPadding((8 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
                setOnClickListener {
                    GlassStyle.selectionTap(context)
                    activePresetId = preset.id
                    onSelectPreset(preset)
                    setDrawerOpen(false)
                    onOpenBrushStudio(preset)
                }
            }

            row.addView(textCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            row.addView(editBtn)
            drawerList.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (5 * d).toInt()
            })
        }
    }

    companion object {
        private const val PREF_LEFT_PALETTE_X = "left_palette_x"
        private const val PREF_LEFT_PALETTE_Y = "left_palette_y"
    }

    private fun createEraserModeRow(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = VERTICAL
            background = StudioOverlayTokens.studioCardBackground(d, false)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
        }
        val header = TextView(context).apply {
            text = context.getString(R.string.eraser_mode_label)
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.ACCENT_AMBER)
        }
        row.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        })
        val toggleRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
        }
        fun modePill(mode: EraserMode, labelRes: Int): TextView {
            val active = eraserMode == mode
            return TextView(context).apply {
                text = context.getString(labelRes)
                textSize = 12f
                gravity = Gravity.CENTER
                minHeight = (48 * d).toInt()
                typeface = Typeface.create(Typeface.SANS_SERIF, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_SECONDARY)
                background = StudioOverlayTokens.chipBackground(d, active = active, cornerDp = 10f)
                Springs.attachPressFeedback(this)
                setOnClickListener {
                    GlassStyle.selectionTap(context)
                    if (eraserMode != mode) {
                        eraserMode = mode
                        onEraserModeChanged?.invoke(mode)
                        rebuildDrawer()
                    }
                }
            }
        }
        toggleRow.addView(modePill(EraserMode.MASK, R.string.eraser_mode_mask), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = (6 * d).toInt()
        })
        toggleRow.addView(modePill(EraserMode.SLICE, R.string.eraser_mode_slice), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(toggleRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return row
    }
}
