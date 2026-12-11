package com.example.zoomart.ui

import android.content.Context
import android.view.Gravity
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.example.zoomart.R
import com.example.zoomart.model.ShapeType
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs

/**
 * P3.1 Shapes panel: shape-type row (8 parametric types) + Fill toggle +
 * fill/outline color wells (reusing the HSV [ColorPickerDialog]) + width /
 * roundness / points sliders + the Constrain / From-Center toggles.
 *
 * Every control writes straight into the DrawingViewModel's shape state;
 * arming a type also switches the canvas to the SHAPE tool, so the next
 * stylus drag draws that shape (fingers keep panning per CORE#1).
 * All buttons carry contentDescriptions for uiautomator.
 */
class ShapesPanel(
    context: Context,
    private val vm: com.example.zoomart.model.DrawingViewModel,
    private val onArmed: () -> Unit,
) : LinearLayout(context) {

    private val typeButtons = LinkedHashMap<ShapeType, Button>()
    private lateinit var fillToggle: Button
    private lateinit var constrainToggle: Button
    private lateinit var centerToggle: Button
    private lateinit var widthBar: SeekBar
    private lateinit var roundBar: SeekBar
    private lateinit var pointsBar: SeekBar

    init {
        orientation = VERTICAL
        // U-overhaul: transparent glass body — the shell provides the scrim
        setBackgroundColor(0x00000000)
        val d = resources.displayMetrics.density
        val pad = (d * 8).toInt()
        val minTap = (d * 48).toInt()
        setPadding(pad, pad, pad, pad)

        // ---- shape type row (arms the SHAPE tool) ----
        val row1 = LinearLayout(context).apply { orientation = HORIZONTAL }
        for (type in ShapeType.entries) {
            val b = Button(context).apply {
                text = labelOf(type)
                textSize = 10f
                minimumWidth = minTap
                minimumHeight = minTap
                contentDescription = context.getString(R.string.shape_a11y_fmt, type.name.lowercase())
                GlassStyle.button(this)
                setOnClickListener {
                    vm.armedShapeType = type
                    syncToggles()
                    onArmed()
                    Springs.pulse(this)
                }
            }
            Springs.attachPressFeedback(b)
            typeButtons[type] = b
            val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 0, pad / 2, 0)
            row1.addView(b, lp)
        }
        val row1Scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row1)
        }
        addView(row1Scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- fill toggle + color wells ----
        val row2 = LinearLayout(context).apply { orientation = HORIZONTAL }
        fillToggle = Button(context).apply {
            textSize = 11f
            minimumHeight = minTap
            contentDescription = context.getString(R.string.shape_fill_a11y)
            GlassStyle.button(this)
            setOnClickListener {
                vm.shapeFillOn = !vm.shapeFillOn
                syncToggles()
                onArmed()
                Springs.pulse(this)
            }
        }
        Springs.attachPressFeedback(fillToggle)
        row2.addView(fillToggle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.8f))
        val fillWell = Button(context).apply {
            textSize = 10f
            minimumHeight = minTap
            contentDescription = context.getString(R.string.shape_fill_color_a11y)
            GlassStyle.button(this)
            setOnClickListener {
                ColorPickerDialog(context, vm.shapeFillColor) { c ->
                    vm.shapeFillColor = c
                    setBackgroundColor(c)
                    onArmed()
                }.show()
            }
        }
        Springs.attachPressFeedback(fillWell)
        val outlineWell = Button(context).apply {
            textSize = 10f
            minimumHeight = minTap
            contentDescription = context.getString(R.string.shape_outline_color_a11y)
            GlassStyle.button(this)
            setOnClickListener {
                ColorPickerDialog(context, vm.shapeOutlineColor) { c ->
                    vm.shapeOutlineColor = c
                    setBackgroundColor(c)
                    onArmed()
                }.show()
            }
        }
        Springs.attachPressFeedback(outlineWell)
        row2.addView(fillWell, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.6f))
        row2.addView(outlineWell, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.6f))
        addView(row2, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- constrain / from-center toggles ----
        val row3 = LinearLayout(context).apply { orientation = HORIZONTAL }
        constrainToggle = Button(context).apply {
            textSize = 11f
            minimumHeight = minTap
            contentDescription = context.getString(R.string.shape_constrain_a11y)
            GlassStyle.button(this)
            setOnClickListener {
                vm.shapeConstrain = !vm.shapeConstrain
                syncToggles()
                onArmed()
                Springs.pulse(this)
            }
        }
        Springs.attachPressFeedback(constrainToggle)
        centerToggle = Button(context).apply {
            textSize = 11f
            minimumHeight = minTap
            contentDescription = context.getString(R.string.shape_from_center_a11y)
            GlassStyle.button(this)
            setOnClickListener {
                vm.shapeFromCenter = !vm.shapeFromCenter
                syncToggles()
                onArmed()
                Springs.pulse(this)
            }
        }
        Springs.attachPressFeedback(centerToggle)
        row3.addView(constrainToggle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row3.addView(centerToggle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(row3, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- width / roundness / points sliders ----
        widthBar = slider(context.getString(R.string.shapes_width)) { vm.shapeOutlineWidthScreen = 1f + it * 0.59f } // 1..60 px
        roundBar = slider(context.getString(R.string.shapes_round)) { vm.shapeRoundness = it / 100f }
        pointsBar = slider(context.getString(R.string.shapes_points)) { vm.shapePointCount = 3 + it * 9 / 100 } // 3..12

        syncToggles()
    }

    private fun labelOf(type: ShapeType): String = context.getString(
        when (type) {
            ShapeType.LINE -> R.string.shape_line
            ShapeType.RECTANGLE -> R.string.shape_rect
            ShapeType.ROUNDED_RECT -> R.string.shape_rrect
            ShapeType.ELLIPSE -> R.string.shape_oval
            ShapeType.TRIANGLE -> R.string.shape_tri
            ShapeType.POLYGON -> R.string.shape_poly
            ShapeType.STAR -> R.string.shape_star
            ShapeType.ARROW -> R.string.shape_arrow
        }
    )

    private fun slider(label: String, onChange: (Int) -> Unit): SeekBar {
        val d = resources.displayMetrics.density
        val minTap = (d * 48).toInt()
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(context).apply {
            text = label
            setTextColor(GlassStyle.TEXT_PRIMARY)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.3f))
        val bar = SeekBar(context).apply {
            max = 100
            minimumHeight = minTap
            contentDescription = context.getString(R.string.slider_a11y_fmt, label.lowercase())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        onChange(progress)
                        onArmed()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { }
                override fun onStopTrackingTouch(sb: SeekBar?) { }
            })
        }
        row.addView(bar, LayoutParams(0, minTap, 0.7f))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return bar
    }

    /** Highlights the armed type; refreshes toggle labels/color wells. */
    fun syncToggles() {
        for ((type, b) in typeButtons) {
            b.alpha = if (type == vm.armedShapeType) 1f else 0.45f
        }
        fillToggle.text = context.getString(if (vm.shapeFillOn) R.string.shape_fill_on else R.string.shape_fill_off)
        constrainToggle.text = context.getString(if (vm.shapeConstrain) R.string.shape_constrain_on else R.string.shape_constrain_off)
        centerToggle.text = context.getString(if (vm.shapeFromCenter) R.string.shape_center_on else R.string.shape_center_off)
        for ((type, b) in typeButtons) {
            b.setBackgroundColor(if (type == vm.armedShapeType) 0x1A2E66F6 else 0x00000000)
        }
        widthBar.progress = ((vm.shapeOutlineWidthScreen - 1f) * 100f / 59f).toInt().coerceIn(0, 100)
        roundBar.progress = (vm.shapeRoundness * 100f).toInt().coerceIn(0, 100)
        pointsBar.progress = ((vm.shapePointCount - 3) * 100f / 9f).toInt().coerceIn(0, 100)
    }
}
