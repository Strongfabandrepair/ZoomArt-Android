package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.example.zoomart.R
import com.example.zoomart.model.DynamicsCurve
import com.example.zoomart.ui.glass.StudioOverlayTokens
import kotlin.math.hypot

/**
 * Interactive cubic Bezier response curve editor for stylus pressure/tilt/velocity
 * dynamics inside the Custom Brush Studio modal.
 */
class DynamicsCurveView(context: Context) : View(context) {

    var curve: DynamicsCurve = DynamicsCurve.LINEAR
        set(value) {
            field = value
            ViewCompat.setStateDescription(this, context.getString(R.string.dynamics_curve_state, value.toCompactString()))
            invalidate()
        }

    var onCurveChanged: ((DynamicsCurve) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val pad = 14f * density
    private val rect = RectF()
    private val curvePath = Path()
    private var activeHandle = 0 // 0 = none, 1 = (x1,y1), 2 = (x2,y2)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = StudioOverlayTokens.STUDIO_SCRATCHPAD_BG
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = StudioOverlayTokens.PANEL_BORDER
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x22FFFFFF
    }
    private val diagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x44C7A1FF
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }
    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f * density
        strokeCap = Paint.Cap.ROUND
        color = StudioOverlayTokens.ACCENT_AMBER
    }
    private val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = StudioOverlayTokens.ACCENT_TEAL
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = StudioOverlayTokens.ACCENT_TEAL
    }
    private val handleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0xFFFFFFFF.toInt()
    }

    init {
        isFocusable = true
        contentDescription = context.getString(R.string.dynamics_curve_a11y)
        ViewCompat.setStateDescription(this, context.getString(R.string.dynamics_curve_state, curve.toCompactString()))
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View,
                info: AccessibilityNodeInfoCompat,
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.contentDescription = host.context.getString(R.string.dynamics_curve_a11y)
                info.stateDescription = host.context.getString(R.string.dynamics_curve_state, curve.toCompactString())
                info.isClickable = true
                info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK)
            }

            override fun performAccessibilityAction(
                host: View,
                action: Int,
                args: Bundle?,
            ): Boolean {
                if (action == AccessibilityNodeInfoCompat.ACTION_CLICK) {
                    val presets = listOf(
                        DynamicsCurve.LINEAR,
                        DynamicsCurve.SOFT_TOUCH,
                        DynamicsCurve.FIRM_PRESS,
                        DynamicsCurve.S_CURVE,
                    )
                    val curIdx = presets.indexOfFirst { it == curve }
                    curve = presets[(curIdx + 1) % presets.size]
                    onCurveChanged?.invoke(curve)
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast((160 * density).toInt())
        val h = (116 * density).toInt()
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        rect.set(pad, pad, (width - pad).coerceAtLeast(pad + 10f), (height - pad).coerceAtLeast(pad + 10f))
        val corner = 10f * density
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), corner, corner, bgPaint)
        canvas.drawRoundRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, corner, corner, borderPaint)

        // 4x4 grid
        for (i in 1..3) {
            val f = i / 4f
            val gx = rect.left + rect.width() * f
            val gy = rect.top + rect.height() * f
            canvas.drawLine(gx, rect.top, gx, rect.bottom, gridPaint)
            canvas.drawLine(rect.left, gy, rect.right, gy, gridPaint)
        }
        // Linear diagonal
        canvas.drawLine(rect.left, rect.bottom, rect.right, rect.top, diagPaint)

        val p1x = toScreenX(curve.x1)
        val p1y = toScreenY(curve.y1)
        val p2x = toScreenX(curve.x2)
        val p2y = toScreenY(curve.y2)

        // Handle tangent arms
        canvas.drawLine(rect.left, rect.bottom, p1x, p1y, armPaint)
        canvas.drawLine(rect.right, rect.top, p2x, p2y, armPaint)

        // Sampled Bezier curve
        curvePath.reset()
        val steps = 36
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val y = curve.evaluate(t)
            val sx = toScreenX(t)
            val sy = toScreenY(y)
            if (i == 0) curvePath.moveTo(sx, sy) else curvePath.lineTo(sx, sy)
        }
        canvas.drawPath(curvePath, curvePaint)

        // Control handles
        val r = 6.5f * density
        canvas.drawCircle(p1x, p1y, r, handleFillPaint)
        canvas.drawCircle(p1x, p1y, r, handleRingPaint)
        canvas.drawCircle(p2x, p2y, r, handleFillPaint)
        canvas.drawCircle(p2x, p2y, r, handleRingPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (rect.width() <= 1f || rect.height() <= 1f) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val d1 = hypot(event.x - toScreenX(curve.x1), event.y - toScreenY(curve.y1))
                val d2 = hypot(event.x - toScreenX(curve.x2), event.y - toScreenY(curve.y2))
                activeHandle = if (d1 <= d2) 1 else 2
                updateHandle(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeHandle != 0) updateHandle(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeHandle = 0
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateHandle(sx: Float, sy: Float) {
        val nx = ((sx - rect.left) / rect.width()).coerceIn(0.02f, 0.98f)
        val ny = (1f - (sy - rect.top) / rect.height()).coerceIn(0f, 1f)
        curve = if (activeHandle == 1) {
            curve.copy(x1 = nx, y1 = ny)
        } else {
            curve.copy(x2 = nx, y2 = ny)
        }
        onCurveChanged?.invoke(curve)
    }

    private fun toScreenX(nx: Float): Float = rect.left + nx.coerceIn(0f, 1f) * rect.width()
    private fun toScreenY(ny: Float): Float = rect.bottom - ny.coerceIn(0f, 1f) * rect.height()
}
