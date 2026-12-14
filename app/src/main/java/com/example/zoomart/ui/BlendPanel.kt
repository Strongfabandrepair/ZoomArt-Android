package com.example.zoomart.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.example.zoomart.R
import com.example.zoomart.model.DrawingViewModel
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens

/**
 * P3.3 Blend/smudge panel: the Strength / Size / Softness sliders that
 * drive the smudge gesture (strength also scales with pen pressure at
 * deposit time; size is SCREEN-relative and converts to level-local units
 * per commit; softness shapes the stamp's radial alpha falloff at render).
 * Opening the panel arms the SMUDGE tool (see MainActivity), while Cancel
 * or header X reverts uncommitted edits and restores the previous tool.
 *
 * U-overhaul: dark-glass restyle — transparent body (the FloatingPanel
 * shell supplies the scrim), light text.
 */
class BlendPanel(
    context: Context,
    private val vm: DrawingViewModel,
    private val onChanged: () -> Unit = {},
    private val onDone: () -> Unit = {},
    private val onCancel: () -> Unit = {},
) : LinearLayout(context) {

    data class BlendSnapshot(
        val previousTool: ZoomableCanvasView.Tool,
        val smudgeStrength: Float,
        val smudgeSizeScreen: Float,
        val smudgeSoftness: Float,
    )

    private lateinit var strengthBar: SeekBar
    private lateinit var sizeBar: SeekBar
    private lateinit var softnessBar: SeekBar
    private lateinit var cancelButton: Button
    private lateinit var doneButton: Button
    private var snapshot: BlendSnapshot? = null

    init {
        orientation = VERTICAL
        // U-overhaul: transparent glass body — the shell provides the scrim
        setBackgroundColor(0x00000000)
        val d = resources.displayMetrics.density
        val pad = (d * 8).toInt()
        val minTap = (d * 48).toInt()
        setPadding(pad, pad, pad, pad)

        addView(TextView(context).apply {
            text = context.getString(R.string.blend_panel_title)
            setTextColor(GlassStyle.TEXT_PRIMARY)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // strength 0..100 -> 0..1
        strengthBar = slider(context.getString(R.string.blend_strength)) { vm.smudgeStrength = it / 100f }
        // size 5..150 screen px
        sizeBar = slider(context.getString(R.string.blend_size)) { vm.smudgeSizeScreen = 5f + it * 1.45f }
        // softness 0..100 -> 0..1
        softnessBar = slider(context.getString(R.string.blend_softness)) { vm.smudgeSoftness = it / 100f }

        // ---- explicit modal actions: Cancel / Done ----
        val actionsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * d).toInt(), 0, 0)
        }
        cancelButton = Button(context).apply {
            text = context.getString(R.string.cancel_action)
            textSize = 12f
            isAllCaps = false
            minimumHeight = minTap
            contentDescription = context.getString(R.string.cancel_action)
            background = StudioOverlayTokens.chipBackground(d, active = false, cornerDp = 10f)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
            setOnClickListener {
                Springs.pulse(this)
                onCancel()
            }
        }
        Springs.attachPressFeedback(cancelButton)
        doneButton = Button(context).apply {
            text = context.getString(R.string.done_action)
            textSize = 12f
            isAllCaps = false
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            minimumHeight = minTap
            contentDescription = context.getString(R.string.done_action)
            background = StudioOverlayTokens.primaryActionBackground(d)
            setTextColor(GlassStyle.LIGHT_INK)
            setOnClickListener {
                Springs.pulse(this)
                clearSnapshot()
                onDone()
            }
        }
        Springs.attachPressFeedback(doneButton)
        actionsRow.addView(cancelButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = (6 * d).toInt()
        })
        actionsRow.addView(doneButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(actionsRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        syncFromVm()
    }

    internal fun captureSnapshot(previousTool: ZoomableCanvasView.Tool) {
        snapshot = BlendSnapshot(
            previousTool = previousTool,
            smudgeStrength = vm.smudgeStrength,
            smudgeSizeScreen = vm.smudgeSizeScreen,
            smudgeSoftness = vm.smudgeSoftness,
        )
    }

    internal fun clearSnapshot() {
        snapshot = null
    }

    internal fun revertSnapshot(): ZoomableCanvasView.Tool? {
        val snap = snapshot ?: return null
        snapshot = null
        vm.smudgeStrength = snap.smudgeStrength
        vm.smudgeSizeScreen = snap.smudgeSizeScreen
        vm.smudgeSoftness = snap.smudgeSoftness
        syncFromVm()
        onChanged()
        return snap.previousTool
    }

    internal fun cancelButtonForTest(): Button = cancelButton
    internal fun doneButtonForTest(): Button = doneButton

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
                        onChanged()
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

    fun syncFromVm() {
        strengthBar.progress = (vm.smudgeStrength * 100f).toInt().coerceIn(0, 100)
        sizeBar.progress = ((vm.smudgeSizeScreen - 5f) / 1.45f).toInt().coerceIn(0, 100)
        softnessBar.progress = (vm.smudgeSoftness * 100f).toInt().coerceIn(0, 100)
    }
}
