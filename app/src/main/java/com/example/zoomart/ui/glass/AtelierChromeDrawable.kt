package com.example.zoomart.ui.glass

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Allocation-free Atelier enamel, smoked-glass, and burnished-brass framing drawable.
 *
 * Supports responsive chrome:
 *  - On tablet / non-compact viewports (`ornate = true`), renders double-bevel burnished
 *    brass framing with corner/midpoint diamond studs and subtle enamel starlight accents.
 *  - On compact phones (`ornate = false`), steps down cleanly to a slim brass hairline bevel
 *    with micro corner studs so buttons and autosized labels stay 100% legible and unclipped.
 */
class AtelierChromeDrawable(
    private val style: Style,
    private val density: Float,
    val isOrnate: Boolean = true,
    private val cornerDp: Float = 14f,
    private val borderOnly: Boolean = false,
) : Drawable() {

    enum class Style {
        ENAMEL_CONTAINER,
        ACTIVE_GLOW_PILL,
        INACTIVE_CHIP,
        FROSTED_CARD,
        FROSTED_PILL,
    }

    private val boundsF = RectF()
    private val innerF = RectF()
    private val diamondPath = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    private val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val innerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val ornamentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    private val stardustPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }

    private var cachedW = -1
    private var cachedH = -1

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        cachedW = bounds.width()
        cachedH = bounds.height()
        rebuildShaders(bounds)
    }

    private fun rebuildShaders(bounds: Rect) {
        val w = bounds.width().toFloat().coerceAtLeast(1f)
        val h = bounds.height().toFloat().coerceAtLeast(1f)
        val x0 = bounds.left.toFloat()
        val y0 = bounds.top.toFloat()

        fillPaint.shader = when (style) {
            Style.ENAMEL_CONTAINER -> LinearGradient(
                x0, y0, x0 + w, y0 + h,
                intArrayOf(
                    StudioOverlayTokens.FLOATING_PANEL_TOP,
                    StudioOverlayTokens.FLOATING_PANEL_MID,
                    StudioOverlayTokens.FLOATING_PANEL_END,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            Style.ACTIVE_GLOW_PILL -> LinearGradient(
                x0, y0, x0, y0 + h,
                intArrayOf(
                    0xEE8F3D18.toInt(),
                    0xF2C8652B.toInt(),
                    0xEEF09446.toInt(),
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.INACTIVE_CHIP -> LinearGradient(
                x0, y0, x0, y0 + h,
                intArrayOf(
                    0xD816424A.toInt(),
                    0xE00E2D33.toInt(),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            Style.FROSTED_CARD -> LinearGradient(
                x0, y0, x0 + w * 0.35f, y0 + h,
                intArrayOf(
                    0xDF181513.toInt(),
                    0xE2121110.toInt(),
                    0xDF102226.toInt(),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.FROSTED_PILL -> LinearGradient(
                x0, y0, x0 + w, y0,
                intArrayOf(
                    0xD414282C.toInt(),
                    0xD80E2D33.toInt(),
                    0xD4142629.toInt(),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }

        outerBorderPaint.shader = when (style) {
            Style.ENAMEL_CONTAINER -> LinearGradient(
                x0, y0, x0 + w, y0 + h,
                intArrayOf(
                    StudioOverlayTokens.ACCENT_GOLD,
                    StudioOverlayTokens.ACCENT_BRASS,
                    StudioOverlayTokens.BRASS_ANTIQUE,
                    StudioOverlayTokens.ACCENT_GOLD,
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            Style.ACTIVE_GLOW_PILL -> LinearGradient(
                x0, y0, x0, y0 + h,
                intArrayOf(StudioOverlayTokens.ACCENT_GOLD, StudioOverlayTokens.ACCENT_COPPER),
                null,
                Shader.TileMode.CLAMP,
            )
            else -> null
        }

        if (outerBorderPaint.shader == null) {
            outerBorderPaint.color = when (style) {
                Style.FROSTED_CARD -> 0xB8D9A441.toInt()
                Style.FROSTED_PILL -> 0xA8D9A441.toInt()
                Style.INACTIVE_CHIP -> 0x6E8C5E2A
                else -> StudioOverlayTokens.ACCENT_BRASS
            }
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        if (b.width() != cachedW || b.height() != cachedH) {
            cachedW = b.width()
            cachedH = b.height()
            rebuildShaders(b)
        }

        val radius = cornerDp * density
        val strokePx = when (style) {
            Style.ENAMEL_CONTAINER -> if (isOrnate) (1.8f * density).coerceAtLeast(1.5f) else (1.25f * density).coerceAtLeast(1f)
            Style.ACTIVE_GLOW_PILL -> (1.5f * density).coerceAtLeast(1.2f)
            Style.FROSTED_CARD -> (1.35f * density).coerceAtLeast(1f)
            Style.FROSTED_PILL -> (1.15f * density).coerceAtLeast(1f)
            Style.INACTIVE_CHIP -> (1.0f * density).coerceAtLeast(1f)
        }

        val half = strokePx * 0.5f
        boundsF.set(b.left + half, b.top + half, b.right - half, b.bottom - half)
        if (!borderOnly) {
            canvas.drawRoundRect(boundsF, radius, radius, fillPaint)
        }

        // Subtle stardust micro-accents on ornate enamel containers (no allocations)
        if (style == Style.ENAMEL_CONTAINER && isOrnate && b.width() > 48 * density && b.height() > 36 * density) {
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            stardustPaint.color = 0x38F3CF7A
            canvas.drawCircle(b.left + w * 0.16f, b.top + h * 0.28f, 1.0f * density, stardustPaint)
            canvas.drawCircle(b.left + w * 0.72f, b.top + h * 0.72f, 1.1f * density, stardustPaint)
            stardustPaint.color = 0x324EDCE6
            canvas.drawCircle(b.left + w * 0.44f, b.top + h * 0.22f, 0.9f * density, stardustPaint)
            canvas.drawCircle(b.left + w * 0.86f, b.top + h * 0.36f, 0.9f * density, stardustPaint)
        }

        // Specular top sheen
        if (style != Style.INACTIVE_CHIP) {
            val inset = strokePx + 1f * density
            sheenPaint.strokeWidth = 0.85f * density
            sheenPaint.color = when (style) {
                Style.ACTIVE_GLOW_PILL -> 0x66F3CF7A
                Style.FROSTED_CARD -> 0x38F3CF7A
                Style.FROSTED_PILL -> 0x30F3CF7A
                else -> 0x42F3CF7A
            }
            val topY = b.top + inset
            val padX = (radius * 0.65f).coerceAtLeast(6f * density)
            if (b.right - padX > b.left + padX) {
                canvas.drawLine(b.left + padX, topY, b.right - padX, topY, sheenPaint)
            }
        }

        // Outer burnished brass border
        outerBorderPaint.strokeWidth = strokePx
        canvas.drawRoundRect(boundsF, radius, radius, outerBorderPaint)

        // Inner bevel & filigree corner/midpoint diamonds on ornate enamel containers
        if (style == Style.ENAMEL_CONTAINER) {
            if (isOrnate) {
                val inset = strokePx + 2.2f * density
                innerF.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
                val innerR = (radius - inset).coerceAtLeast(2f * density)
                innerBorderPaint.strokeWidth = 0.8f * density
                innerBorderPaint.color = 0x5E1CA7B8
                canvas.drawRoundRect(innerF, innerR, innerR, innerBorderPaint)

                // Four-point diamond studs at corners/midpoints when container is large enough
                val stud = 2.6f * density
                ornamentPaint.color = StudioOverlayTokens.ACCENT_GOLD
                if (b.width() >= 96 * density && b.height() >= 44 * density) {
                    drawDiamond(canvas, (b.left + b.right) * 0.5f, b.top + strokePx * 0.6f, stud)
                    drawDiamond(canvas, (b.left + b.right) * 0.5f, b.bottom - strokePx * 0.6f, stud)
                }
                if (b.height() >= 96 * density && b.width() >= 44 * density) {
                    drawDiamond(canvas, b.left + strokePx * 0.6f, (b.top + b.bottom) * 0.5f, stud)
                    drawDiamond(canvas, b.right - strokePx * 0.6f, (b.top + b.bottom) * 0.5f, stud)
                }
            } else {
                // Compact phone step-down: tiny corner gold micro-studs only, zero label clipping
                val stud = 1.6f * density
                ornamentPaint.color = 0xC8F3CF7A.toInt()
                val off = (radius * 0.38f).coerceAtLeast(3.5f * density)
                drawDiamond(canvas, b.left + off, b.top + off, stud)
                drawDiamond(canvas, b.right - off, b.top + off, stud)
            }
        }
    }

    private fun drawDiamond(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        diamondPath.rewind()
        diamondPath.moveTo(cx, cy - r)
        diamondPath.lineTo(cx + r, cy)
        diamondPath.lineTo(cx, cy + r)
        diamondPath.lineTo(cx - r, cy)
        diamondPath.close()
        canvas.drawPath(diamondPath, ornamentPaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        outerBorderPaint.alpha = alpha
        innerBorderPaint.alpha = alpha
        sheenPaint.alpha = alpha
        ornamentPaint.alpha = alpha
        stardustPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        outerBorderPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
