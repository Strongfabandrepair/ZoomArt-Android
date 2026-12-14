package com.example.zoomart.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.example.zoomart.R
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens

/**
 * HSV color picker: hue SeekBar + saturation/value pad + live preview.
 * Fully programmatic (no XML resources), matching the rest of the scaffold.
 */
class ColorPickerDialog(
    context: Context,
    initialColor: Int,
    private val onPicked: (Int) -> Unit,
) : Dialog(context) {

    private val hsv = FloatArray(3).also { Color.colorToHSV(initialColor, it) }

    private class SVPadView(context: Context) : View(context) {
        var hue: Float = 0f
            set(value) { field = value; rebuild() }
        var sat: Float = 1f
        var value: Float = 1f
        var onSV: (Float, Float) -> Unit = { _, _ -> }

        private val basePaint = Paint()
        private val overlayPaint = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        }
        private val markerPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.WHITE
        }

        init {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null) // xfermode correctness
        }

        private fun rebuild() {
            if (width <= 0 || height <= 0) return
            val full = Color.HSVToColor(floatArrayOf(hue, 1f, 1f))
            basePaint.shader = LinearGradient(
                0f, 0f, width.toFloat(), 0f,
                Color.WHITE, full, Shader.TileMode.CLAMP,
            )
            overlayPaint.shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP,
            )
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = rebuild()

        override fun onDraw(canvas: android.graphics.Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h, basePaint)
            canvas.drawRect(0f, 0f, w, h, overlayPaint)
            canvas.drawCircle(sat * w, (1f - value) * h, 9f, markerPaint)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    sat = (e.x / width).coerceIn(0f, 1f)
                    value = 1f - (e.y / height).coerceIn(0f, 1f)
                    onSV(sat, value)
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(e)
        }
    }

    private lateinit var pad: SVPadView
    private lateinit var preview: View
    private lateinit var closeBtn: TextView
    private lateinit var cancelBtn: Button
    private lateinit var okBtn: Button

    init {
        setContentView(buildView(context))
        setTitle(R.string.color_title)
    }

    internal fun closeButtonForTest(): TextView = closeBtn
    internal fun cancelButtonForTest(): Button = cancelBtn
    internal fun okButtonForTest(): Button = okBtn

    private fun buildView(ctx: Context): View {
        val density = ctx.resources.displayMetrics.density
        val minTap = (density * 48).toInt()

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (density * 8).toInt())
        }
        val titleTv = TextView(ctx).apply {
            text = ctx.getString(R.string.color_title)
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setTextColor(GlassStyle.TEXT_PRIMARY)
        }
        closeBtn = TextView(ctx).apply {
            text = "✕"
            textSize = 15f
            gravity = Gravity.CENTER
            minWidth = minTap
            minimumWidth = minTap
            minHeight = minTap
            minimumHeight = minTap
            contentDescription = ctx.getString(R.string.close_color_picker_a11y)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
            background = StudioOverlayTokens.chipBackground(density, active = false, cornerDp = 8f)
            Springs.attachPressFeedback(this)
            setOnClickListener {
                GlassStyle.selectionTap(ctx)
                cancel()
            }
        }
        header.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(closeBtn, LinearLayout.LayoutParams(minTap, minTap))

        pad = SVPadView(ctx).apply {
            hue = hsv[0]
            sat = hsv[1]
            value = hsv[2]
            onSV = { s, v ->
                hsv[1] = s
                hsv[2] = v
                updatePreview()
            }
        }

        val hueBar = SeekBar(ctx).apply {
            max = 359
            minimumHeight = minTap
            progress = hsv[0].toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        hsv[0] = p.toFloat()
                        pad.hue = p.toFloat()
                        updatePreview()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { }
                override fun onStopTrackingTouch(sb: SeekBar?) { }
            })
        }

        preview = View(ctx).apply { setBackgroundColor(currentColor()) }

        cancelBtn = Button(ctx).apply {
            text = ctx.getString(R.string.cancel_action)
            minimumHeight = minTap
            minWidth = minTap
            GlassStyle.button(this)
            Springs.attachPressFeedback(this)
            setOnClickListener { cancel() }
        }
        okBtn = Button(ctx).apply {
            text = ctx.getString(R.string.ok_action)
            minimumHeight = minTap
            minWidth = minTap
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            background = StudioOverlayTokens.primaryActionBackground(density)
            setTextColor(GlassStyle.LIGHT_INK)
            isAllCaps = false
            Springs.attachPressFeedback(this)
            setOnClickListener {
                onPicked(currentColor())
                dismiss()
            }
        }
        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, (density * 8).toInt(), 0, 0)
            addView(cancelBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (density * 8).toInt() })
            addView(okBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        return object : LinearLayout(ctx) {
            override fun onHoverEvent(event: MotionEvent): Boolean = true
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = StudioOverlayTokens.studioModalBackground(density)
            val pad16 = (density * 16).toInt()
            setPadding(pad16, pad16, pad16, pad16)
            addView(header, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(pad, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (density * 200).toInt()))
            addView(hueBar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(preview, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (density * 40).toInt()))
            addView(buttons, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun currentColor(): Int = Color.HSVToColor(hsv) or 0xFF000000.toInt()

    private fun updatePreview() {
        preview.setBackgroundColor(currentColor())
    }
}
