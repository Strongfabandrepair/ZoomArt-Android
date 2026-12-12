package com.example.zoomart.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.zoomart.R
import com.example.zoomart.model.BrushCategory
import com.example.zoomart.model.BrushLibraryCatalog
import com.example.zoomart.model.BrushPreset
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens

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
    private val stripScroll: ScrollView
    private val strip: LinearLayout
    private var stripAllowedVisible: Boolean = true
    private val dividerView: View
    private val swatchFrame: FrameLayout
    private val slotViews = LinkedHashMap<BrushCategory, LinearLayout>()
    private val drawerContainer: LinearLayout
    private val drawerScroll: ScrollView
    private val drawerList: LinearLayout
    private val drawerTitle: TextView
    private val colorDot: View
    private val blenderChip: TextView

    var onLongPressCustomize: (() -> Unit)? = null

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
            blenderChip.background = StudioOverlayTokens.chipBackground(d, value, cornerDp = 8f)
            blenderChip.setTextColor(if (value) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_SECONDARY)
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false

        // ----- Left vertical strip inside ScrollView so split-screen / short heights remain reachable -----
        stripScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        strip = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = StudioOverlayTokens.verticalStripBackground(d)
            elevation = 8f * d
            val p = (6 * d).toInt()
            setPadding(p, (8 * d).toInt(), p, (8 * d).toInt())
        }

        val quickSlots = listOf(
            Triple(BrushCategory.PENCILS, "✎", context.getString(R.string.slot_pencil)),
            Triple(BrushCategory.MARKERS, "▬", context.getString(R.string.slot_copic)),
            Triple(BrushCategory.AIRBRUSH_PAINT, "☁", context.getString(R.string.slot_paint)),
            Triple(BrushCategory.SMUDGE_ERASE, "💧", context.getString(R.string.slot_smudge)),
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
            slot.addView(TextView(context).apply {
                text = glyph
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
            })
            slot.addView(TextView(context).apply {
                text = label
                textSize = 9.5f
                gravity = Gravity.CENTER
                setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            })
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

        // Colorless / Transparent Blender Toggle (48dp target)
        blenderChip = TextView(context).apply {
            text = "∅"
            textSize = 14f
            gravity = Gravity.CENTER
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.colorless_blender_toggle)
            background = StudioOverlayTokens.chipBackground(d, false, cornerDp = 8f)
            setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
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

        stripScroll.addView(strip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(stripScroll, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        // ----- Expandable Brush Library Drawer -----
        drawerContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            background = StudioOverlayTokens.studioModalBackground(d)
            elevation = 10f * d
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
            setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            setOnClickListener { setDrawerOpen(false) }
        }
        drawerHeader.addView(drawerTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        drawerHeader.addView(studioShortcut)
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

        refreshSlotHighlight()
    }

    private fun categoryLabel(cat: BrushCategory): String = cat.displayName

    private fun computeDrawerWidth(viewportW: Int): Int {
        val maxAvail = (viewportW - (88 * d).toInt()).coerceAtLeast((140 * d).toInt())
        return minOf((228 * d).toInt(), (viewportW * 0.72f).toInt().coerceAtLeast((140 * d).toInt()), maxAvail)
    }

    private fun computeDrawerHeight(viewportH: Int): Int =
        minOf((360 * d).toInt(), (viewportH * 0.56f).toInt().coerceAtLeast((120 * d).toInt()))

    fun adaptToViewport(parentW: Int, parentH: Int) {
        if (parentW <= 0 || parentH <= 0) return
        val lp = drawerScroll.layoutParams ?: return
        val targetW = computeDrawerWidth(parentW)
        val targetH = computeDrawerHeight(parentH)
        if (lp.width != targetW || lp.height != targetH) {
            lp.width = targetW
            lp.height = targetH
            drawerScroll.layoutParams = lp
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val p = parent as? View
        if (p != null && p.width > 0 && p.height > 0) {
            adaptToViewport(p.width, p.height)
        }
    }

    fun setActiveColor(color: Int) {
        colorDot.background = StudioOverlayTokens.swatchCircleBackground(color, d)
    }

    fun desiredVisibility(): Int = if (stripAllowedVisible || drawerOpen) VISIBLE else GONE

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
        drawerOpen = open
        drawerContainer.visibility = if (open) VISIBLE else GONE
        stripScroll.visibility = if (stripAllowedVisible) VISIBLE else GONE
        applyDesiredVisibility()
        if (open) rebuildDrawer()
        refreshSlotHighlight()
    }

    fun applyCustomization(config: com.example.zoomart.model.HudConfig) {
        strip.removeAllViews()
        var addedCategorySlot = false
        var addedUtilitySlot = false
        val lpSlot = { LayoutParams((52 * d).toInt(), (48 * d).toInt()).apply { bottomMargin = (4 * d).toInt() } }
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
        stripAllowedVisible = strip.childCount > 0 && config.leftPaletteVisible
        stripScroll.visibility = if (stripAllowedVisible) VISIBLE else GONE
        applyDesiredVisibility()
        refreshSlotHighlight()
    }

    private fun refreshSlotHighlight() {
        val currentCat = BrushLibraryCatalog.byId(activePresetId, customPresets)?.category ?: activeCategory
        for ((cat, slot) in slotViews) {
            val active = (drawerOpen && cat == activeCategory) || (!drawerOpen && cat == currentCat)
            slot.background = StudioOverlayTokens.chipBackground(d, active, cornerDp = 10f)
            val glyphTv = slot.getChildAt(0) as? TextView
            val labelTv = slot.getChildAt(1) as? TextView
            glyphTv?.setTextColor(if (active) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_PRIMARY)
            labelTv?.setTextColor(if (active) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_SECONDARY)
        }
    }

    private fun rebuildDrawer() {
        drawerTitle.text = categoryLabel(activeCategory)
        drawerList.removeAllViews()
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
                setTextColor(StudioOverlayTokens.ACCENT_TEAL)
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
}
