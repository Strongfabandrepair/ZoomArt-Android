package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.example.zoomart.R
import com.example.zoomart.model.BrushCategory
import com.example.zoomart.model.BrushLibraryCatalog
import com.example.zoomart.model.BrushPreset
import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.DynamicsCurve
import com.example.zoomart.model.GrainTexture
import com.example.zoomart.model.PresetToolMode
import com.example.zoomart.model.StampShape
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokePoint
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Custom Brush Studio Modal (Pro / Procreate parity) mapped onto ZoomArt's
 * dark-glass orbital palette. Features:
 *  - Live interactive test scratchpad (plus automatic S-curve stroke preview)
 *  - 4 tabs: Properties, Texture, Dynamics, Wet Mix
 *  - Full BrushPreset JSON export/import, Reset to Default, Save/Duplicate Brush
 */
class BrushStudioModal(
    context: Context,
    private val onSpecLiveChanged: (BrushSpec) -> Unit,
    private val onSaveCustomPreset: (BrushPreset) -> Unit,
    private val onImportPreset: (BrushPreset) -> Unit,
    private val onDismissRequested: () -> Unit,
) : FrameLayout(context) {

    enum class Tab(val title: String) {
        PROPERTIES("Properties"),
        TEXTURE("Texture"),
        DYNAMICS("Dynamics"),
        WET_MIX("Wet Mix"),
    }

    private val d = resources.displayMetrics.density
    private var editingPreset: BrushPreset? = null
    private var entryPreset: BrushPreset? = null
    private var originalSpec: BrushSpec = BrushSpec()
    private var entrySpec: BrushSpec = BrushSpec()
    private var workingSpec: BrushSpec = BrushSpec()
    private var activeTab: Tab = Tab.PROPERTIES
    private var scrimDownActive: Boolean = false

    val isOpen: Boolean get() = visibility == VISIBLE
    val currentTab: Tab get() = activeTab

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
    val currentWorkingSpec: BrushSpec get() = workingSpec
    val currentEditingPresetId: String? get() = editingPreset?.id

    private val card: LinearLayout
    private val titleLabel: TextView
    private val closeBtn: TextView
    private val cancelBtn: Button
    private val doneBtn: Button
    private val tabButtons = LinkedHashMap<Tab, TextView>()
    private val tabContentContainer: LinearLayout
    private val scratchpad: StudioScratchpadView

    init {
        visibility = GONE
        isClickable = true // Scrim blocks touches behind modal when open
        setBackgroundColor(0x660D0C0B)

        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = StudioOverlayTokens.studioModalBackground(d)
            GlassStyle.applySpatialElevation(this, GlassStyle.Z_MODAL, cornerRadiusDp = 18f)
            val p = (16 * d).toInt()
            setPadding(p, (14 * d).toInt(), p, (14 * d).toInt())
            isClickable = true
        }

        // ----- Header -----
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleLabel = TextView(context).apply {
            text = context.getString(
                R.string.brush_studio_header_fmt,
                context.getString(R.string.brush_studio_header_default),
            )
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        val jsonBtn = compactActionButton("JSON") { showJsonDialog() }
        closeBtn = compactActionButton("✕", context.getString(R.string.close_studio_a11y)) { cancelAndClose() }.apply {
            setTextColor(StudioOverlayTokens.ICON_CYAN)
        }
        header.addView(titleLabel, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(jsonBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        header.addView(closeBtn)
        card.addView(header)

        // ----- Tabs -----
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
        }
        for (tab in Tab.entries) {
            val tv = TextView(context).apply {
                text = tabTitle(tab)
                textSize = 12.5f
                gravity = Gravity.CENTER
                minHeight = (48 * d).toInt()
                setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
                setOnClickListener {
                    GlassStyle.selectionTap(context)
                    activeTab = tab
                    refreshTabs()
                    rebuildTabContent()
                }
            }
            tabButtons[tab] = tv
            tabBar.addView(tv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = (2 * d).toInt()
                rightMargin = (2 * d).toInt()
            })
        }
        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(tabBar)
        }
        card.addView(tabScroll)

        // ----- Live Scratchpad / Stroke Preview -----
        val previewFrame = FrameLayout(context).apply {
            background = StudioOverlayTokens.studioCardBackground(d)
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
        }
        scratchpad = StudioScratchpadView(context)
        previewFrame.addView(scratchpad, LayoutParams(LayoutParams.MATCH_PARENT, (112 * d).toInt()))
        val previewTag = TextView(context).apply {
            text = context.getString(R.string.stroke_preview_hint)
            textSize = 10.5f
            setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            setPadding((8 * d).toInt(), (4 * d).toInt(), 0, 0)
        }
        previewFrame.addView(previewTag, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        val clearPadBtn = TextView(context).apply {
            text = context.getString(R.string.clear_action)
            textSize = 11f
            gravity = Gravity.CENTER
            minWidth = (48 * d).toInt()
            minHeight = (48 * d).toInt()
            contentDescription = context.getString(R.string.clear_preview_a11y)
            setTextColor(StudioOverlayTokens.ACCENT_TEAL)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            setOnClickListener { scratchpad.clearUserStrokes() }
        }
        previewFrame.addView(clearPadBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
        card.addView(previewFrame, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (10 * d).toInt()
        })

        // ----- Scrollable Tab Body -----
        tabContentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            addView(tabContentContainer)
        }
        card.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // ----- Footer Buttons -----
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * d).toInt(), 0, 0)
        }
        val resetBtn = footerButton(context.getString(R.string.reset_to_default), primary = false) {
            workingSpec = originalSpec
            applyLiveSpec()
            rebuildTabContent()
        }
        val saveBtn = footerButton(context.getString(R.string.save_brush_caps), primary = false) { promptSavePreset() }
        cancelBtn = footerButton(context.getString(R.string.cancel_action), primary = false) { cancelAndClose() }
        doneBtn = footerButton(context.getString(R.string.done_action), primary = true) { close() }
        footer.addView(resetBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        footer.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        footer.addView(saveBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        footer.addView(cancelBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        footer.addView(doneBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        val footerScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(footer)
        }
        card.addView(footerScroll)

        val dm = resources.displayMetrics
        val marginPx = (24 * d).toInt()
        val cardW = minOf((560 * d).toInt(), (dm.widthPixels - marginPx).coerceAtLeast(240.coerceAtMost(dm.widthPixels)))
        val cardH = minOf((680 * d).toInt(), (dm.heightPixels - marginPx).coerceAtLeast(240.coerceAtMost(dm.heightPixels)))
        addView(card, LayoutParams(cardW, cardH, Gravity.CENTER))

        // Tap outside modal scrim cancels uncommitted changes and closes
        setOnClickListener { cancelAndClose() }
    }

    private fun tabTitle(tab: Tab): String = context.getString(
        when (tab) {
            Tab.PROPERTIES -> R.string.tab_properties
            Tab.TEXTURE -> R.string.tab_texture
            Tab.DYNAMICS -> R.string.tab_dynamics
            Tab.WET_MIX -> R.string.tab_wet_mix
        }
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val marginPx = (24 * d).toInt()
        val targetW = minOf((560 * d).toInt(), (w - marginPx).coerceAtLeast(240.coerceAtMost(w)))
        val targetH = minOf((680 * d).toInt(), (h - marginPx).coerceAtLeast(240.coerceAtMost(h)))
        val lp = card.layoutParams as? LayoutParams ?: return
        if (lp.width != targetW || lp.height != targetH) {
            lp.width = targetW
            lp.height = targetH
            card.layoutParams = lp
        }
    }

    fun restoreState(
        spec: BrushSpec,
        editingPresetId: String?,
        tab: Tab,
        customPresets: List<BrushPreset> = emptyList(),
    ) {
        val resolved = editingPresetId?.let { BrushLibraryCatalog.byId(it, customPresets) }
        editingPreset = resolved
        entryPreset = resolved
        originalSpec = resolved?.spec ?: spec
        entrySpec = spec
        workingSpec = spec
        activeTab = tab
        titleLabel.text = context.getString(
            R.string.brush_studio_header_fmt,
            resolved?.name ?: context.getString(R.string.brush_studio_header_default),
        )
        scratchpad.brushSpec = workingSpec
        refreshTabs()
        rebuildTabContent()
        alpha = 1f
        scaleX = 1f
        scaleY = 1f
        visibility = VISIBLE
    }

    fun openFor(preset: BrushPreset?, currentSpec: BrushSpec) {
        editingPreset = preset
        entryPreset = preset
        originalSpec = preset?.spec ?: currentSpec
        entrySpec = currentSpec
        workingSpec = currentSpec
        titleLabel.text = context.getString(
            R.string.brush_studio_header_fmt,
            preset?.name ?: context.getString(R.string.brush_studio_header_default),
        )
        scratchpad.brushSpec = workingSpec
        scratchpad.clearUserStrokes()
        refreshTabs()
        rebuildTabContent()
        visibility = VISIBLE
        Springs.showPop(card)
    }

    fun close() {
        visibility = GONE
        onDismissRequested()
    }

    /** Reverts any uncommitted live slider/property edits and closes the modal. */
    fun cancelAndClose() {
        editingPreset = entryPreset
        workingSpec = entrySpec
        applyLiveSpec()
        visibility = GONE
        onDismissRequested()
    }

    internal fun closeButtonForTest(): TextView = closeBtn
    internal fun cancelButtonForTest(): Button = cancelBtn
    internal fun doneButtonForTest(): Button = doneBtn

    private fun applyLiveSpec() {
        scratchpad.brushSpec = workingSpec
        onSpecLiveChanged(workingSpec)
    }

    private fun refreshTabs() {
        for ((tab, tv) in tabButtons) {
            val active = tab == activeTab
            tv.background = StudioOverlayTokens.chipBackground(d, active, cornerDp = 8f)
            tv.setTextColor(if (active) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_SECONDARY)
            tv.typeface = Typeface.create(Typeface.SANS_SERIF, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun rebuildTabContent() {
        tabContentContainer.removeAllViews()
        when (activeTab) {
            Tab.PROPERTIES -> buildPropertiesTab()
            Tab.TEXTURE -> buildTextureTab()
            Tab.DYNAMICS -> buildDynamicsTab()
            Tab.WET_MIX -> buildWetMixTab()
        }
    }

    private fun buildPropertiesTab() {
        val spacingPct = if (workingSpec.baseWidthWorld > 0.1f) {
            ((workingSpec.spacingWorld / workingSpec.baseWidthWorld) * 100f).toInt().coerceIn(0, 200)
        } else 0
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_size), "${workingSpec.baseWidthWorld.toInt()} px", 1, 160, workingSpec.baseWidthWorld.toInt()) { v ->
            workingSpec = workingSpec.copy(baseWidthWorld = v.toFloat())
            applyLiveSpec()
            "$v px"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_opacity), "${(workingSpec.opacity * 100).toInt()}%", 1, 100, (workingSpec.opacity * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(opacity = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_flow), "${(workingSpec.flow * 100).toInt()}%", 5, 100, (workingSpec.flow * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(flow = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_spacing), "$spacingPct%", 0, 200, spacingPct) { v ->
            val sp = if (v == 0) 0f else (workingSpec.baseWidthWorld * (v / 100f)).coerceAtLeast(0.4f)
            workingSpec = workingSpec.copy(spacingWorld = sp)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_streamline), "${(workingSpec.streamline * 100).toInt()}%", 0, 100, (workingSpec.streamline * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(streamline = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_scatter), "${workingSpec.scatterWorld.toInt()} px", 0, 60, workingSpec.scatterWorld.toInt()) { v ->
            workingSpec = workingSpec.copy(scatterWorld = v.toFloat())
            applyLiveSpec()
            "$v px"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_rotation_jitter), "${workingSpec.rotationJitterDeg.toInt()}°", 0, 360, workingSpec.rotationJitterDeg.toInt()) { v ->
            workingSpec = workingSpec.copy(rotationJitterDeg = v.toFloat())
            applyLiveSpec()
            "$v°"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_start_taper), "${(workingSpec.taperStart * 200).toInt()}%", 0, 100, (workingSpec.taperStart * 200).toInt()) { v ->
            workingSpec = workingSpec.copy(taperStart = v / 200f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_end_taper), "${(workingSpec.taperEnd * 200).toInt()}%", 0, 100, (workingSpec.taperEnd * 200).toInt()) { v ->
            workingSpec = workingSpec.copy(taperEnd = v / 200f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_tip_sharpness), "${(workingSpec.tipSharpness * 100).toInt()}%", 0, 100, (workingSpec.tipSharpness * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(tipSharpness = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(switchCard(context.getString(R.string.studio_follow_dir), workingSpec.followDirection) { c ->
            workingSpec = workingSpec.copy(followDirection = c)
            applyLiveSpec()
        })
        tabContentContainer.addView(switchCard(context.getString(R.string.studio_glaze_mode), workingSpec.glazeMode) { c ->
            workingSpec = workingSpec.copy(glazeMode = c)
            applyLiveSpec()
        })
    }

    private fun buildTextureTab() {
        tabContentContainer.addView(sectionHeader(context.getString(R.string.studio_shape_source)))
        val shapeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (shape in StampShape.entries) {
            val active = workingSpec.customStampId.isEmpty() && workingSpec.stampShape == shape
            val chip = optionChip(shape.name.lowercase().replaceFirstChar { it.uppercase() }, active) {
                workingSpec = workingSpec.copy(stampShape = shape, customStampId = "")
                applyLiveSpec()
                rebuildTabContent()
            }
            shapeRow.addView(chip, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = (4 * d).toInt()
            })
        }
        tabContentContainer.addView(shapeRow)

        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_hardness), "${(workingSpec.hardness * 100).toInt()}%", 0, 100, (workingSpec.hardness * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(hardness = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_roundness), "${(workingSpec.roundness * 100).toInt()}%", 10, 100, (workingSpec.roundness * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(roundness = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_nib_angle), "${workingSpec.angleDeg.toInt()}°", 0, 180, workingSpec.angleDeg.toInt().coerceIn(0, 180)) { v ->
            workingSpec = workingSpec.copy(angleDeg = v.toFloat())
            applyLiveSpec()
            "$v°"
        })

        tabContentContainer.addView(sectionHeader(context.getString(R.string.studio_grain_header)))
        val grainGrid1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val grainGrid2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        GrainTexture.entries.forEachIndexed { idx, grain ->
            val active = workingSpec.grainTexture == grain
            val label = when (grain) {
                GrainTexture.COLD_PRESS_WATERCOLOR -> context.getString(R.string.grain_watercolor)
                GrainTexture.ROUGH_TOOTH -> context.getString(R.string.grain_rough_tooth)
                GrainTexture.MARKER_BLEED -> context.getString(R.string.grain_marker)
                else -> grain.displayName
            }
            val chip = optionChip(label, active) {
                val depth = if (grain == GrainTexture.NONE) 0f else maxOf(workingSpec.grainDepth, 0.55f)
                workingSpec = workingSpec.copy(grainTexture = grain, grainDepth = depth)
                applyLiveSpec()
                rebuildTabContent()
            }
            val row = if (idx < 3) grainGrid1 else grainGrid2
            row.addView(chip, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = (4 * d).toInt()
                bottomMargin = (4 * d).toInt()
            })
        }
        tabContentContainer.addView(grainGrid1)
        tabContentContainer.addView(grainGrid2)

        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_grain_depth), "${(workingSpec.grainDepth * 100).toInt()}%", 0, 100, (workingSpec.grainDepth * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(grainDepth = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_grain_scale), "${(workingSpec.grainScale * 100).toInt()}%", 25, 400, (workingSpec.grainScale * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(grainScale = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_grain_contrast), "${(workingSpec.grainContrast * 100).toInt()}%", 20, 250, (workingSpec.grainContrast * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(grainContrast = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(switchCard(context.getString(R.string.studio_grain_world), workingSpec.grainWorldSpace) { c ->
            workingSpec = workingSpec.copy(grainWorldSpace = c)
            applyLiveSpec()
        })
    }

    private fun buildDynamicsTab() {
        tabContentContainer.addView(sectionHeader(context.getString(R.string.studio_size_curve)))
        val sizeCurveView = DynamicsCurveView(context).apply {
            curve = workingSpec.sizeCurve
            onCurveChanged = { c ->
                workingSpec = workingSpec.copy(sizeCurve = c)
                applyLiveSpec()
            }
        }
        tabContentContainer.addView(sizeCurveView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        })
        tabContentContainer.addView(curvePresetRow { preset ->
            workingSpec = workingSpec.copy(sizeCurve = preset)
            sizeCurveView.curve = preset
            applyLiveSpec()
        })

        tabContentContainer.addView(sectionHeader(context.getString(R.string.studio_opacity_curve)))
        tabContentContainer.addView(switchCard(context.getString(R.string.studio_pressure_opacity), workingSpec.pressureOpacity) { c ->
            workingSpec = workingSpec.copy(pressureOpacity = c)
            applyLiveSpec()
        })
        val opCurveView = DynamicsCurveView(context).apply {
            curve = workingSpec.opacityCurve
            onCurveChanged = { c ->
                workingSpec = workingSpec.copy(opacityCurve = c)
                applyLiveSpec()
            }
        }
        tabContentContainer.addView(opCurveView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        })

        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_min_width_ratio), "${(workingSpec.minWidthRatio * 100).toInt()}%", 0, 100, (workingSpec.minWidthRatio * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(minWidthRatio = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_tilt_size), "${(workingSpec.tiltToSize * 100).toInt()}%", 0, 100, (workingSpec.tiltToSize * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(tiltToSize = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_tilt_opacity), "${(workingSpec.tiltToOpacity * 100).toInt()}%", 0, 100, (workingSpec.tiltToOpacity * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(tiltToOpacity = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_vel_size), "${(workingSpec.velocityToSize * 100).toInt()}%", -100, 100, (workingSpec.velocityToSize * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(velocityToSize = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_vel_scatter), "${(workingSpec.velocityToScatter * 100).toInt()}%", 0, 100, (workingSpec.velocityToScatter * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(velocityToScatter = v / 100f)
            applyLiveSpec()
            "$v%"
        })
    }

    private fun buildWetMixTab() {
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_wet_mix_pull), "${(workingSpec.wetMix * 100).toInt()}%", 0, 100, (workingSpec.wetMix * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(wetMix = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_paint_load), "${(workingSpec.paintLoad * 100).toInt()}%", 0, 100, (workingSpec.paintLoad * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(paintLoad = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_dilution), "${(workingSpec.dilution * 100).toInt()}%", 0, 100, (workingSpec.dilution * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(dilution = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sectionHeader(context.getString(R.string.studio_color_dynamics)))
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_hue_jitter), "${(workingSpec.hueJitter * 100).toInt()}%", 0, 100, (workingSpec.hueJitter * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(hueJitter = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_sat_jitter), "${(workingSpec.saturationJitter * 100).toInt()}%", 0, 100, (workingSpec.saturationJitter * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(saturationJitter = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard(context.getString(R.string.studio_bri_jitter), "${(workingSpec.brightnessJitter * 100).toInt()}%", 0, 100, (workingSpec.brightnessJitter * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(brightnessJitter = v / 100f)
            applyLiveSpec()
            "$v%"
        })
    }

    private fun curvePresetRow(onPick: (DynamicsCurve) -> Unit): LinearLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            context.getString(R.string.curve_linear) to DynamicsCurve.LINEAR,
            context.getString(R.string.curve_soft) to DynamicsCurve.SOFT_TOUCH,
            context.getString(R.string.curve_firm) to DynamicsCurve.FIRM_PRESS,
            context.getString(R.string.curve_s) to DynamicsCurve.S_CURVE,
        )
        for ((name, c) in presets) {
            row.addView(optionChip(name, false) { onPick(c) }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = (4 * d).toInt()
                bottomMargin = (8 * d).toInt()
            })
        }
        return row
    }

    private fun promptSavePreset() {
        val defName = context.getString(R.string.brush_studio_header_default)
        val input = EditText(context).apply {
            setText("${editingPreset?.name ?: defName} ${context.getString(R.string.custom_suffix)}")
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.save_custom_preset_title)
            .setView(input)
            .setPositiveButton(R.string.save_action) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { defName }
                val newPreset = BrushPreset(
                    id = "custom_${System.currentTimeMillis()}",
                    name = name,
                    category = BrushCategory.CUSTOM,
                    toolMode = editingPreset?.toolMode ?: PresetToolMode.DRAW,
                    spec = workingSpec,
                    description = context.getString(R.string.saved_from_studio_desc),
                    builtIn = false,
                )
                editingPreset = newPreset
                titleLabel.text = context.getString(R.string.brush_studio_header_fmt, name)
                onSaveCustomPreset(newPreset)
                Toast.makeText(context, context.getString(R.string.saved_quoted, name), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    private fun showJsonDialog() {
        val defName = context.getString(R.string.brush_studio_header_default)
        val currentPreset = BrushPreset(
            id = editingPreset?.id ?: "custom_export",
            name = editingPreset?.name ?: defName,
            category = editingPreset?.category ?: BrushCategory.CUSTOM,
            toolMode = editingPreset?.toolMode ?: PresetToolMode.DRAW,
            spec = workingSpec,
            builtIn = false,
        )
        val input = EditText(context).apply {
            setText(currentPreset.toJson())
            textSize = 11f
            minLines = 5
            maxLines = 9
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.preset_json_title)
            .setView(input)
            .setPositiveButton(R.string.import_json_btn) { _, _ ->
                val parsed = BrushPreset.fromJson(input.text.toString())
                if (parsed != null) {
                    editingPreset = parsed.copy(builtIn = false)
                    workingSpec = parsed.spec
                    titleLabel.text = context.getString(R.string.brush_studio_header_fmt, parsed.name)
                    applyLiveSpec()
                    rebuildTabContent()
                    onImportPreset(parsed.copy(builtIn = false))
                    Toast.makeText(context, context.getString(R.string.imported_quoted, parsed.name), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, R.string.invalid_preset_json, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    private fun sectionHeader(text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 11.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setTextColor(StudioOverlayTokens.ACCENT_TEAL)
        setPadding((2 * d).toInt(), (8 * d).toInt(), 0, (4 * d).toInt())
    }

    private fun optionChip(label: String, active: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 11.5f
        gravity = Gravity.CENTER
        minHeight = (48 * d).toInt()
        setTextColor(if (active) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_PRIMARY)
        background = StudioOverlayTokens.chipBackground(d, active, cornerDp = 8f)
        setPadding((6 * d).toInt(), (7 * d).toInt(), (6 * d).toInt(), (7 * d).toInt())
        setOnClickListener {
            GlassStyle.selectionTap(context)
            onClick()
        }
    }

    private fun sliderCard(
        label: String,
        initialValueText: String,
        minVal: Int,
        maxVal: Int,
        currentVal: Int,
        onValue: (Int) -> String,
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = StudioOverlayTokens.studioCardBackground(d)
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
        }
        val topRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val nameTv = TextView(context).apply {
            text = label
            textSize = 12.5f
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        val valTv = TextView(context).apply {
            text = initialValueText
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.ACCENT_AMBER)
        }
        topRow.addView(nameTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        topRow.addView(valTv)
        card.addView(topRow)

        val range = (maxVal - minVal).coerceAtLeast(1)
        val seek = SeekBar(context).apply {
            max = range
            contentDescription = label
            minimumHeight = (48 * d).toInt()
            progress = (currentVal - minVal).coerceIn(0, range)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    valTv.text = onValue(minVal + progress)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        card.addView(seek, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, (48 * d).toInt()))
        card.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        }
        return card
    }

    private fun switchCard(label: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = StudioOverlayTokens.studioCardBackground(d)
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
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
        row.addView(tv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(sw)
        row.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        }
        return row
    }

    private fun compactActionButton(
        label: String,
        a11yDesc: String = label,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        text = label
        textSize = 12.5f
        gravity = Gravity.CENTER
        minWidth = (48 * d).toInt()
        minHeight = (48 * d).toInt()
        contentDescription = a11yDesc
        setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        background = StudioOverlayTokens.chipBackground(d, false, cornerDp = 8f)
        setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        Springs.attachPressFeedback(this)
        setOnClickListener { onClick() }
    }

    private fun footerButton(label: String, primary: Boolean, onClick: () -> Unit): Button = Button(context).apply {
        text = label
        textSize = 12.5f
        isAllCaps = false
        minHeight = (48 * d).toInt()
        setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
        if (primary) {
            background = StudioOverlayTokens.primaryActionBackground(d)
            setTextColor(StudioOverlayTokens.ORBIT_NAVY)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        } else {
            background = StudioOverlayTokens.chipBackground(d, false, cornerDp = 10f)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        Springs.attachPressFeedback(this)
        setOnClickListener { onClick() }
    }

    /** Live interactive scratchpad inside the Brush Studio modal. */
    private class StudioScratchpadView(context: Context) : View(context) {
        var brushSpec: BrushSpec = BrushSpec()
            set(value) {
                field = value
                invalidate()
            }

        private val d = resources.displayMetrics.density
        private val userStrokes = ArrayList<List<StrokePoint>>()
        private var currentStroke: MutableList<StrokePoint>? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val grainMat = android.graphics.Matrix()

        fun clearUserStrokes() {
            userStrokes.clear()
            currentStroke = null
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(StudioOverlayTokens.STUDIO_SCRATCHPAD_BG)
            val strokesToDraw = if (userStrokes.isNotEmpty() || currentStroke != null) {
                userStrokes + listOfNotNull(currentStroke)
            } else {
                listOf(buildSignatureSCurve())
            }
            for (pts in strokesToDraw) {
                renderPreviewStroke(canvas, pts)
            }
        }

        private fun buildSignatureSCurve(): List<StrokePoint> {
            val w = width.toFloat().coerceAtLeast(200f)
            val h = height.toFloat().coerceAtLeast(80f)
            val count = 48
            val out = ArrayList<StrokePoint>(count)
            for (i in 0 until count) {
                val t = i / (count - 1f)
                val x = w * (0.10f + 0.80f * t)
                val y = h * 0.56f - sin(t * 2f * PI).toFloat() * h * 0.24f
                val pressure = sin(t * PI).toFloat().coerceIn(0.08f, 1f)
                out.add(StrokePoint(x, y, pressure))
            }
            return out
        }

        private fun renderPreviewStroke(canvas: Canvas, pts: List<StrokePoint>) {
            if (pts.size < 2) return
            val b = brushSpec
            val previewColor = if (b.erase) 0xFFE8ECF5.toInt() else {
                // Ensure dark ink remains readable against dark scratchpad
                val lum = 0.299f * Color.red(b.color) + 0.587f * Color.green(b.color) + 0.114f * Color.blue(b.color)
                if (lum < 55f) 0xFFF2F5FA.toInt() else b.color
            }
            val effWidth = b.baseWidthWorld.coerceIn(2f, 44f) * d * 0.65f
            val spacing = if (b.spacingWorld > 0f) {
                (b.spacingWorld / b.baseWidthWorld.coerceAtLeast(1f) * effWidth).coerceAtLeast(1.2f)
            } else {
                (effWidth * 0.16f).coerceAtLeast(1.2f)
            }
            val rnd = java.util.Random(0x5EEDL)
            val dabMat = android.graphics.Matrix()
            val grainShader = if (b.grainTexture != GrainTexture.NONE && b.grainDepth > 0.01f) {
                BrushTextureCache.createTintedGrainShader(b.grainTexture, previewColor, b.grainDepth, b.grainContrast)?.also {
                    grainMat.reset()
                    grainMat.setScale(b.grainScale, b.grainScale)
                    it.setLocalMatrix(grainMat)
                }
            } else null

            var totalLen = 0f
            val cum = FloatArray(pts.size)
            for (i in 1 until pts.size) {
                totalLen += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
                cum[i] = totalLen
            }

            var nextD = 0f
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]; val p1 = pts[i]
                val dx = p1.x - p0.x; val dy = p1.y - p0.y
                val segLen = hypot(dx, dy)
                if (segLen < 0.2f) continue
                val tanDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                var t = nextD
                while (t <= segLen) {
                    val f = t / segLen
                    val x = p0.x + dx * f
                    val y = p0.y + dy * f
                    val press = p0.pressure01 + (p1.pressure01 - p0.pressure01) * f
                    val frac = if (totalLen > 1f) ((cum[i - 1] + t) / totalLen).coerceIn(0f, 1f) else 0.5f
                    var taper = 1f
                    if (b.taperStart > 0.001f && frac < b.taperStart) {
                        taper = minOf(taper, (frac / b.taperStart).toDouble().pow((0.5 + b.tipSharpness).toDouble()).toFloat())
                    }
                    if (b.taperEnd > 0.001f && frac > 1f - b.taperEnd) {
                        taper = minOf(taper, ((1f - frac) / b.taperEnd).toDouble().pow((0.5 + b.tipSharpness).toDouble()).toFloat())
                    }
                    val curvedP = b.sizeCurve.evaluate(press)
                    val shapedP = if (b.pressureResponse <= 0f) 1f else curvedP.pow(b.pressureResponse)
                    val radius = (effWidth * 0.5f * (b.minWidthRatio + (1f - b.minWidthRatio) * shapedP) * taper).coerceAtLeast(0.8f)
                    val loadMul = if (b.paintLoad < 0.99f) (1f - frac * (1f - b.paintLoad) * 0.7f).coerceAtLeast(0.2f) else 1f
                    val alphaInt = (b.alphaForDynamics(press) * loadMul * 255f).toInt().coerceIn(8, 255)
                    val dabColor = BrushTextureCache.applyColorJitter(previewColor, b.hueJitter, b.saturationJitter, b.brightnessJitter, rnd)
                    val scat = b.scatterWorld * 0.5f * rnd.nextFloat()
                    val sa = rnd.nextFloat() * 2f * PI.toFloat()
                    val rot = (if (b.followDirection) tanDeg else 0f) + b.angleDeg +
                        if (b.rotationJitterDeg > 0.5f) (rnd.nextFloat() - 0.5f) * b.rotationJitterDeg else 0f

                    canvas.save()
                    canvas.translate(x + cos(sa) * scat, y + sin(sa) * scat)
                    if (rot != 0f) canvas.rotate(rot)
                    if (b.roundness < 0.99f) canvas.scale(1f, b.roundness.coerceIn(0.1f, 1f))
                    if (grainShader != null && b.hardness >= 0.65f) {
                        paint.shader = grainShader
                        paint.alpha = alphaInt
                    } else if (b.hardness < 0.98f) {
                        val grad = BrushTextureCache.getSoftDabGradient(dabColor, alphaInt, b.hardness)
                        val rScale = radius.coerceAtLeast(0.5f)
                        dabMat.setScale(rScale, rScale)
                        grad.setLocalMatrix(dabMat)
                        paint.shader = grad
                        paint.alpha = 255
                    } else {
                        paint.shader = null
                        paint.color = dabColor
                        paint.alpha = alphaInt
                    }
                    when (b.stampShape) {
                        StampShape.CHISEL -> canvas.drawRect(-radius, -radius * 0.3f, radius, radius * 0.3f, paint)
                        else -> canvas.drawCircle(0f, 0f, radius, paint)
                    }
                    paint.shader = null
                    canvas.restore()
                    t += spacing
                }
                nextD = t - segLen
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    currentStroke = mutableListOf(StrokePoint(event.x, event.y, event.pressure.coerceIn(0.2f, 1f)))
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    currentStroke?.add(StrokePoint(event.x, event.y, event.pressure.coerceIn(0.2f, 1f)))
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    currentStroke?.let { if (it.size >= 2) userStrokes.add(it) }
                    currentStroke = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
