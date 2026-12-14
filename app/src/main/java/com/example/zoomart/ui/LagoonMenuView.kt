package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.example.zoomart.R
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.StudioOverlayTokens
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

    var visibleWedges: List<Wedge> = Wedge.entries.toList()
        set(value) {
            val sanitized = value.distinct().ifEmpty { listOf(Wedge.UI_TOGGLE) }
            if (field != sanitized) {
                field = sanitized
                activeWedge = null
                accessHelper.invalidateRoot()
                invalidate()
            }
        }

    var mirrored: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                accessHelper.invalidateRoot()
                invalidate()
            }
        }

    var uiHiddenState: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                accessHelper.invalidateRoot()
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
    private val trimRect = RectF()
    private val trimBitmap: android.graphics.Bitmap? by lazy {
        runCatching {
            android.graphics.BitmapFactory.decodeResource(resources, R.drawable.hud_lagoon_astrolabe_trim)
                ?.takeIf { it.width > 16 && it.height > 16 }
        }.getOrNull()
    }
    private val trimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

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

    private val accessHelper = LagoonExploreHelper()

    internal fun accessibilityHelperForTest(): ExploreByTouchHelper = accessHelper

    init {
        isFocusable = true
        contentDescription = context.getString(R.string.lagoon_menu_a11y)
        ViewCompat.setAccessibilityDelegate(this, accessHelper)
    }

    private fun wedgeLabel(wedge: Wedge): String = context.getString(
        when (wedge) {
            Wedge.FILE_CANVAS -> R.string.lagoon_file
            Wedge.EDIT_TRANSFORM -> R.string.lagoon_edit
            Wedge.BRUSH_COLOR -> R.string.lagoon_brush
            Wedge.TOOLS_GUIDES -> R.string.lagoon_guides
            Wedge.VIEW_NAV -> R.string.lagoon_view
            Wedge.UI_TOGGLE -> R.string.lagoon_ui
        }
    )

    private fun wedgeFlickHint(wedge: Wedge): String = context.getString(
        when (wedge) {
            Wedge.FILE_CANVAS -> R.string.lagoon_hint_save_export
            Wedge.EDIT_TRANSFORM -> R.string.lagoon_hint_undo
            Wedge.BRUSH_COLOR -> R.string.lagoon_hint_studio
            Wedge.TOOLS_GUIDES -> R.string.lagoon_hint_symmetry
            Wedge.VIEW_NAV -> R.string.lagoon_hint_reset_zoom
            Wedge.UI_TOGGLE -> R.string.lagoon_hint_toggle_ui
        }
    )

    fun isPointOnHud(x: Float, y: Float): Boolean {
        if (visibility != VISIBLE) return false
        val ox = originX()
        val oy = originY()
        val dx = x - ox
        val dy = oy - y
        val r = hypot(dx, dy)
        val horiz = if (mirrored) -dx else dx
        return r <= outerRadiusPx + 6f * d && horiz >= -4f * d && dy >= -4f * d
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (visibility == VISIBLE && isPointOnHud(event.x, event.y)) return true
        return false
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (accessHelper.dispatchHoverEvent(event)) return true
        return super.dispatchHoverEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (accessHelper.dispatchKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        accessHelper.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(viewSizePx, viewSizePx)
    }

    private fun originX(): Float = if (mirrored) width.toFloat() else 0f
    private fun originY(): Float = height.toFloat()

    /** Maps a local touch point (x, y) to one of the active wedges, or null if outside the quarter-circle. */
    fun wedgeForPoint(x: Float, y: Float, allowOutsideRadius: Boolean = false): Wedge? {
        val wedges = visibleWedges
        if (wedges.isEmpty()) return null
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
        val wedgeSweep = 90f / wedges.size
        val idx = ((90f - angleDeg) / wedgeSweep).toInt().coerceIn(0, wedges.lastIndex)
        return wedges[idx]
    }

    override fun onDraw(canvas: Canvas) {
        val ox = originX()
        val oy = originY()
        outerArcRect.set(ox - outerRadiusPx, oy - outerRadiusPx, ox + outerRadiusPx, oy + outerRadiusPx)
        innerArcRect.set(ox - innerRadiusPx, oy - innerRadiusPx, ox + innerRadiusPx, oy + innerRadiusPx)

        val wedges = visibleWedges
        val baseStart = if (mirrored) 180f else 270f
        val wedgeSweep = 90f / wedges.size.coerceAtLeast(1)

        // Draw each visible wedge
        wedges.forEachIndexed { idx, wedge ->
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
            canvas.drawText(wedgeLabel(wedge), tx, ty + 3f * d, labelPaint)
        }

        // Outer brass astrolabe trim (bitmap or clean vector fallback)
        val trim = trimBitmap
        if (trim != null) {
            canvas.save()
            if (mirrored) {
                canvas.scale(-1f, 1f, width * 0.5f, 0f)
            }
            val span = outerRadiusPx / 0.85f
            trimRect.set(0f, oy - span, span, oy)
            canvas.drawBitmap(trim, null, trimRect, trimPaint)
            canvas.restore()
        } else {
            canvas.drawArc(outerArcRect, if (mirrored) 180f else 270f, 90f, false, strokePaint)
        }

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
            uiHiddenState -> context.getString(R.string.lagoon_show)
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
                    pivotX = ox
                    pivotY = oy
                    com.example.zoomart.ui.glass.Springs.springScale(this, 0.97f, stiffness = 620f, damping = 0.78f)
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
                com.example.zoomart.ui.glass.Springs.springScale(this, 1f, stiffness = 500f, damping = 0.68f)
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
                com.example.zoomart.ui.glass.Springs.springScale(this, 1f, stiffness = 500f, damping = 0.68f)
                invalidate()
                return true
            }
        }
        return false
    }

    private inner class LagoonExploreHelper : ExploreByTouchHelper(this@LagoonMenuView) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            val ox = originX()
            val oy = originY()
            val r = hypot(x - ox, oy - y)
            if (r > outerRadiusPx + 6f * d) return HOST_ID
            val wedge = if (r < innerRadiusPx) Wedge.UI_TOGGLE else wedgeForPoint(x, y)
            return wedge?.ordinal ?: HOST_ID
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            for (wedge in visibleWedges) {
                virtualViewIds.add(wedge.ordinal)
            }
            if (Wedge.UI_TOGGLE !in visibleWedges) {
                virtualViewIds.add(Wedge.UI_TOGGLE.ordinal)
            }
        }

        override fun onPopulateNodeForVirtualView(
            virtualViewId: Int,
            node: AccessibilityNodeInfoCompat,
        ) {
            val wedge = Wedge.entries.getOrNull(virtualViewId) ?: return
            val wedges = visibleWedges
            val visualIdx = wedges.indexOf(wedge)
            if (visualIdx < 0 && wedge != Wedge.UI_TOGGLE) return

            node.contentDescription = context.getString(
                R.string.lagoon_wedge_a11y,
                wedgeLabel(wedge),
                wedgeFlickHint(wedge),
            )
            node.className = "android.widget.Button"
            node.isClickable = true
            node.isLongClickable = true
            node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK)
            node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK)

            val w = width.takeIf { it > 0 } ?: viewSizePx
            val h = height.takeIf { it > 0 } ?: viewSizePx
            val ox = if (mirrored) w.toFloat() else 0f
            val oy = h.toFloat()
            val cx: Int
            val cy: Int
            val half: Int
            if (visualIdx >= 0) {
                val wedgeSweep = 90f / wedges.size.coerceAtLeast(1)
                val startDeg = if (mirrored) 270f - (visualIdx + 1) * wedgeSweep else 270f + visualIdx * wedgeSweep
                val midRad = Math.toRadians((startDeg + wedgeSweep * 0.5f).toDouble())
                val midR = (innerRadiusPx + outerRadiusPx) * 0.58f
                cx = (ox + cos(midRad).toFloat() * midR).toInt()
                cy = (oy + sin(midRad).toFloat() * midR).toInt()
                half = (16 * d).toInt().coerceAtLeast(8)
            } else {
                // Separate center-hub path when UI_TOGGLE is configured as MODAL and omitted from outer wedges.
                val hubAngle = Math.toRadians(if (mirrored) 225.0 else 315.0)
                val hubR = innerRadiusPx * 0.52f
                cx = (ox + cos(hubAngle).toFloat() * hubR).toInt()
                cy = (oy + sin(hubAngle).toFloat() * hubR).toInt()
                half = (innerRadiusPx * 0.45f).toInt().coerceAtLeast(8)
            }
            val bounds = Rect(
                (cx - half).coerceIn(0, (w - 2).coerceAtLeast(0)),
                (cy - half).coerceIn(0, (h - 2).coerceAtLeast(0)),
                (cx + half).coerceIn(1, w.coerceAtLeast(2)),
                (cy + half).coerceIn(1, h.coerceAtLeast(2)),
            )
            if (bounds.right <= bounds.left) bounds.right = bounds.left + 2
            if (bounds.bottom <= bounds.top) bounds.bottom = bounds.top + 2
            node.setBoundsInParent(bounds)
        }

        override fun onPerformActionForVirtualView(
            virtualViewId: Int,
            action: Int,
            arguments: Bundle?,
        ): Boolean {
            val wedge = Wedge.entries.getOrNull(virtualViewId) ?: return false
            return when (action) {
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK.id -> {
                    GlassStyle.selectionTap(context)
                    onWedgeTap(wedge)
                    sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                    true
                }
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK.id -> {
                    GlassStyle.selectionTap(context)
                    onWedgeFlick(wedge)
                    sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)
                    true
                }
                else -> false
            }
        }
    }
}
