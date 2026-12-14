package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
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
    private val innerRadiusPx = 34f * d
    private val outerRadiusPx = 92f * d
    private val trimSpanPx = outerRadiusPx / 0.647f
    private val bezelOuterRadiusPx = trimSpanPx * 0.960f
    private val flickThresholdPx = 128f * d
    private val viewSizePx = (180f * d).toInt()

    private var activeWedge: Wedge? = null
    private var isFlicking: Boolean = false
    private var trackingTouch: Boolean = false

    private val outerArcRect = RectF()
    private val innerArcRect = RectF()
    private val shadowArcRect = RectF()
    private val labelCapsuleRect = RectF()
    private val trimRect = RectF()
    private val trimBitmap: android.graphics.Bitmap? by lazy {
        runCatching {
            android.graphics.BitmapFactory.decodeResource(resources, R.drawable.hud_lagoon_astrolabe_trim)
                ?.takeIf { it.width > 16 && it.height > 16 }
        }.getOrNull()
    }
    private val trimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = android.graphics.Color.TRANSPARENT
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val activeWedgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val idleWedgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * d
        color = StudioOverlayTokens.LAGOON_BORDER
    }
    private val spokeHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * d
        color = 0x7CFCE4A6
    }
    private val spokeShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * d
        color = 0x995C3A16.toInt()
    }
    private val rivetGoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFCE4A6.toInt()
    }
    private val rivetShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF5C3A16.toInt()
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
    private val labelCapsuleBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xE2081B20.toInt()
    }
    private val labelCapsuleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * d
        color = 0x99D9A441.toInt()
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 9.2f * d
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        color = StudioOverlayTokens.TEXT_PRIMARY
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11f * d
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        color = StudioOverlayTokens.ACCENT_AMBER
    }
    private var shaderOriginX = -1f
    private var shaderOriginY = -1f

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
        return r <= bezelOuterRadiusPx + 6f * d && horiz >= -4f * d && dy >= -4f * d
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
        if (shaderOriginX != ox || shaderOriginY != oy) {
            shaderOriginX = ox
            shaderOriginY = oy
            shadowPaint.shader = RadialGradient(
                ox, oy, bezelOuterRadiusPx + 6f * d,
                intArrayOf(0x4C050D10, 0x36050D10, 0x00050D10),
                floatArrayOf(0f, (outerRadiusPx / (bezelOuterRadiusPx + 6f * d)).coerceIn(0.4f, 0.85f), 1f),
                Shader.TileMode.CLAMP,
            )
            idleWedgePaint.shader = RadialGradient(
                ox, oy, outerRadiusPx,
                intArrayOf(0xF0081B20.toInt(), 0xEE0E2F37.toInt(), 0xF2143E47.toInt()),
                floatArrayOf(0.25f, 0.72f, 1f),
                Shader.TileMode.CLAMP,
            )
            activeWedgePaint.shader = RadialGradient(
                ox, oy, outerRadiusPx,
                intArrayOf(0xF47D3010.toInt(), 0xF5C8652B.toInt(), 0xF6F29D46.toInt()),
                floatArrayOf(0.25f, 0.65f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        // Grounded directional shadow under quarter-circle astrolabe assembly
        val shadowR = bezelOuterRadiusPx + 4f * d
        shadowArcRect.set(ox - shadowR + (if (mirrored) -3f * d else 3f * d), oy - shadowR + 3f * d, ox + shadowR + (if (mirrored) -3f * d else 3f * d), oy + shadowR + 3f * d)
        canvas.drawArc(shadowArcRect, if (mirrored) 180f else 270f, 90f, true, shadowPaint)

        outerArcRect.set(ox - outerRadiusPx, oy - outerRadiusPx, ox + outerRadiusPx, oy + outerRadiusPx)
        innerArcRect.set(ox - innerRadiusPx, oy - innerRadiusPx, ox + innerRadiusPx, oy + innerRadiusPx)

        val wedges = visibleWedges
        val baseStart = if (mirrored) 180f else 270f
        val wedgeSweep = 90f / wedges.size.coerceAtLeast(1)

        // 1. Draw recessed 3D teal-enamel wedges + beveled spoke dividers + inner rivets + centered icons
        wedges.forEachIndexed { idx, wedge ->
            val startDeg = if (mirrored) {
                270f - (idx + 1) * wedgeSweep
            } else {
                baseStart + idx * wedgeSweep
            }
            val selected = wedge == activeWedge || (wedge == Wedge.UI_TOGGLE && uiHiddenState)
            val wPaint = when {
                wedge == activeWedge && isFlicking -> {
                    fillPaint.color = StudioOverlayTokens.ACCENT_AMBER_DEEP
                    fillPaint
                }
                selected -> activeWedgePaint
                else -> idleWedgePaint
            }
            canvas.drawArc(outerArcRect, startDeg, wedgeSweep, true, wPaint)

            // Beveled gold spoke divider along wedge boundary
            val startRad = Math.toRadians(startDeg.toDouble())
            val sx1 = ox + cos(startRad).toFloat() * innerRadiusPx
            val sy1 = oy + sin(startRad).toFloat() * innerRadiusPx
            val sx2 = ox + cos(startRad).toFloat() * outerRadiusPx
            val sy2 = oy + sin(startRad).toFloat() * outerRadiusPx
            canvas.drawLine(sx1 + 0.7f * d, sy1 + 0.7f * d, sx2 + 0.7f * d, sy2 + 0.7f * d, spokeShadowPaint)
            canvas.drawLine(sx1, sy1, sx2, sy2, spokeHighlightPaint)

            if (selected) {
                canvas.drawArc(outerArcRect, startDeg + 1f, wedgeSweep - 2f, false, accentArcPaint)
            }

            // Icon glyph centered inside each wedge + small collar rivet
            val midDeg = startDeg + wedgeSweep * 0.5f
            val midRad = Math.toRadians(midDeg.toDouble())
            val iconR = WheelGeometry.lagoonIconRadius(innerRadiusPx, outerRadiusPx)
            val lx = ox + cos(midRad).toFloat() * iconR
            val ly = oy + sin(midRad).toFloat() * iconR
            glyphPaint.color = StudioOverlayTokens.ICON_CYAN
            if (selected) {
                glyphPaint.setShadowLayer(2.8f * d, 0f, 1.0f * d, 0xE6050D10.toInt())
            } else {
                glyphPaint.clearShadowLayer()
            }
            canvas.drawText(wedge.glyph, lx, ly + 4.5f * d, glyphPaint)

            val rivetR = innerRadiusPx + 5.5f * d
            val rx = ox + cos(midRad).toFloat() * rivetR
            val ry = oy + sin(midRad).toFloat() * rivetR
            canvas.drawCircle(rx + 0.5f * d, ry + 0.5f * d, 1.8f * d, rivetShadowPaint)
            canvas.drawCircle(rx, ry, 1.5f * d, rivetGoldPaint)
        }

        // 2. Sculpted 3D brass astrolabe rim outside the wedges
        val trim = trimBitmap
        if (trim != null) {
            canvas.save()
            if (mirrored) {
                canvas.scale(-1f, 1f, width * 0.5f, 0f)
            }
            trimRect.set(0f, oy - trimSpanPx, trimSpanPx, oy)
            canvas.drawBitmap(trim, null, trimRect, trimPaint)
            canvas.restore()
        } else {
            canvas.drawArc(outerArcRect, if (mirrored) 180f else 270f, 90f, false, strokePaint)
        }

        // 3. Draw every full sector label cleanly OUTSIDE the brass rim on scrim halo capsules (zero collision!)
        val fm = labelPaint.fontMetrics
        val labelH = fm.descent - fm.ascent
        val labelHalfH = labelH * 0.5f
        val padH = 5.5f * d
        val padV = 2.5f * d
        val pillH = labelH + padV * 2f
        val labelR = WheelGeometry.lagoonLabelRadius(bezelOuterRadiusPx, labelHalfH + padV, 4.5f * d)
        val edgePad = 3f * d
        wedges.forEachIndexed { idx, wedge ->
            val startDeg = if (mirrored) {
                270f - (idx + 1) * wedgeSweep
            } else {
                baseStart + idx * wedgeSweep
            }
            val selected = wedge == activeWedge || (wedge == Wedge.UI_TOGGLE && uiHiddenState)
            val midDeg = startDeg + wedgeSweep * 0.5f
            val midRad = Math.toRadians(midDeg.toDouble())
            val text = wedgeLabel(wedge)
            val pillW = labelPaint.measureText(text) + padH * 2f
            val rawCx = ox + cos(midRad).toFloat() * labelR
            val rawCy = oy + sin(midRad).toFloat() * labelR
            val pillLeft = (rawCx - pillW * 0.5f).coerceIn(edgePad, (width - pillW - edgePad).coerceAtLeast(edgePad))
            val pillTop = (rawCy - pillH * 0.5f).coerceIn(edgePad, (height - pillH - edgePad).coerceAtLeast(edgePad))
            labelCapsuleRect.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
            canvas.drawRoundRect(labelCapsuleRect, pillH * 0.45f, pillH * 0.45f, labelCapsuleBgPaint)
            labelCapsuleBorderPaint.color = if (selected) 0xFFFCE4A6.toInt() else 0x88C9923B.toInt()
            canvas.drawRoundRect(labelCapsuleRect, pillH * 0.45f, pillH * 0.45f, labelCapsuleBorderPaint)
            labelPaint.color = if (selected) 0xFFFCE4A6.toInt() else StudioOverlayTokens.TEXT_PRIMARY
            val baseline = pillTop + padV - fm.ascent
            canvas.drawText(text, labelCapsuleRect.centerX(), baseline, labelPaint)
        }

        // 4. Inner anchor quarter-disc (UI quick-toggle / status indicator)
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
        centerPaint.color = StudioOverlayTokens.ICON_CYAN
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
