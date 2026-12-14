package com.example.zoomart.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.example.zoomart.AppSettings
import com.example.zoomart.R
import com.example.zoomart.model.BrushPuckItemId
import com.example.zoomart.model.HudConfig
import com.example.zoomart.model.HudItemConfig
import com.example.zoomart.model.HudPlacement
import com.example.zoomart.model.HudPreferencesStore
import com.example.zoomart.model.HudSurface
import com.example.zoomart.model.LagoonWedgeId
import com.example.zoomart.model.LeftPaletteItemId
import com.example.zoomart.model.PuckCenterAction
import com.example.zoomart.model.TopPillItemId
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens

/**
 * Full Toolbar & HUD Customization Sheet supporting all 4 HUD surfaces:
 *  - Top Pill
 *  - Left Palette
 *  - Lagoon Radial Wedges
 *  - Brush Puck
 *
 * Provides HUD vs. Modal vs. Hidden placement controls (with anti-lockout guards),
 * drag-and-drop plus accessible Up/Down reordering, and per-tab / global resets.
 */
class HudCustomizeContentView(
    context: Context,
    initialConfig: HudConfig,
    initialSurface: HudSurface = HudSurface.TOP_PILL,
    private val onApplyConfig: (HudConfig, Boolean) -> Unit,
    private val onClose: () -> Unit,
    private val onCancel: () -> Unit = onClose,
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private val tabButtons = LinkedHashMap<HudSurface, TextView>()
    private val rowsContainer: LinearLayout
    private val surfaceOptionsContainer: LinearLayout
    private val rowsScroll: ScrollView
    internal val closeButton: TextView
    internal val cancelButton: Button
    internal val doneButton: Button

    var config: HudConfig = initialConfig.normalized()
        private set

    private var entryConfig: HudConfig = config
    private var entryLagoonMirrored: Boolean = AppSettings.getLagoonMirrored(context)
    private var entryShowBrushPuck: Boolean = AppSettings.getShowBrushPuck(context)

    var activeSurface: HudSurface = initialSurface
        private set

    init {
        orientation = VERTICAL
        background = StudioOverlayTokens.studioModalBackground(d)
        GlassStyle.applySpatialElevation(this, GlassStyle.Z_MODAL, cornerRadiusDp = 18f)
        val p = (14 * d).toInt()
        setPadding(p, (12 * d).toInt(), p, (12 * d).toInt())
        isClickable = true
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View,
                info: AccessibilityNodeInfoCompat,
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.paneTitle = context.getString(R.string.hud_customize_title)
            }
        })

        // ----- Header -----
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(context).apply {
            text = context.getString(R.string.hud_customize_title)
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            ViewCompat.setAccessibilityHeading(this, true)
        }
        closeButton = TextView(context).apply {
            text = "✕"
            textSize = 15f
            gravity = Gravity.CENTER
            minWidth = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.hud_customize_close_a11y)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
            background = StudioOverlayTokens.chipBackground(d, false, cornerDp = 8f)
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(context)
                revertToEntry()
                onCancel()
            }
        }
        header.addView(titleTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(closeButton)
        addView(header)

        // ----- Surface Tabs -----
        val tabBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * d).toInt(), 0, (6 * d).toInt())
        }
        for (surface in HudSurface.entries) {
            val tv = TextView(context).apply {
                text = surfaceLabel(surface)
                textSize = 12f
                gravity = Gravity.CENTER
                minHeight = (48 * d).toInt()
                setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
                setOnClickListener {
                    GlassStyle.selectionTap(context)
                    selectSurface(surface)
                }
            }
            tabButtons[surface] = tv
            tabBar.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (6 * d).toInt()
            })
        }
        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabBar)
        }
        addView(tabScroll)

        surfaceOptionsContainer = LinearLayout(context).apply { orientation = VERTICAL }
        rowsContainer = LinearLayout(context).apply { orientation = VERTICAL }
        val scrollBody = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(surfaceOptionsContainer)
            addView(rowsContainer)
        }
        rowsScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            addView(scrollBody)
        }
        addView(rowsScroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // ----- Footer Buttons -----
        val footer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * d).toInt(), 0, 0)
        }
        val resetSurfaceBtn = footerButton(context.getString(R.string.hud_reset_surface), primary = false) {
            config = config.resetSurface(activeSurface)
            commitUpdate(true)
            Toast.makeText(context, context.getString(R.string.hud_reset_surface_toast), Toast.LENGTH_SHORT).show()
            rebuildBody()
        }
        val resetAllBtn = footerButton(context.getString(R.string.hud_reset_all), primary = false) {
            config = config.resetAll()
            AppSettings.putLagoonMirrored(context, false)
            AppSettings.putShowBrushPuck(context, true)
            commitUpdate(true)
            Toast.makeText(context, context.getString(R.string.hud_reset_all_toast), Toast.LENGTH_SHORT).show()
            rebuildBody()
        }
        cancelButton = footerButton(context.getString(R.string.cancel_action), primary = false) {
            revertToEntry()
            onCancel()
        }
        doneButton = footerButton(context.getString(R.string.done_action), primary = true) {
            onClose()
        }
        footer.addView(resetSurfaceBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        footer.addView(resetAllBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        footer.addView(View(context), LayoutParams(0, 1, 1f))
        footer.addView(cancelButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        footer.addView(doneButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        val footerScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(footer)
        }
        addView(footerScroll)

        refreshTabs()
        rebuildBody()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val effectiveHeightSpec = if (hMode == MeasureSpec.UNSPECIFIED) {
            val maxDialogH = minOf(
                (600 * d).toInt(),
                (resources.displayMetrics.heightPixels * 0.85f).toInt().coerceAtLeast((220 * d).toInt()),
            )
            MeasureSpec.makeMeasureSpec(maxDialogH, MeasureSpec.AT_MOST)
        } else {
            heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, effectiveHeightSpec)
    }

    fun updateState(newConfig: HudConfig, surface: HudSurface = activeSurface) {
        config = newConfig.normalized()
        entryConfig = config
        entryLagoonMirrored = AppSettings.getLagoonMirrored(context)
        entryShowBrushPuck = AppSettings.getShowBrushPuck(context)
        activeSurface = surface
        refreshTabs()
        rebuildBody()
    }

    /** Reverts any uncommitted live changes made while the modal was open. */
    fun revertToEntry() {
        config = entryConfig.normalized()
        AppSettings.putLagoonMirrored(context, entryLagoonMirrored)
        AppSettings.putShowBrushPuck(context, entryShowBrushPuck)
        onApplyConfig(config, true)
        refreshTabs()
        rebuildBody()
    }

    fun selectSurface(surface: HudSurface) {
        activeSurface = surface
        refreshTabs()
        rebuildBody()
        rowsScroll.scrollTo(0, 0)
    }

    private fun commitUpdate(immediate: Boolean = true) {
        config = config.normalized()
        onApplyConfig(config, immediate)
    }

    private fun refreshTabs() {
        for ((surface, tv) in tabButtons) {
            val active = surface == activeSurface
            tv.background = StudioOverlayTokens.chipBackground(d, active, cornerDp = 10f)
            tv.setTextColor(if (active) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_PRIMARY)
            tv.typeface = Typeface.create(Typeface.SANS_SERIF, if (active) Typeface.BOLD else Typeface.NORMAL)
            ViewCompat.setStateDescription(tv, if (active) context.getString(R.string.tool_selected) else null)
        }
    }

    private fun rebuildBody() {
        surfaceOptionsContainer.removeAllViews()
        when (activeSurface) {
            HudSurface.LEFT_PALETTE -> {
                surfaceOptionsContainer.addView(
                    toggleOptionRow(
                        context.getString(R.string.hud_left_palette_visible),
                        config.leftPaletteVisible,
                    ) { checked ->
                        config = config.copy(leftPaletteVisible = checked).normalized()
                        commitUpdate(true)
                    }
                )
            }
            HudSurface.LAGOON -> {
                surfaceOptionsContainer.addView(
                    toggleOptionRow(
                        context.getString(R.string.mirror_lagoon),
                        AppSettings.getLagoonMirrored(context),
                    ) { checked ->
                        AppSettings.putLagoonMirrored(context, checked)
                        commitUpdate(true)
                    }
                )
            }
            HudSurface.BRUSH_PUCK -> {
                surfaceOptionsContainer.addView(
                    toggleOptionRow(
                        context.getString(R.string.show_brush_puck),
                        AppSettings.getShowBrushPuck(context),
                    ) { checked ->
                        AppSettings.putShowBrushPuck(context, checked)
                        commitUpdate(true)
                    }
                )
                surfaceOptionsContainer.addView(puckCenterActionRow())
            }
            HudSurface.TOP_PILL -> Unit
        }

        rowsContainer.removeAllViews()
        val items = config.itemsFor(activeSurface)
        items.forEachIndexed { idx, item ->
            rowsContainer.addView(
                buildItemRow(item, idx, items.size),
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (5 * d).toInt()
                },
            )
        }
    }

    private fun toggleOptionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (48 * d).toInt()
            background = StudioOverlayTokens.studioCardBackground(d, false)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
        }
        val tv = TextView(context).apply {
            text = label
            textSize = 12.5f
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        val sw = Switch(context).apply {
            isChecked = checked
            contentDescription = label
            minimumHeight = (48 * d).toInt()
            setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        }
        row.addView(tv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(sw)
        val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        }
        row.layoutParams = lp
        return row
    }

    private fun puckCenterActionRow(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (48 * d).toInt()
            background = StudioOverlayTokens.studioCardBackground(d, false)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        }
        val title = TextView(context).apply {
            text = context.getString(R.string.hud_puck_center_action)
            textSize = 12.5f
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        val actionBtn = Button(context).apply {
            text = puckCenterActionLabel(config.puckCenterAction)
            textSize = 12f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            background = StudioOverlayTokens.chipBackground(d, true, cornerDp = 8f)
            setTextColor(StudioOverlayTokens.ACCENT_AMBER)
            setOnClickListener {
                val all = PuckCenterAction.entries
                val next = all[(all.indexOf(config.puckCenterAction) + 1) % all.size]
                config = config.copy(puckCenterAction = next).normalized()
                text = puckCenterActionLabel(next)
                commitUpdate(true)
            }
        }
        row.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(actionBtn)
        row.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        }
        return row
    }

    private fun buildItemRow(item: HudItemConfig, index: Int, total: Int): LinearLayout {
        val label = itemDisplayName(activeSurface, item.id)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (48 * d).toInt()
            background = StudioOverlayTokens.studioCardBackground(d, item.placement == HudPlacement.HUD)
            setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
        }

        // Drag handle
        val dragHandle = TextView(context).apply {
            text = "≡"
            textSize = 16f
            gravity = Gravity.CENTER
            minWidth = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.hud_drag_reorder_a11y, label)
            setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            setOnLongClickListener { v ->
                val clip = ClipData.newPlainText("hud_idx", index.toString())
                val shadow = DragShadowBuilder(row)
                v.startDragAndDrop(clip, shadow, index, 0)
                true
            }
        }
        row.setOnDragListener { _, event ->
            if (event.action == DragEvent.ACTION_DROP) {
                val fromIdx = (event.localState as? Int)
                    ?: event.clipData?.getItemAt(0)?.text?.toString()?.toIntOrNull()
                    ?: -1
                if (fromIdx in 0 until total && fromIdx != index) {
                    config = config.moveItem(activeSurface, fromIdx, index)
                    commitUpdate(true)
                    rebuildBody()
                }
            }
            true
        }
        row.addView(dragHandle)

        // Item label
        val nameTv = TextView(context).apply {
            text = label
            textSize = 12.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(
                if (item.placement == HudPlacement.HIDDEN) StudioOverlayTokens.TEXT_SECONDARY
                else StudioOverlayTokens.TEXT_PRIMARY
            )
        }
        row.addView(nameTv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = (4 * d).toInt()
        })

        // Accessible Up/Down reorder buttons
        if (index > 0) {
            row.addView(smallControlBtn("↑", context.getString(R.string.quick_tools_move_up_a11y, label)) {
                config = config.moveItem(activeSurface, index, index - 1)
                commitUpdate(true)
                rebuildBody()
            })
        }
        if (index < total - 1) {
            row.addView(smallControlBtn("↓", context.getString(R.string.quick_tools_move_down_a11y, label)) {
                config = config.moveItem(activeSurface, index, index + 1)
                commitUpdate(true)
                rebuildBody()
            })
        }

        // Placement cycle button
        val allowed = config.allowedPlacements(activeSurface, item.id)
        val locked = allowed.size <= 1
        val placementLabel = if (locked) context.getString(R.string.hud_placement_locked) else placementText(item.placement)
        val placeBtn = Button(context).apply {
            text = placementLabel
            textSize = 11.5f
            isAllCaps = false
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.hud_placement_cycle_a11y, label, placementLabel)
            background = StudioOverlayTokens.chipBackground(d, item.placement == HudPlacement.HUD, cornerDp = 8f)
            setTextColor(
                when {
                    locked -> StudioOverlayTokens.ACCENT_TEAL
                    item.placement == HudPlacement.HUD -> StudioOverlayTokens.ACCENT_AMBER
                    item.placement == HudPlacement.MODAL -> StudioOverlayTokens.TEXT_PRIMARY
                    else -> StudioOverlayTokens.TEXT_SECONDARY
                }
            )
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            setOnClickListener {
                GlassStyle.selectionTap(context)
                if (locked) {
                    Toast.makeText(context, context.getString(R.string.hud_cannot_hide_toast), Toast.LENGTH_SHORT).show()
                } else {
                    config = config.cyclePlacement(activeSurface, item.id)
                    commitUpdate(true)
                    rebuildBody()
                }
            }
        }
        row.addView(placeBtn)
        return row
    }

    private fun smallControlBtn(glyph: String, desc: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = glyph
        textSize = 14f
        gravity = Gravity.CENTER
        minWidth = (48 * d).toInt()
        minHeight = (48 * d).toInt()
        contentDescription = desc
        setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        setBackgroundColor(Color.TRANSPARENT)
        Springs.attachPressFeedback(this)
        setOnClickListener {
            GlassStyle.selectionTap(context)
            onClick()
        }
    }

    private fun footerButton(label: String, primary: Boolean, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        minimumHeight = (48 * d).toInt()
        minHeight = (48 * d).toInt()
        setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        if (primary) {
            background = StudioOverlayTokens.primaryActionBackground(d)
            setTextColor(StudioOverlayTokens.ORBIT_NAVY)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        } else {
            background = StudioOverlayTokens.chipBackground(d, false, cornerDp = 10f)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        Springs.attachPressFeedback(this)
        setOnClickListener {
            GlassStyle.selectionTap(context)
            onClick()
        }
    }

    private fun surfaceLabel(surface: HudSurface): String = context.getString(
        when (surface) {
            HudSurface.TOP_PILL -> R.string.hud_surface_top_pill
            HudSurface.LEFT_PALETTE -> R.string.hud_surface_left_palette
            HudSurface.LAGOON -> R.string.hud_surface_lagoon
            HudSurface.BRUSH_PUCK -> R.string.hud_surface_brush_puck
        }
    )

    private fun placementText(p: HudPlacement): String = context.getString(
        when (p) {
            HudPlacement.HUD -> R.string.hud_placement_hud
            HudPlacement.MODAL -> R.string.hud_placement_modal
            HudPlacement.HIDDEN -> R.string.hud_placement_hidden
        }
    )

    fun puckCenterActionLabel(action: PuckCenterAction): String = context.getString(
        when (action) {
            PuckCenterAction.TOGGLE_ERASER -> R.string.hud_puck_action_eraser
            PuckCenterAction.UNDO -> R.string.hud_puck_action_undo
            PuckCenterAction.REDO -> R.string.hud_puck_action_redo
            PuckCenterAction.QUICK_TOOLS -> R.string.hud_puck_action_quick_tools
            PuckCenterAction.COLOR_PICKER -> R.string.hud_puck_action_color
            PuckCenterAction.COLORLESS_BLENDER -> R.string.hud_puck_action_blender
        }
    )

    private fun itemDisplayName(surface: HudSurface, id: String): String = when (surface) {
        HudSurface.TOP_PILL -> when (TopPillItemId.fromId(id)) {
            TopPillItemId.QUICK_TOOLS -> context.getString(R.string.dock_quick_tools)
            TopPillItemId.UNDO -> context.getString(R.string.dock_undo)
            TopPillItemId.REDO -> context.getString(R.string.dock_redo)
            TopPillItemId.SELECT -> context.getString(R.string.dock_select)
            TopPillItemId.LAYERS -> context.getString(R.string.dock_layers)
            TopPillItemId.DELETE -> context.getString(R.string.dock_delete)
            TopPillItemId.MORE -> context.getString(R.string.more_short)
            TopPillItemId.BRUSH_PANEL -> context.getString(R.string.hud_item_brush_panel)
            TopPillItemId.BRUSH_STUDIO -> context.getString(R.string.hud_item_brush_studio)
            TopPillItemId.DRAWING_AIDS -> context.getString(R.string.drawing_aids)
            TopPillItemId.PICK -> context.getString(R.string.dock_pick)
            TopPillItemId.SHAPES -> context.getString(R.string.dock_shapes)
            TopPillItemId.BLEND -> context.getString(R.string.dock_blend)
            TopPillItemId.LAZY -> context.getString(R.string.dock_lazy)
            TopPillItemId.IMAGE -> context.getString(R.string.dock_image)
            TopPillItemId.PINS -> context.getString(R.string.dock_pins)
            TopPillItemId.IMPORT -> context.getString(R.string.dock_import)
            TopPillItemId.TEXT -> context.getString(R.string.dock_text)
            TopPillItemId.CLEAR -> context.getString(R.string.dock_clear)
            TopPillItemId.ZOOM_OUT -> context.getString(R.string.dock_zoom_out)
            TopPillItemId.ZOOM_IN -> context.getString(R.string.dock_zoom_in)
            TopPillItemId.PNG -> context.getString(R.string.dock_png)
            TopPillItemId.VIDEO -> context.getString(R.string.dock_video)
            TopPillItemId.DEMO -> context.getString(R.string.dock_demo)
            TopPillItemId.CUSTOMIZE_HUD -> context.getString(R.string.hud_item_customize)
            TopPillItemId.SETTINGS -> context.getString(R.string.hud_item_settings)
            null -> id
        }
        HudSurface.LEFT_PALETTE -> when (LeftPaletteItemId.fromId(id)) {
            LeftPaletteItemId.PENCILS -> context.getString(R.string.slot_pencil)
            LeftPaletteItemId.MARKERS -> context.getString(R.string.slot_copic)
            LeftPaletteItemId.AIRBRUSH_PAINT -> context.getString(R.string.slot_paint)
            LeftPaletteItemId.SMUDGE_ERASE -> context.getString(R.string.slot_smudge)
            LeftPaletteItemId.CUSTOM -> context.getString(R.string.slot_studio)
            LeftPaletteItemId.COLOR_SWATCH -> context.getString(R.string.hud_left_color_swatch)
            LeftPaletteItemId.COLORLESS_BLENDER -> context.getString(R.string.hud_left_blender)
            null -> id
        }
        HudSurface.LAGOON -> when (LagoonWedgeId.fromId(id)) {
            LagoonWedgeId.FILE_CANVAS -> context.getString(R.string.lagoon_file)
            LagoonWedgeId.EDIT_TRANSFORM -> context.getString(R.string.lagoon_edit)
            LagoonWedgeId.BRUSH_COLOR -> context.getString(R.string.lagoon_brush)
            LagoonWedgeId.TOOLS_GUIDES -> context.getString(R.string.lagoon_guides)
            LagoonWedgeId.VIEW_NAV -> context.getString(R.string.lagoon_view)
            LagoonWedgeId.UI_TOGGLE -> context.getString(R.string.lagoon_ui)
            null -> id
        }
        HudSurface.BRUSH_PUCK -> when (BrushPuckItemId.fromId(id)) {
            BrushPuckItemId.MODE_TOGGLE -> context.getString(R.string.hud_puck_item_mode)
            BrushPuckItemId.REPOSITION_HANDLE -> context.getString(R.string.hud_puck_item_move)
            BrushPuckItemId.QUICK_MENU -> context.getString(R.string.hud_puck_item_quick)
            null -> id
        }
    }
}

/**
 * Full-screen scrim + centered responsive card hosting [HudCustomizeContentView]
 * inside [OverlayLayer]. Also provides [showDialog] for launching from [SettingsActivity].
 */
class HudCustomizeModal(
    context: Context,
    initialConfig: HudConfig,
    private val onConfigUpdated: (HudConfig) -> Unit,
    private val onDismissRequested: () -> Unit,
) : FrameLayout(context) {

    private val d = resources.displayMetrics.density
    private var scrimDownActive: Boolean = false
    internal val contentView: HudCustomizeContentView

    val isOpen: Boolean get() = visibility == VISIBLE
    val activeSurface: HudSurface get() = contentView.activeSurface

    init {
        visibility = GONE
        isClickable = true
        setBackgroundColor(0x660D0C0B)
        setOnClickListener { cancelAndClose() }

        contentView = HudCustomizeContentView(
            context = context,
            initialConfig = initialConfig,
            onApplyConfig = { updated, _ -> onConfigUpdated(updated) },
            onClose = { close() },
            onCancel = { close() },
        )
        contentView.isClickable = true
        val dm = resources.displayMetrics
        addView(
            contentView,
            LayoutParams(
                computeModalWidth(dm.widthPixels),
                computeModalHeight(dm.heightPixels),
                Gravity.CENTER,
            ),
        )
    }

    fun open(config: HudConfig, surface: HudSurface = HudSurface.TOP_PILL) {
        contentView.updateState(config, surface)
        visibility = VISIBLE
        val pw = (parent as? View)?.width ?: width
        val ph = (parent as? View)?.height ?: height
        if (pw > 0 && ph > 0) adaptToViewport(pw, ph)
        Springs.showPop(contentView)
    }

    fun close() {
        visibility = GONE
        onDismissRequested()
    }

    /** Reverts uncommitted customization edits and closes the modal. */
    fun cancelAndClose() {
        contentView.revertToEntry()
        close()
    }

    internal fun closeButtonForTest(): TextView = contentView.closeButton
    internal fun cancelButtonForTest(): Button = contentView.cancelButton
    internal fun doneButtonForTest(): Button = contentView.doneButton

    fun adaptToViewport(viewportW: Int, viewportH: Int) {
        if (viewportW <= 0 || viewportH <= 0) return
        val w = computeModalWidth(viewportW)
        val h = computeModalHeight(viewportH)
        val lp = contentView.layoutParams as? LayoutParams ?: return
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            lp.gravity = Gravity.CENTER
            contentView.layoutParams = lp
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) adaptToViewport(w, h)
    }

    override fun onHoverEvent(event: android.view.MotionEvent): Boolean {
        if (visibility == VISIBLE) return true
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (visibility != VISIBLE) return super.onTouchEvent(event)
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                scrimDownActive = true
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> return true
            android.view.MotionEvent.ACTION_UP -> {
                if (scrimDownActive) {
                    scrimDownActive = false
                    performClick()
                }
                return true
            }
            android.view.MotionEvent.ACTION_CANCEL -> {
                scrimDownActive = false
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun computeModalWidth(viewportW: Int): Int {
        val margin = (20 * d).toInt()
        val avail = (viewportW - margin).coerceAtLeast((240 * d).toInt().coerceAtMost(viewportW))
        return minOf((480 * d).toInt(), avail)
    }

    private fun computeModalHeight(viewportH: Int): Int {
        val margin = (20 * d).toInt()
        val avail = (viewportH - margin).coerceAtLeast((220 * d).toInt().coerceAtMost(viewportH))
        return minOf((600 * d).toInt(), avail)
    }

    companion object {
        fun showDialog(
            activity: Activity,
            initialSurface: HudSurface = HudSurface.TOP_PILL,
            onUpdated: (HudConfig) -> Unit = {},
        ) {
            var dialog: AlertDialog? = null
            var committed = false
            val content = HudCustomizeContentView(
                context = activity,
                initialConfig = HudPreferencesStore.load(activity),
                initialSurface = initialSurface,
                onApplyConfig = { updated, _ ->
                    HudPreferencesStore.save(activity, updated)
                    onUpdated(updated)
                },
                onClose = {
                    committed = true
                    dialog?.dismiss()
                },
                onCancel = {
                    dialog?.dismiss()
                },
            )
            dialog = AlertDialog.Builder(activity)
                .setView(content)
                .create().apply {
                    setOnCancelListener {
                        if (!committed) content.revertToEntry()
                    }
                }
            dialog.show()
        }
    }
}
