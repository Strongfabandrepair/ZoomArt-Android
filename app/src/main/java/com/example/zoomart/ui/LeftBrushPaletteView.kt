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
    private val slotViews = LinkedHashMap<BrushCategory, LinearLayout>()
    private val drawerContainer: LinearLayout
    private val drawerList: LinearLayout
    private val drawerTitle: TextView
    private val colorDot: View
    private val blenderChip: TextView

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
        private set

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

        // ----- Left vertical strip -----
        val strip = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = StudioOverlayTokens.verticalStripBackground(d)
            elevation = 8f * d
            val p = (6 * d).toInt()
            setPadding(p, (8 * d).toInt(), p, (8 * d).toInt())
        }

        val quickSlots = listOf(
            Triple(BrushCategory.PENCILS, "✎", "Pencil"),
            Triple(BrushCategory.MARKERS, "▬", "Copic"),
            Triple(BrushCategory.AIRBRUSH_PAINT, "☁", "Paint"),
            Triple(BrushCategory.SMUDGE_ERASE, "💧", "Smudge"),
            Triple(BrushCategory.CUSTOM, "✦", "Studio"),
        )
        for ((cat, glyph, label) in quickSlots) {
            val slot = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                setPadding((4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt())
                contentDescription = cat.displayName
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
        strip.addView(View(context).apply {
            setBackgroundColor(StudioOverlayTokens.PANEL_BORDER)
        }, LayoutParams((36 * d).toInt(), maxOf(1, d.toInt())).apply {
            topMargin = (2 * d).toInt()
            bottomMargin = (6 * d).toInt()
        })

        // Pinned Quick-Color Swatch
        val swatchFrame = FrameLayout(context).apply {
            contentDescription = "Quick color swatch"
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                onOpenColorPicker()
            }
        }
        colorDot = View(context).apply {
            background = StudioOverlayTokens.swatchCircleBackground(Color.BLACK, d)
        }
        swatchFrame.addView(colorDot, FrameLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt(), Gravity.CENTER))
        strip.addView(swatchFrame, LayoutParams((48 * d).toInt(), (38 * d).toInt()))

        // Colorless / Transparent Blender Toggle
        blenderChip = TextView(context).apply {
            text = "∅"
            textSize = 13f
            gravity = Gravity.CENTER
            contentDescription = "Colorless blender toggle"
            background = StudioOverlayTokens.chipBackground(d, false, cornerDp = 8f)
            setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                colorlessBlenderActive = !colorlessBlenderActive
                onToggleColorlessBlender(colorlessBlenderActive)
            }
        }
        strip.addView(blenderChip, LayoutParams((36 * d).toInt(), (28 * d).toInt()).apply {
            topMargin = (4 * d).toInt()
        })

        addView(strip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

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
            text = "Brushes"
            textSize = 13.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        val studioShortcut = TextView(context).apply {
            text = "Studio ✦"
            textSize = 11.5f
            setTextColor(StudioOverlayTokens.ACCENT_AMBER)
            background = StudioOverlayTokens.chipBackground(d, true, cornerDp = 8f)
            setPadding((8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
            setOnClickListener {
                setDrawerOpen(false)
                onOpenBrushStudio(BrushLibraryCatalog.byId(activePresetId, customPresets))
            }
        }
        val closeDrawerBtn = TextView(context).apply {
            text = "✕"
            textSize = 13f
            setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            setPadding((8 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
            setOnClickListener { setDrawerOpen(false) }
        }
        drawerHeader.addView(drawerTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        drawerHeader.addView(studioShortcut)
        drawerHeader.addView(closeDrawerBtn)
        drawerContainer.addView(drawerHeader, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (8 * d).toInt()
        })

        drawerList = LinearLayout(context).apply { orientation = VERTICAL }
        val scroll = ScrollView(context).apply { addView(drawerList) }
        val maxDrawerH = minOf((360 * d).toInt(), (resources.displayMetrics.heightPixels * 0.56f).toInt())
        drawerContainer.addView(scroll, LayoutParams((228 * d).toInt(), maxDrawerH))

        addView(drawerContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            leftMargin = (8 * d).toInt()
        })

        refreshSlotHighlight()
    }

    fun setActiveColor(color: Int) {
        colorDot.background = StudioOverlayTokens.swatchCircleBackground(color, d)
    }

    fun toggleDrawer(category: BrushCategory? = null) {
        if (category != null) activeCategory = category
        setDrawerOpen(!drawerOpen || category != null)
    }

    fun setDrawerOpen(open: Boolean) {
        drawerOpen = open
        drawerContainer.visibility = if (open) VISIBLE else GONE
        if (open) rebuildDrawer()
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
        drawerTitle.text = activeCategory.displayName
        drawerList.removeAllViews()
        val presets = BrushLibraryCatalog.byCategory(activeCategory, customPresets)
        if (presets.isEmpty()) {
            drawerList.addView(TextView(context).apply {
                text = "No custom brushes yet.\nTap Studio ✦ to craft one."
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
                val badge = if (preset.spec.glazeMode) " · Glaze" else ""
                text = preset.name + badge
                textSize = 12.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_PRIMARY)
            }
            val descRow = TextView(context).apply {
                text = preset.description.ifEmpty { "Size ${preset.spec.baseWidthWorld.toInt()}px" }
                textSize = 10f
                maxLines = 1
                setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            }
            textCol.addView(titleRow)
            textCol.addView(descRow)

            val editBtn = TextView(context).apply {
                text = "⚙"
                textSize = 14f
                gravity = Gravity.CENTER
                contentDescription = "Edit ${preset.name} in Brush Studio"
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
