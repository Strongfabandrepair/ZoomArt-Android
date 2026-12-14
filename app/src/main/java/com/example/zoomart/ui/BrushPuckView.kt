package com.example.zoomart.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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
        com.example.zoomart.model.BrushPuckItemId.QUICK_MENU,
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

    private fun computeBezelRect(w: Int = width, h: Int = height, out: RectF = bezelRect): RectF {
        val effW = (if (w > 0) w else sizePx).toFloat()
        val effH = (if (h > 0) h else sizePx).toFloat()
        val minSide = minOf(effW, effH)
        val bezelSide = (minSide - shadowPad * 2f).coerceAtLeast(minSide * 0.84f)
        val left = (effW - bezelSide) * 0.5f
        val top = (effH - bezelSide) * 0.5f
        out.set(left, top, left + bezelSide, top + bezelSide)
        return out
    }

    private fun badgeCenter(slotIndex: Int, cx: Float, cy: Float): Pair<Float, Float> {
        val r = computeBezelRect(out = hitBezelRect)
        return when (slotIndex) {
            0 -> (r.left + r.width() * 0.217f) to (r.top + r.height() * 0.218f)
            1 -> (r.left + r.width() * 0.782f) to (r.top + r.height() * 0.218f)
            else -> (r.left + r.width() * 0.781f) to (r.top + r.height() * 0.779f)
        }
    }

    internal fun visibleCornerBadgesForTest(): List<com.example.zoomart.model.BrushPuckItemId> =
        orderedBadges.toList()

    internal fun badgeCenterForTest(slotIndex: Int): Pair<Float, Float> =
        badgeCenter(slotIndex, (if (width > 0) width else sizePx) * 0.5f, (if (height > 0) height else sizePx) * 0.5f)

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

    var showQuickActionBadge: Boolean = true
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
    private val shadowPad = 8f * d
    private val sizePx = (148 * d).toInt()
    private val outerR = 48f * d
    private val innerR = 32f * d
    private val coreR = 15.5f * d
    private val badgeR = 13f * d
    private var lastTickStep = -1
    private var pressedBadge: com.example.zoomart.model.BrushPuckItemId? = null
    private val bezelBitmap: Bitmap? by lazy {
        runCatching {
            android.graphics.BitmapFactory.decodeResource(resources, R.drawable.hud_puck_medallion_bezel)
                ?.takeIf { it.width > 16 && it.height > 16 }
        }.getOrNull()
    }
    private val shadowCoreRatio = 110f
    private val shadowPadPx = 6
    private val bezelShadowBitmap: Bitmap? by lazy {
        val src = bezelBitmap ?: return@lazy null
        runCatching {
            val core = shadowCoreRatio.toInt()
            val pad = shadowPadPx
            val sw = core + pad * 2
            val scaled = Bitmap.createScaledBitmap(src, core, core, true)
            val srcPx = IntArray(core * core)
            scaled.getPixels(srcPx, 0, core, 0, 0, core, core)
            if (scaled !== src) scaled.recycle()

            val alphaBuf = IntArray(sw * sw)
            for (y in 0 until core) {
                val dstRow = (y + pad) * sw + pad
                val srcRow = y * core
                for (x in 0 until core) {
                    alphaBuf[dstRow + x] = (srcPx[srcRow + x] ushr 24) and 0xFF
                }
            }
            val tmp = IntArray(sw * sw)
            // 2-pass separable tent blur (r=3) for a soft, silhouette-matched ambient + contact shadow
            repeat(2) {
                for (y in 0 until sw) {
                    val row = y * sw
                    for (x in 0 until sw) {
                        var sum = 0
                        var wSum = 0
                        for (k in -3..3) {
                            val xi = (x + k).coerceIn(0, sw - 1)
                            val wt = 4 - kotlin.math.abs(k)
                            sum += alphaBuf[row + xi] * wt
                            wSum += wt
                        }
                        tmp[row + x] = sum / wSum
                    }
                }
                for (y in 0 until sw) {
                    val row = y * sw
                    for (x in 0 until sw) {
                        var sum = 0
                        var wSum = 0
                        for (k in -3..3) {
                            val yi = (y + k).coerceIn(0, sw - 1)
                            val wt = 4 - kotlin.math.abs(k)
                            sum += tmp[yi * sw + x] * wt
                            wSum += wt
                        }
                        alphaBuf[row + x] = sum / wSum
                    }
                }
            }
            val outPx = IntArray(sw * sw) { i ->
                val a = alphaBuf[i].coerceIn(0, 255)
                (a shl 24) or 0x040C10
            }
            Bitmap.createBitmap(outPx, sw, sw, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }
    private val bezelRect = RectF()
    private val hitBezelRect = RectF()
    private val shadowRect = RectF()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = 112
    }
    private val fallbackShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val socketFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val socketRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * d
    }
    private val cornerIconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.45f * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = StudioOverlayTokens.ICON_CYAN
    }
    private val cornerIconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = StudioOverlayTokens.ICON_CYAN
    }
    private val cornerIconPath = Path()
    private val cornerArcRect = RectF()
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
        color = StudioOverlayTokens.ICON_CYAN
    }
    private val hueRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f * d
    }

    init {
        isFocusable = true
        contentDescription = context.getString(R.string.brush_puck_a11y)
        // Disable Android's top-center spot shadow so moving the puck near the bottom edge
        // never projects a downward oval crescent beneath the bezel; preserve Z-order via translationZ.
        outlineProvider = null
        clipToOutline = false
        elevation = 0f
        translationZ = GlassStyle.Z_MEDALLION * d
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
        computeBezelRect(width, height, bezelRect)
        val bezelW = bezelRect.width()
        val apertureR = (bezelW * 0.285f).coerceAtLeast(28f * d)
        val gaugeOuterR = (apertureR - 5f * d).coerceAtLeast(22f * d)
        val gaugeInnerR = (apertureR - 12.5f * d).coerceAtLeast(16f * d)

        // Position-invariant silhouette-matched soft shadow (identical at top, middle, and bottom of viewport)
        val sh = bezelShadowBitmap
        val yShift = 2.2f * d
        if (sh != null) {
            val extra = bezelW * (shadowPadPx / shadowCoreRatio)
            shadowRect.set(
                bezelRect.left - extra,
                bezelRect.top - extra + yShift,
                bezelRect.right + extra,
                bezelRect.bottom + extra + yShift,
            )
            canvas.drawBitmap(sh, null, shadowRect, shadowPaint)
        } else {
            val fallR = bezelW * 0.52f
            fallbackShadowPaint.shader = RadialGradient(
                cx, cy + yShift, fallR,
                intArrayOf(0x66040C10, 0x30040C10, Color.TRANSPARENT),
                floatArrayOf(0f, 0.70f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy + yShift, fallR, fallbackShadowPaint)
        }

        // Recessed dark enamel aperture disc behind transparent astrolabe center
        canvas.drawCircle(cx, cy, apertureR + 2f * d, bgPaint)

        outerRect.set(cx - gaugeOuterR, cy - gaugeOuterR, cx + gaugeOuterR, cy + gaugeOuterR)
        innerRect.set(cx - gaugeInnerR, cy - gaugeInnerR, cx + gaugeInnerR, cy + gaugeInnerR)

        if (mode == PuckMode.BRUSH) {
            ringTrackPaint.strokeWidth = 4.6f * d
            outerArcPaint.strokeWidth = 4.0f * d
            innerArcPaint.strokeWidth = 3.6f * d

            // Outer ring: Brush Size
            canvas.drawCircle(cx, cy, gaugeOuterR, ringTrackPaint)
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
            hueRingPaint.strokeWidth = 5.0f * d
            if (hueRingPaint.shader == null) {
                hueRingPaint.shader = SweepGradient(
                    cx, cy,
                    intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED),
                    null,
                )
            }
            canvas.drawCircle(cx, cy, gaugeOuterR, hueRingPaint)
            val lumSweep = hsv[2].coerceIn(0.05f, 1f) * 320f
            canvas.drawArc(innerRect, 110f, lumSweep, false, outerArcPaint)

            corePaint.color = activeColor
            corePaint.alpha = 255
            canvas.drawCircle(cx, cy, coreR + 1.5f * d, corePaint)
            canvas.drawCircle(cx, cy, coreR + 1.5f * d, borderPaint)
            canvas.drawText("HSL", cx, cy + 3.5f * d, textPaint)
        }

        // 3D sculpted astrolabe compass bezel wraps cleanly over the dial edge (integrated corner lugs)
        val bezel = bezelBitmap
        if (bezel != null) {
            canvas.drawBitmap(bezel, null, bezelRect, bezelPaint)
        } else {
            canvas.drawCircle(cx, cy, apertureR, brassRimPaint)
        }

        // Draw crisp luminous cyan vector icons centered inside their integrated circular brass corner sockets
        val socketR = (bezelW * 0.084f).coerceAtLeast(8.5f * d)
        val iconR = socketR * 0.56f
        orderedBadges.forEachIndexed { idx, badgeId ->
            val (bx, by) = badgeCenter(idx, cx, cy)
            val active = (pressedBadge == badgeId) ||
                (badgeId == com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE && mode == PuckMode.COLOR)
            socketFillPaint.color = if (active) 0xF23A1C0B.toInt() else 0xF2081B20.toInt()
            canvas.drawCircle(bx, by, socketR, socketFillPaint)
            socketRimPaint.color = if (active) 0xFFFCE4A6.toInt() else 0xCCF3CF7A.toInt()
            canvas.drawCircle(bx, by, socketR, socketRimPaint)

            when (badgeId) {
                com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE -> {
                    if (mode == PuckMode.BRUSH) {
                        val cr = iconR * 0.86f
                        cornerArcRect.set(bx - cr, by - cr, bx + cr, by + cr)
                        canvas.drawArc(cornerArcRect, 90f, 180f, true, cornerIconFillPaint)
                        canvas.drawCircle(bx, by, cr, cornerIconStrokePaint)
                    } else {
                        // Diagonal nib / brush icon when returning to Brush mode from Color mode
                        val r = iconR * 0.82f
                        canvas.drawLine(bx - r * 0.55f, by + r * 0.55f, bx + r * 0.70f, by - r * 0.70f, cornerIconStrokePaint)
                        cornerIconPath.rewind()
                        cornerIconPath.moveTo(bx - r * 0.78f, by + r * 0.78f)
                        cornerIconPath.lineTo(bx - r * 0.65f, by + r * 0.25f)
                        cornerIconPath.lineTo(bx - r * 0.25f, by + r * 0.65f)
                        cornerIconPath.close()
                        canvas.drawPath(cornerIconPath, cornerIconFillPaint)
                    }
                }
                com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE -> {
                    val arm = iconR * 0.88f
                    val tip = iconR * 0.28f
                    cornerIconPath.rewind()
                    // Horizontal & vertical cross shafts
                    cornerIconPath.moveTo(bx - arm, by); cornerIconPath.lineTo(bx + arm, by)
                    cornerIconPath.moveTo(bx, by - arm); cornerIconPath.lineTo(bx, by + arm)
                    // N / S / W / E arrowheads
                    cornerIconPath.moveTo(bx - tip, by - arm + tip); cornerIconPath.lineTo(bx, by - arm); cornerIconPath.lineTo(bx + tip, by - arm + tip)
                    cornerIconPath.moveTo(bx - tip, by + arm - tip); cornerIconPath.lineTo(bx, by + arm); cornerIconPath.lineTo(bx + tip, by + arm - tip)
                    cornerIconPath.moveTo(bx - arm + tip, by - tip); cornerIconPath.lineTo(bx - arm, by); cornerIconPath.lineTo(bx - arm + tip, by + tip)
                    cornerIconPath.moveTo(bx + arm - tip, by - tip); cornerIconPath.lineTo(bx + arm, by); cornerIconPath.lineTo(bx + arm - tip, by + tip)
                    canvas.drawPath(cornerIconPath, cornerIconStrokePaint)
                }
                com.example.zoomart.model.BrushPuckItemId.QUICK_MENU -> {
                    val outerStar = iconR * 0.94f
                    val innerStar = iconR * 0.41f
                    cornerIconPath.rewind()
                    for (p in 0 until 10) {
                        val angle = -Math.PI / 2.0 + p * (Math.PI / 5.0)
                        val rad = if (p % 2 == 0) outerStar else innerStar
                        val px = bx + kotlin.math.cos(angle).toFloat() * rad
                        val py = by + kotlin.math.sin(angle).toFloat() * rad
                        if (p == 0) cornerIconPath.moveTo(px, py) else cornerIconPath.lineTo(px, py)
                    }
                    cornerIconPath.close()
                    canvas.drawPath(cornerIconPath, cornerIconFillPaint)
                }
            }
        }
    }

    fun isPointOnHud(x: Float, y: Float): Boolean {
        if (visibility != VISIBLE) return false
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = computeBezelRect(out = hitBezelRect)
        if (hypot(x - cx, y - cy) <= r.width() * 0.45f) return true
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
                val hitR = computeBezelRect(out = hitBezelRect).width() * 0.45f
                if (hitBadge == null && distCenter > hitR) return false

                pressedBadge = hitBadge
                if (hitBadge != null) invalidate()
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
                if (pressedBadge != null) {
                    pressedBadge = null
                    invalidate()
                }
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
