package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.StudioOverlayTokens
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Sketchbook Pro Corner Lagoon Marking Menu.
 *
 * Anchored to bottom-left (or bottom-right when [mirrored] is true for
 * left-handed artists). Divided into 6 interactive radial wedges supporting:
 *  - Tap-to-open submenu
 *  - Press-drag-release flick gestures (drag past outer ring to quick-fire)
 *
 * Touches outside the quarter-circle arc return false so canvas drawing and
 * pinch-zoom gestures pass through with zero conflict.
 */
class LagoonMenuView(
    context: Context,
    private val onWedgeTap: (Wedge) -> Unit,
    private val onWedgeFlick: (Wedge) -> Unit,
) : View(context) {

    enum class Wedge(val label: String, val glyph: String, val flickHint: String) {
        FILE_CANVAS("File", "▤", "Save / Export"),
        EDIT_TRANSFORM("Edit", "↶", "Undo"),
        BRUSH_COLOR("Brush", "✎", "Brush Studio"),
        TOOLS_GUIDES("Guides", "⌖", "Symmetry"),
        VIEW_NAV("View", "◎", "Reset Zoom"),
        UI_TOGGLE("UI", "◉", "Toggle UI");
    }

    var mirrored: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var uiHiddenState: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val d = resources.displayMetrics.density
    private val outerRadiusPx = 114f * d
    private val innerRadiusPx = 38f * d
    private val flickThresholdPx = 128f * d
    private val viewSizePx = (144f * d).toInt()

    private var activeWedge: Wedge? = null
    private var isFlicking: Boolean = false
    private var trackingTouch: Boolean = false

    private val outerArcRect = RectF()
    private val innerArcRect = RectF()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * d
        color = StudioOverlayTokens.LAGOON_BORDER
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
        color = StudioOverlayTokens.LAGOON_DIVIDER
    }
    private val accentArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * d
        strokeCap = Paint.Cap.ROUND
        color = StudioOverlayTokens.LAGOON_RING_ACCENT
    }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 14f * d
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        color = StudioOverlayTokens.TEXT_PRIMARY
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 8.5f * d
        color = StudioOverlayTokens.TEXT_SECONDARY
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11f * d
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        color = StudioOverlayTokens.ACCENT_AMBER
    }

    init {
        contentDescription = "Lagoon marking menu"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(viewSizePx, viewSizePx)
    }

    private fun originX(): Float = if (mirrored) width.toFloat() else 0f
    private fun originY(): Float = height.toFloat()

    /** Maps a local touch point (x, y) to one of the 6 wedges, or null if outside the quarter-circle. */
    fun wedgeForPoint(x: Float, y: Float, allowOutsideRadius: Boolean = false): Wedge? {
        val ox = originX()
        val oy = originY()
        val dx = x - ox
        val dy = oy - y // positive upward from bottom edge
        if (dy < 0f) return null
        val r = hypot(dx, dy)
        if (!allowOutsideRadius && r > outerRadiusPx + 6f * d) return null
        val horiz = if (mirrored) -dx else dx
        if (horiz < -4f * d) return null
        // Angle in [0..90] degrees where 0° = right/inward along bottom edge, 90° = straight up
        val angleDeg = Math.toDegrees(atan2(dy.toDouble(), horiz.coerceAtLeast(0f).toDouble())).toFloat()
            .coerceIn(0f, 89.99f)
        val idx = ((90f - angleDeg) / 15f).toInt().coerceIn(0, Wedge.entries.lastIndex)
        return Wedge.entries[idx]
    }

    override fun onDraw(canvas: Canvas) {
        val ox = originX()
        val oy = originY()
        outerArcRect.set(ox - outerRadiusPx, oy - outerRadiusPx, ox + outerRadiusPx, oy + outerRadiusPx)
        innerArcRect.set(ox - innerRadiusPx, oy - innerRadiusPx, ox + innerRadiusPx, oy + innerRadiusPx)

        val baseStart = if (mirrored) 180f else 270f
        val wedgeSweep = 90f / Wedge.entries.size

        // Draw each of the 6 wedges
        Wedge.entries.forEachIndexed { idx, wedge ->
            val startDeg = if (mirrored) {
                270f - (idx + 1) * wedgeSweep
            } else {
                baseStart + idx * wedgeSweep
            }
            val selected = wedge == activeWedge || (wedge == Wedge.UI_TOGGLE && uiHiddenState)
            fillPaint.color = when {
                wedge == activeWedge && isFlicking -> StudioOverlayTokens.ACCENT_AMBER_DEEP
                selected -> StudioOverlayTokens.LAGOON_WEDGE_HOVER
                else -> StudioOverlayTokens.LAGOON_WEDGE_IDLE
            }
            canvas.drawArc(outerArcRect, startDeg, wedgeSweep, true, fillPaint)
            canvas.drawArc(outerArcRect, startDeg, wedgeSweep, true, dividerPaint)

            if (selected) {
                canvas.drawArc(outerArcRect, startDeg + 1f, wedgeSweep - 2f, false, accentArcPaint)
            }

            // Icon glyph + micro label positioned at mid-radius of wedge
            val midDeg = startDeg + wedgeSweep * 0.5f
            val midRad = Math.toRadians(midDeg.toDouble())
            val iconR = (innerRadiusPx + outerRadiusPx) * 0.56f
            val lx = ox + cos(midRad).toFloat() * iconR
            val ly = oy + sin(midRad).toFloat() * iconR
            glyphPaint.color = if (selected) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_PRIMARY
            canvas.drawText(wedge.glyph, lx, ly + 2f * d, glyphPaint)
            val labelR = (innerRadiusPx + outerRadiusPx) * 0.78f
            val tx = ox + cos(midRad).toFloat() * labelR
            val ty = oy + sin(midRad).toFloat() * labelR
            labelPaint.color = if (selected) StudioOverlayTokens.TEXT_PRIMARY else StudioOverlayTokens.TEXT_SECONDARY
            canvas.drawText(wedge.label, tx, ty + 3f * d, labelPaint)
        }

        // Outer glass rim
        canvas.drawArc(outerArcRect, if (mirrored) 180f else 270f, 90f, false, strokePaint)

        // Inner anchor quarter-disc (UI quick-toggle / status indicator)
        fillPaint.color = StudioOverlayTokens.LAGOON_SURFACE
        canvas.drawArc(innerArcRect, if (mirrored) 180f else 270f, 90f, true, fillPaint)
        canvas.drawArc(innerArcRect, if (mirrored) 180f else 270f, 90f, false, accentArcPaint)

        val hubAngle = Math.toRadians(if (mirrored) 225.0 else 315.0)
        val hubR = innerRadiusPx * 0.52f
        val hx = ox + cos(hubAngle).toFloat() * hubR
        val hy = oy + sin(hubAngle).toFloat() * hubR
        val hubText = when {
            activeWedge != null && isFlicking -> "↗"
            uiHiddenState -> "SHOW"
            else -> "●"
        }
        canvas.drawText(hubText, hx, hy + 4f * d, centerPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val ox = originX()
        val oy = originY()
        val r = hypot(event.x - ox, oy - event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (r > outerRadiusPx + 4f * d) return false
                // Center hub tap directly triggers UI toggle
                activeWedge = if (r < innerRadiusPx) Wedge.UI_TOGGLE else wedgeForPoint(event.x, event.y)
                isFlicking = false
                trackingTouch = activeWedge != null
                if (trackingTouch) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    GlassStyle.pressTap(context)
                    invalidate()
                }
                return trackingTouch
            }
            MotionEvent.ACTION_MOVE -> {
                if (!trackingTouch) return false
                val w = wedgeForPoint(event.x, event.y, allowOutsideRadius = true)
                if (w != null && r > innerRadiusPx * 0.85f) {
                    activeWedge = w
                }
                isFlicking = r >= flickThresholdPx
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!trackingTouch) return false
                val chosen = activeWedge
                val flick = isFlicking
                activeWedge = null
                isFlicking = false
                trackingTouch = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                if (chosen != null) {
                    GlassStyle.selectionTap(context)
                    if (flick) onWedgeFlick(chosen) else onWedgeTap(chosen)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activeWedge = null
                isFlicking = false
                trackingTouch = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return false
    }
}
