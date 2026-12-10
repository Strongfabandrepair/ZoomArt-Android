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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.example.zoomart.model.BrushCategory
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
    private var originalSpec: BrushSpec = BrushSpec()
    private var workingSpec: BrushSpec = BrushSpec()
    private var activeTab: Tab = Tab.PROPERTIES

    private val titleLabel: TextView
    private val tabButtons = LinkedHashMap<Tab, TextView>()
    private val tabContentContainer: LinearLayout
    private val scratchpad: StudioScratchpadView

    init {
        visibility = GONE
        isClickable = true // Scrim blocks touches behind modal when open
        setBackgroundColor(0x660B101C)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = StudioOverlayTokens.studioModalBackground(d)
            elevation = 14f * d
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
            text = "Brush Studio — Custom Brush"
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
        }
        val jsonBtn = compactActionButton("JSON") { showJsonDialog() }
        val closeBtn = compactActionButton("✕") { close() }
        header.addView(titleLabel, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(jsonBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            rightMargin = (6 * d).toInt()
        })
        header.addView(closeBtn)
        card.addView(header)

        // ----- Tabs -----
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * d).toInt(), 0, (10 * d).toInt())
        }
        for (tab in Tab.entries) {
            val tv = TextView(context).apply {
                text = tab.title
                textSize = 12.5f
                gravity = Gravity.CENTER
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
        card.addView(tabBar)

        // ----- Live Scratchpad / Stroke Preview -----
        val previewFrame = FrameLayout(context).apply {
            background = StudioOverlayTokens.studioCardBackground(d)
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
        }
        scratchpad = StudioScratchpadView(context)
        previewFrame.addView(scratchpad, LayoutParams(LayoutParams.MATCH_PARENT, (118 * d).toInt()))
        val previewTag = TextView(context).apply {
            text = "Stroke Preview · Draw here to test"
            textSize = 10.5f
            setTextColor(StudioOverlayTokens.TEXT_SECONDARY)
            setPadding((8 * d).toInt(), (4 * d).toInt(), 0, 0)
        }
        previewFrame.addView(previewTag, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        val clearPadBtn = TextView(context).apply {
            text = "Clear"
            textSize = 11f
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
        val resetBtn = footerButton("Reset to Default", primary = false) {
            workingSpec = originalSpec
            applyLiveSpec()
            rebuildTabContent()
        }
        val saveBtn = footerButton("Save Brush", primary = false) { promptSavePreset() }
        val doneBtn = footerButton("Done", primary = true) { close() }
        footer.addView(resetBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        footer.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        footer.addView(saveBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            rightMargin = (8 * d).toInt()
        })
        footer.addView(doneBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        card.addView(footer)

        val dm = resources.displayMetrics
        val cardW = minOf((dm.widthPixels * 0.88f).toInt(), (440 * d).toInt())
        val cardH = minOf((dm.heightPixels * 0.82f).toInt(), (620 * d).toInt())
        addView(card, LayoutParams(cardW, cardH, Gravity.CENTER))

        // Tap outside modal scrim closes it
        setOnClickListener { close() }
    }

    fun openFor(preset: BrushPreset?, currentSpec: BrushSpec) {
        editingPreset = preset
        originalSpec = preset?.spec ?: currentSpec
        workingSpec = currentSpec
        titleLabel.text = "Brush Studio — ${preset?.name ?: "Custom Brush"}"
        scratchpad.brushSpec = workingSpec
        scratchpad.clearUserStrokes()
        refreshTabs()
        rebuildTabContent()
        visibility = VISIBLE
        alpha = 0f
        scaleX = 0.94f
        scaleY = 0.94f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start()
    }

    fun close() {
        visibility = GONE
        onDismissRequested()
    }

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
        tabContentContainer.addView(sliderCard("Size", "${workingSpec.baseWidthWorld.toInt()} px", 1, 160, workingSpec.baseWidthWorld.toInt()) { v ->
            workingSpec = workingSpec.copy(baseWidthWorld = v.toFloat())
            applyLiveSpec()
            "$v px"
        })
        tabContentContainer.addView(sliderCard("Opacity", "${(workingSpec.opacity * 100).toInt()}%", 1, 100, (workingSpec.opacity * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(opacity = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Flow", "${(workingSpec.flow * 100).toInt()}%", 5, 100, (workingSpec.flow * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(flow = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Stamp Spacing", "$spacingPct%", 0, 200, spacingPct) { v ->
            val sp = if (v == 0) 0f else (workingSpec.baseWidthWorld * (v / 100f)).coerceAtLeast(0.4f)
            workingSpec = workingSpec.copy(spacingWorld = sp)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Streamline / Stabilization", "${(workingSpec.streamline * 100).toInt()}%", 0, 100, (workingSpec.streamline * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(streamline = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Scatter / Jitter", "${workingSpec.scatterWorld.toInt()} px", 0, 60, workingSpec.scatterWorld.toInt()) { v ->
            workingSpec = workingSpec.copy(scatterWorld = v.toFloat())
            applyLiveSpec()
            "$v px"
        })
        tabContentContainer.addView(sliderCard("Rotation Jitter", "${workingSpec.rotationJitterDeg.toInt()}°", 0, 360, workingSpec.rotationJitterDeg.toInt()) { v ->
            workingSpec = workingSpec.copy(rotationJitterDeg = v.toFloat())
            applyLiveSpec()
            "$v°"
        })
        tabContentContainer.addView(sliderCard("Start Taper", "${(workingSpec.taperStart * 200).toInt()}%", 0, 100, (workingSpec.taperStart * 200).toInt()) { v ->
            workingSpec = workingSpec.copy(taperStart = v / 200f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("End Taper", "${(workingSpec.taperEnd * 200).toInt()}%", 0, 100, (workingSpec.taperEnd * 200).toInt()) { v ->
            workingSpec = workingSpec.copy(taperEnd = v / 200f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Tip Sharpness", "${(workingSpec.tipSharpness * 100).toInt()}%", 0, 100, (workingSpec.tipSharpness * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(tipSharpness = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(switchCard("Follow Stroke Direction", workingSpec.followDirection) { c ->
            workingSpec = workingSpec.copy(followDirection = c)
            applyLiveSpec()
        })
        tabContentContainer.addView(switchCard("Glaze Accumulation (Copic Mode)", workingSpec.glazeMode) { c ->
            workingSpec = workingSpec.copy(glazeMode = c)
            applyLiveSpec()
        })
    }

    private fun buildTextureTab() {
        tabContentContainer.addView(sectionHeader("Shape Source"))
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

        tabContentContainer.addView(sliderCard("Hardness", "${(workingSpec.hardness * 100).toInt()}%", 0, 100, (workingSpec.hardness * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(hardness = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Roundness", "${(workingSpec.roundness * 100).toInt()}%", 10, 100, (workingSpec.roundness * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(roundness = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Nib Angle", "${workingSpec.angleDeg.toInt()}°", 0, 180, workingSpec.angleDeg.toInt().coerceIn(0, 180)) { v ->
            workingSpec = workingSpec.copy(angleDeg = v.toFloat())
            applyLiveSpec()
            "$v°"
        })

        tabContentContainer.addView(sectionHeader("Grain / Paper Texture"))
        val grainGrid1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val grainGrid2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        GrainTexture.entries.forEachIndexed { idx, grain ->
            val active = workingSpec.grainTexture == grain
            val label = when (grain) {
                GrainTexture.COLD_PRESS_WATERCOLOR -> "Watercolor"
                GrainTexture.ROUGH_TOOTH -> "Rough Tooth"
                GrainTexture.MARKER_BLEED -> "Marker"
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

        tabContentContainer.addView(sliderCard("Grain Depth", "${(workingSpec.grainDepth * 100).toInt()}%", 0, 100, (workingSpec.grainDepth * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(grainDepth = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Grain Scale", "${(workingSpec.grainScale * 100).toInt()}%", 25, 400, (workingSpec.grainScale * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(grainScale = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Grain Contrast", "${(workingSpec.grainContrast * 100).toInt()}%", 20, 250, (workingSpec.grainContrast * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(grainContrast = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(switchCard("World-Space Grain (scales with infinite zoom)", workingSpec.grainWorldSpace) { c ->
            workingSpec = workingSpec.copy(grainWorldSpace = c)
            applyLiveSpec()
        })
    }

    private fun buildDynamicsTab() {
        tabContentContainer.addView(sectionHeader("Pressure → Size Response Curve"))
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

        tabContentContainer.addView(sectionHeader("Pressure → Opacity Response Curve"))
        tabContentContainer.addView(switchCard("Pressure Controls Opacity", workingSpec.pressureOpacity) { c ->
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

        tabContentContainer.addView(sliderCard("Min Width Ratio", "${(workingSpec.minWidthRatio * 100).toInt()}%", 0, 100, (workingSpec.minWidthRatio * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(minWidthRatio = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Tilt → Size", "${(workingSpec.tiltToSize * 100).toInt()}%", 0, 100, (workingSpec.tiltToSize * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(tiltToSize = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Tilt → Opacity", "${(workingSpec.tiltToOpacity * 100).toInt()}%", 0, 100, (workingSpec.tiltToOpacity * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(tiltToOpacity = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Velocity → Size", "${(workingSpec.velocityToSize * 100).toInt()}%", -100, 100, (workingSpec.velocityToSize * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(velocityToSize = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Velocity → Scatter", "${(workingSpec.velocityToScatter * 100).toInt()}%", 0, 100, (workingSpec.velocityToScatter * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(velocityToScatter = v / 100f)
            applyLiveSpec()
            "$v%"
        })
    }

    private fun buildWetMixTab() {
        tabContentContainer.addView(sliderCard("Wet Mix / Pull", "${(workingSpec.wetMix * 100).toInt()}%", 0, 100, (workingSpec.wetMix * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(wetMix = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Paint Load", "${(workingSpec.paintLoad * 100).toInt()}%", 0, 100, (workingSpec.paintLoad * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(paintLoad = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Dilution", "${(workingSpec.dilution * 100).toInt()}%", 0, 100, (workingSpec.dilution * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(dilution = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sectionHeader("Per-Dab Color Dynamics"))
        tabContentContainer.addView(sliderCard("Hue Jitter", "${(workingSpec.hueJitter * 100).toInt()}%", 0, 100, (workingSpec.hueJitter * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(hueJitter = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Saturation Jitter", "${(workingSpec.saturationJitter * 100).toInt()}%", 0, 100, (workingSpec.saturationJitter * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(saturationJitter = v / 100f)
            applyLiveSpec()
            "$v%"
        })
        tabContentContainer.addView(sliderCard("Brightness Jitter", "${(workingSpec.brightnessJitter * 100).toInt()}%", 0, 100, (workingSpec.brightnessJitter * 100).toInt()) { v ->
            workingSpec = workingSpec.copy(brightnessJitter = v / 100f)
            applyLiveSpec()
            "$v%"
        })
    }

    private fun curvePresetRow(onPick: (DynamicsCurve) -> Unit): LinearLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            "Linear" to DynamicsCurve.LINEAR,
            "Soft" to DynamicsCurve.SOFT_TOUCH,
            "Firm" to DynamicsCurve.FIRM_PRESS,
            "S-Curve" to DynamicsCurve.S_CURVE,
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
        val input = EditText(context).apply {
            setText((editingPreset?.name ?: "Custom Brush") + " Custom")
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(context)
            .setTitle("Save Custom Brush Preset")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "Custom Brush" }
                val newPreset = BrushPreset(
                    id = "custom_${System.currentTimeMillis()}",
                    name = name,
                    category = BrushCategory.CUSTOM,
                    toolMode = editingPreset?.toolMode ?: PresetToolMode.DRAW,
                    spec = workingSpec,
                    description = "Saved from Custom Brush Studio",
                    builtIn = false,
                )
                editingPreset = newPreset
                titleLabel.text = "Brush Studio — $name"
                onSaveCustomPreset(newPreset)
                Toast.makeText(context, "Saved \"$name\"", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showJsonDialog() {
        val currentPreset = BrushPreset(
            id = editingPreset?.id ?: "custom_export",
            name = editingPreset?.name ?: "Custom Brush",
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
            .setTitle("Brush Preset JSON (Export / Import)")
            .setView(input)
            .setPositiveButton("Import JSON") { _, _ ->
                val parsed = BrushPreset.fromJson(input.text.toString())
                if (parsed != null) {
                    editingPreset = parsed.copy(builtIn = false)
                    workingSpec = parsed.spec
                    titleLabel.text = "Brush Studio — ${parsed.name}"
                    applyLiveSpec()
                    rebuildTabContent()
                    onImportPreset(parsed.copy(builtIn = false))
                    Toast.makeText(context, "Imported \"${parsed.name}\"", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Invalid BrushPreset JSON", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Close", null)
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
        card.addView(seek)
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
            setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        }
        row.addView(tv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(sw)
        row.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        }
        return row
    }

    private fun compactActionButton(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 12.5f
        gravity = Gravity.CENTER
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
        minHeight = (38 * d).toInt()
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
                        val rgb = dabColor and 0x00FFFFFF
                        val solid = (alphaInt shl 24) or rgb
                        paint.shader = RadialGradient(
                            0f, 0f, radius,
                            intArrayOf(solid, solid, rgb),
                            floatArrayOf(0f, b.hardness.coerceIn(0.02f, 0.98f), 1f),
                            Shader.TileMode.CLAMP,
                        )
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
