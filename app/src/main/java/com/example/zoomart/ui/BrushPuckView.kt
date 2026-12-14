package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.example.zoomart.R
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.StudioOverlayTokens
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Sketchbook Pro Floating Dual-Ring Brush Puck (with Color Puck mode).
 *
 * Interactions:
 *  - Horizontal drag / Outer Ring scrub: adjusts Brush Size (1..160 px) with
 *    live center-viewport concentric preview callback.
 *  - Vertical drag / Inner Ring scrub: adjusts Brush Opacity / Flow (5..100%)
 *    with live percentage HUD readout.
 *  - Center tap: toggles between active brush and its corresponding Eraser.
 *  - Top-right corner tab drag: repositions the Puck anywhere on the canvas
 *    (persisted in SharedPreferences).
 *  - Top-left mode badge tap: switches between Brush Puck and Color Puck
 *    (Hue / Saturation / Luminance scrubbing).
 */
class BrushPuckView(
    context: Context,
    private val onSizeChanged: (Float) -> Unit,
    private val onOpacityChanged: (Float) -> Unit,
    private val onColorChanged: (Int) -> Unit,
    private val onToggleEraser: () -> Unit,
    private val onScrubStateChanged: (active: Boolean, sizePx: Float, opacity: Float, color: Int, label: String) -> Unit,
) : View(context) {

    enum class PuckMode { BRUSH, COLOR }

    var mode: PuckMode = PuckMode.BRUSH
        set(value) {
            field = value
            updateA11yState()
            invalidate()
        }

    var brushSizePx: Float = 16f
        set(value) {
            field = value.coerceIn(1f, 160f)
            updateA11yState()
            invalidate()
        }

    var brushOpacity: Float = 1f
        set(value) {
            field = value.coerceIn(0.05f, 1f)
            updateA11yState()
            invalidate()
        }

    var activeColor: Int = 0xFF1CA7B8.toInt()
        set(value) {
            field = value
            Color.colorToHSV(value, hsv)
            updateA11yState()
            invalidate()
        }

    var isEraserToggled: Boolean = false
        set(value) {
            field = value
            updateA11yState()
            invalidate()
        }

    private var orderedBadges: List<com.example.zoomart.model.BrushPuckItemId> = listOf(
        com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE,
        com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE,
    )

    private fun syncOrderedBadgesFromFlags() {
        val next = ArrayList<com.example.zoomart.model.BrushPuckItemId>(3)
        for (existing in orderedBadges) {
            val enabled = when (existing) {
                com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE -> showModeBadge
                com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE -> showMoveBadge
                com.example.zoomart.model.BrushPuckItemId.QUICK_MENU -> showQuickActionBadge
            }
            if (enabled) next.add(existing)
        }
        if (showModeBadge && com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE !in next) {
            next.add(com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE)
        }
        if (showMoveBadge && com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE !in next) {
            next.add(com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE)
        }
        if (showQuickActionBadge && com.example.zoomart.model.BrushPuckItemId.QUICK_MENU !in next) {
            next.add(com.example.zoomart.model.BrushPuckItemId.QUICK_MENU)
        }
        orderedBadges = next
    }

    private fun badgeCenter(slotIndex: Int, cx: Float, cy: Float): Pair<Float, Float> {
        val offset = outerR * 0.72f
        return when (slotIndex) {
            0 -> (cx - offset) to (cy - offset)
            1 -> (cx + offset) to (cy - offset)
            else -> (cx + offset) to (cy + offset)
        }
    }

    var showModeBadge: Boolean = true
        set(value) {
            field = value
            syncOrderedBadgesFromFlags()
            invalidate()
        }

    var showMoveBadge: Boolean = true
        set(value) {
            field = value
            syncOrderedBadgesFromFlags()
            invalidate()
        }

    var showQuickActionBadge: Boolean = false
        set(value) {
            field = value
            syncOrderedBadgesFromFlags()
            invalidate()
        }

    var centerActionLabel: String? = null
        set(value) {
            field = value
            updateA11yState()
            invalidate()
        }

    var onQuickActionTap: (() -> Unit)? = null

    private val hsv = floatArrayOf(210f, 0.8f, 0.9f)
    private val d = resources.displayMetrics.density
    private val sizePx = (114 * d).toInt()
    private val outerR = 48f * d
    private val innerR = 32f * d
    private val coreR = 17f * d
    private val badgeR = 12f * d
    private var lastTickStep = -1
    private val bezelBitmap: android.graphics.Bitmap? by lazy {
        runCatching {
            android.graphics.BitmapFactory.decodeResource(resources, R.drawable.hud_puck_medallion_bezel)
                ?.takeIf { it.width > 16 && it.height > 16 }
        }.getOrNull()
    }
    private val bezelRect = RectF()
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val brassRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * d
        color = StudioOverlayTokens.ACCENT_BRASS
    }

    private val prefs = context.getSharedPreferences("zoomart_panels", Context.MODE_PRIVATE)
    private var dragMode = DragMode.NONE
    private var downX = 0f
    private var downY = 0f
    private var downRawX = 0f
    private var downRawY = 0f
    private var startLeft = 0
    private var startTop = 0
    private var startSize = 16f
    private var startOpacity = 1f
    private var startHue = 0f
    private var startSat = 1f
    private var startVal = 1f
    private var moved = false

    private enum class DragMode { NONE, SCRUB_AUTO, SCRUB_SIZE, SCRUB_OPACITY, SCRUB_COLOR_RING, REPOSITION }

    private val outerRect = RectF()
    private val innerRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = StudioOverlayTokens.PUCK_SURFACE
    }
    private val ringTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f * d
        color = StudioOverlayTokens.PUCK_RING_OUTER
    }
    private val outerArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * d
        strokeCap = Paint.Cap.ROUND
        color = StudioOverlayTokens.PUCK_RING_ACTIVE
    }
    private val innerArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.5f * d
        strokeCap = Paint.Cap.ROUND
        color = StudioOverlayTokens.PUCK_RING_OPACITY
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * d
        color = StudioOverlayTokens.PANEL_BORDER
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = StudioOverlayTokens.ORBIT_TEAL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 9.5f * d
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        color = StudioOverlayTokens.TEXT_PRIMARY
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 8f * d
        color = StudioOverlayTokens.PEACOCK_GLOW
    }
    private val hueRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f * d
    }

    init {
        isFocusable = true
        contentDescription = context.getString(R.string.brush_puck_a11y)
        Color.colorToHSV(activeColor, hsv)
        updateA11yState()
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View,
                info: AccessibilityNodeInfoCompat,
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.contentDescription = host.context.getString(R.string.brush_puck_a11y)
                info.stateDescription = currentStateDescription()
                info.isClickable = true
                info.isScrollable = true
                info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK)
                info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
                // The Quick Tools badge is otherwise reachable only by coordinate touch; expose it to
                // TalkBack / Switch Access while (and only while) the badge is visible.
                if (showQuickActionBadge && onQuickActionTap != null) {
                    info.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            R.id.puck_action_quick_tools,
                            host.context.getString(R.string.dock_quick_tools),
                        ),
                    )
                }
            }

            override fun performAccessibilityAction(
                host: View,
                action: Int,
                args: Bundle?,
            ): Boolean {
                return when (action) {
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK.id -> {
                        GlassStyle.selectionTap(context)
                        onToggleEraser()
                        updateA11yState()
                        true
                    }
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD.id -> {
                        stepAdjust(+1)
                        true
                    }
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD.id -> {
                        stepAdjust(-1)
                        true
                    }
                    R.id.puck_action_quick_tools -> {
                        val handler = onQuickActionTap
                        if (showQuickActionBadge && handler != null) {
                            GlassStyle.selectionTap(context)
                            handler.invoke()
                            true
                        } else {
                            false
                        }
                    }
                    else -> super.performAccessibilityAction(host, action, args)
                }
            }
        })
    }

    private fun currentStateDescription(): String {
        val base = if (mode == PuckMode.BRUSH) {
            context.getString(R.string.puck_state_brush, brushSizePx.toInt(), (brushOpacity * 100f).toInt())
        } else {
            context.getString(R.string.puck_state_color, hsv[0].toInt(), (brushOpacity * 100f).toInt())
        }
        val act = centerActionLabel
        return if (act.isNullOrBlank()) base else "$base · ${context.getString(R.string.hud_puck_state_center_action, act)}"
    }

    fun applyCustomization(config: com.example.zoomart.model.HudConfig, actionLabel: String?) {
        val visibleOrdered = config.brushPuckItems
            .filter { it.placement == com.example.zoomart.model.HudPlacement.HUD }
            .mapNotNull { com.example.zoomart.model.BrushPuckItemId.fromId(it.id) }
        showModeBadge = com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE in visibleOrdered
        showMoveBadge = com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE in visibleOrdered
        showQuickActionBadge = com.example.zoomart.model.BrushPuckItemId.QUICK_MENU in visibleOrdered
        orderedBadges = visibleOrdered
        centerActionLabel = actionLabel
        invalidate()
    }

    private fun updateA11yState() {
        ViewCompat.setStateDescription(this, currentStateDescription())
    }

    private fun stepAdjust(dir: Int) {
        if (mode == PuckMode.BRUSH) {
            val delta = maxOf(2f, brushSizePx * 0.10f) * dir
            val next = (brushSizePx + delta).coerceIn(1f, 160f)
            brushSizePx = next
            onSizeChanged(next)
        } else {
            hsv[0] = (hsv[0] + 18f * dir + 360f) % 360f
            val newCol = Color.HSVToColor(hsv)
            activeColor = newCol
            onColorChanged(newCol)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { restorePosition(); clampToParent() }
    }

    private fun restorePosition() {
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        val savedX = prefs.getInt("puck_x", -1)
        val savedY = prefs.getInt("puck_y", -1)
        val p = parent as? View
        if (savedX >= 0 && savedY >= 0 && p != null && p.width > 0 && p.height > 0) {
            lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
            lp.leftMargin = savedX.coerceIn(0, (p.width - sizePx).coerceAtLeast(0))
            lp.topMargin = savedY.coerceIn(0, (p.height - sizePx).coerceAtLeast(0))
            layoutParams = lp
        }
    }

    fun clampToParent() {
        val p = parent as? View ?: return
        val pw = p.width
        val ph = p.height
        if (pw <= 0 || ph <= 0) return
        val viewW = width.takeIf { it > 0 } ?: sizePx
        val viewH = height.takeIf { it > 0 } ?: sizePx
        val lp = layoutParams as? FrameLayout.LayoutParams
        if (lp != null && lp.gravity == (android.view.Gravity.TOP or android.view.Gravity.START)) {
            val maxX = (pw - viewW).coerceAtLeast(0)
            val maxY = (ph - viewH).coerceAtLeast(0)
            val clampedX = lp.leftMargin.coerceIn(0, maxX)
            val clampedY = lp.topMargin.coerceIn(0, maxY)
            if (clampedX != lp.leftMargin || clampedY != lp.topMargin) {
                lp.leftMargin = clampedX
                lp.topMargin = clampedY
                layoutParams = lp
            }
        }
        val minTx = -left.toFloat()
        val maxTx = (pw - viewW - left).coerceAtLeast(minTx.toInt()).toFloat()
        val minTy = -top.toFloat()
        val maxTy = (ph - viewH - top).coerceAtLeast(minTy.toInt()).toFloat()
        if (translationX < minTx || translationX > maxTx) {
            translationX = translationX.coerceIn(minTx, maxTx)
        }
        if (translationY < minTy || translationY > maxTy) {
            translationY = translationY.coerceIn(minTy, maxTy)
        }
    }

    fun restorePuckState(puckMode: PuckMode, tx: Float, ty: Float) {
        mode = puckMode
        translationX = tx
        translationY = ty
        clampToParent()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(sizePx, sizePx)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width * 0.5f
        val cy = height * 0.5f

        // Base dark enamel disc + ornate brass astrolabe medallion bezel
        canvas.drawCircle(cx, cy, outerR + 3f * d, bgPaint)
        val bezel = bezelBitmap
        if (bezel != null) {
            val r = outerR + 8f * d
            bezelRect.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawBitmap(bezel, null, bezelRect, bezelPaint)
        } else {
            canvas.drawCircle(cx, cy, outerR + 3f * d, brassRimPaint)
        }
        canvas.drawCircle(cx, cy, outerR + 1.5f * d, borderPaint)

        outerRect.set(cx - outerR + 4f * d, cy - outerR + 4f * d, cx + outerR - 4f * d, cy + outerR - 4f * d)
        innerRect.set(cx - innerR + 2f * d, cy - innerR + 2f * d, cx + innerR - 2f * d, cy + innerR - 2f * d)

        if (mode == PuckMode.BRUSH) {
            // Outer ring: Size
            canvas.drawCircle(cx, cy, outerR - 4f * d, ringTrackPaint)
            val sizeSweep = ((brushSizePx - 1f) / 159f).coerceIn(0.03f, 1f) * 320f
            canvas.drawArc(outerRect, 110f, sizeSweep, false, outerArcPaint)

            // Inner ring: Opacity / Flow
            val opSweep = brushOpacity.coerceIn(0.05f, 1f) * 320f
            canvas.drawArc(innerRect, 110f, opSweep, false, innerArcPaint)

            // Core disc (shows eraser indicator or active brush dot)
            corePaint.color = if (isEraserToggled) StudioOverlayTokens.ACCENT_COPPER else activeColor
            corePaint.alpha = (brushOpacity * 255f).toInt().coerceIn(45, 255)
            canvas.drawCircle(cx, cy, coreR, corePaint)
            canvas.drawCircle(cx, cy, coreR, borderPaint)

            // Crisp live HUD readouts
            val sizeLabel = if (isEraserToggled) "ERASE" else "${brushSizePx.toInt()}px"
            canvas.drawText(sizeLabel, cx, cy - 1f * d, textPaint)
            canvas.drawText("${(brushOpacity * 100).toInt()}%", cx, cy + 9.5f * d, subTextPaint)
        } else {
            // Color Puck mode: Hue sweep ring + Sat/Lum center fill
            if (hueRingPaint.shader == null) {
                hueRingPaint.shader = SweepGradient(
                    cx, cy,
                    intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED),
                    null,
                )
            }
            canvas.drawCircle(cx, cy, outerR - 5f * d, hueRingPaint)
            // Inner luminance arc
            val lumSweep = hsv[2].coerceIn(0.05f, 1f) * 320f
            canvas.drawArc(innerRect, 110f, lumSweep, false, outerArcPaint)

            corePaint.color = activeColor
            corePaint.alpha = 255
            canvas.drawCircle(cx, cy, coreR + 2f * d, corePaint)
            canvas.drawCircle(cx, cy, coreR + 2f * d, borderPaint)
            canvas.drawText("HSL", cx, cy + 3.5f * d, textPaint)
        }

        orderedBadges.forEachIndexed { idx, badgeId ->
            val (bx, by) = badgeCenter(idx, cx, cy)
            canvas.drawCircle(bx, by, badgeR, badgeBgPaint)
            canvas.drawCircle(bx, by, badgeR, borderPaint)
            val glyph = when (badgeId) {
                com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE -> if (mode == PuckMode.BRUSH) "◐" else "✎"
                com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE -> "✥"
                com.example.zoomart.model.BrushPuckItemId.QUICK_MENU -> "★"
            }
            canvas.drawText(glyph, bx, by + 3.5f * d, textPaint)
        }
    }

    fun isPointOnHud(x: Float, y: Float): Boolean {
        if (visibility != VISIBLE) return false
        val cx = width * 0.5f
        val cy = height * 0.5f
        if (hypot(x - cx, y - cy) <= outerR + 6f * d) return true
        for (idx in orderedBadges.indices) {
            val (bx, by) = badgeCenter(idx, cx, cy)
            if (hypot(x - bx, y - by) <= badgeR * 1.45f) return true
        }
        return false
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (visibility == VISIBLE && isPointOnHud(event.x, event.y)) return true
        return super.onHoverEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cx = width * 0.5f
        val cy = height * 0.5f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val distCenter = hypot(event.x - cx, event.y - cy)
                var hitBadge: com.example.zoomart.model.BrushPuckItemId? = null
                orderedBadges.forEachIndexed { idx, badgeId ->
                    if (hitBadge == null) {
                        val (bx, by) = badgeCenter(idx, cx, cy)
                        if (hypot(event.x - bx, event.y - by) <= badgeR * 1.45f) {
                            hitBadge = badgeId
                        }
                    }
                }
                val hitMode = hitBadge == com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE
                val hitMove = hitBadge == com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE
                val hitQuick = hitBadge == com.example.zoomart.model.BrushPuckItemId.QUICK_MENU
                if (hitBadge == null && distCenter > outerR + 6f * d) return false

                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                downRawX = event.rawX
                downRawY = event.rawY
                moved = false

                if (hitMode) {
                    GlassStyle.selectionTap(context)
                    com.example.zoomart.ui.glass.Springs.pulse(this)
                    mode = if (mode == PuckMode.BRUSH) PuckMode.COLOR else PuckMode.BRUSH
                    dragMode = DragMode.NONE
                    return true
                }
                if (hitQuick) {
                    GlassStyle.selectionTap(context)
                    dragMode = DragMode.NONE
                    onQuickActionTap?.invoke()
                    return true
                }
                if (hitMove) {
                    dragMode = DragMode.REPOSITION
                    val lp = layoutParams as? FrameLayout.LayoutParams
                    startLeft = left
                    startTop = top
                    if (lp != null) {
                        lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
                        lp.leftMargin = startLeft
                        lp.topMargin = startTop
                        layoutParams = lp
                    }
                    GlassStyle.pressTap(context)
                    return true
                }

                startSize = brushSizePx
                startOpacity = brushOpacity
                startHue = hsv[0]
                startSat = hsv[1]
                startVal = hsv[2]
                dragMode = when {
                    mode == PuckMode.COLOR && distCenter >= innerR -> DragMode.SCRUB_COLOR_RING
                    else -> DragMode.SCRUB_AUTO
                }
                GlassStyle.pressTap(context)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (hypot(dx, dy) > 6f * d) moved = true

                when (dragMode) {
                    DragMode.REPOSITION -> {
                        val lp = layoutParams as? FrameLayout.LayoutParams ?: return true
                        val p = parent as? View
                        val maxX = ((p?.width ?: 1080) - width).coerceAtLeast(0)
                        val maxY = ((p?.height ?: 1920) - height).coerceAtLeast(0)
                        lp.leftMargin = (startLeft + dx.toInt()).coerceIn(0, maxX)
                        lp.topMargin = (startTop + dy.toInt()).coerceIn(0, maxY)
                        layoutParams = lp
                        return true
                    }
                    DragMode.SCRUB_COLOR_RING -> {
                        val ang = Math.toDegrees(atan2((event.y - cy).toDouble(), (event.x - cx).toDouble())).toFloat()
                        hsv[0] = (ang + 360f) % 360f
                        val newCol = Color.HSVToColor(hsv)
                        activeColor = newCol
                        onColorChanged(newCol)
                        onScrubStateChanged(
                            true, brushSizePx, brushOpacity, newCol,
                            context.getString(R.string.puck_hue_readout, hsv[0].toInt()),
                        )
                        return true
                    }
                    DragMode.SCRUB_AUTO, DragMode.SCRUB_SIZE, DragMode.SCRUB_OPACITY -> {
                        if (!moved) return true
                        if (mode == PuckMode.COLOR) {
                            hsv[1] = (startSat + dx / (160f * d)).coerceIn(0f, 1f)
                            hsv[2] = (startVal - dy / (160f * d)).coerceIn(0.02f, 1f)
                            val newCol = Color.HSVToColor(hsv)
                            activeColor = newCol
                            onColorChanged(newCol)
                            onScrubStateChanged(
                                true, brushSizePx, brushOpacity, newCol,
                                context.getString(
                                    R.string.puck_sat_lum_readout,
                                    (hsv[1] * 100).toInt(),
                                    (hsv[2] * 100).toInt(),
                                ),
                            )
                            return true
                        }
                        if (dragMode == DragMode.SCRUB_AUTO) {
                            dragMode = if (abs(dx) >= abs(dy)) DragMode.SCRUB_SIZE else DragMode.SCRUB_OPACITY
                        }
                        if (dragMode == DragMode.SCRUB_SIZE) {
                            val nextSize = (startSize + dx / (2.2f * d)).coerceIn(1f, 160f)
                            brushSizePx = nextSize
                            val step = (nextSize / 10f).toInt()
                            if (step != lastTickStep) {
                                lastTickStep = step
                                com.example.zoomart.ui.glass.Springs.tick(this)
                            }
                            onSizeChanged(nextSize)
                            onScrubStateChanged(
                                true, nextSize, brushOpacity, activeColor,
                                context.getString(
                                    R.string.puck_size_op_readout,
                                    nextSize.toInt(),
                                    (brushOpacity * 100).toInt(),
                                ),
                            )
                        } else {
                            val nextOp = (startOpacity - dy / (150f * d)).coerceIn(0.05f, 1f)
                            brushOpacity = nextOp
                            val step = (nextOp * 10f).toInt()
                            if (step != lastTickStep) {
                                lastTickStep = step
                                com.example.zoomart.ui.glass.Springs.tick(this)
                            }
                            onOpacityChanged(nextOp)
                            onScrubStateChanged(
                                true, brushSizePx, nextOp, activeColor,
                                context.getString(
                                    R.string.puck_op_size_readout,
                                    (nextOp * 100).toInt(),
                                    brushSizePx.toInt(),
                                ),
                            )
                        }
                        return true
                    }
                    DragMode.NONE -> return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDrag = dragMode
                dragMode = DragMode.NONE
                parent?.requestDisallowInterceptTouchEvent(false)
                if (wasDrag == DragMode.REPOSITION) {
                    val lp = layoutParams as? FrameLayout.LayoutParams
                    if (lp != null) {
                        prefs.edit().putInt("puck_x", lp.leftMargin).putInt("puck_y", lp.topMargin).apply()
                    }
                    return true
                }
                if (wasDrag != DragMode.NONE) {
                    lastTickStep = -1
                    onScrubStateChanged(false, brushSizePx, brushOpacity, activeColor, "")
                    if (moved) {
                        com.example.zoomart.ui.glass.Springs.pulse(this)
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        // Tap center -> toggle Brush <-> Eraser
                        GlassStyle.selectionTap(context)
                        com.example.zoomart.ui.glass.Springs.pulse(this)
                        onToggleEraser()
                    }
                }
                return true
            }
        }
        return false
    }
}
