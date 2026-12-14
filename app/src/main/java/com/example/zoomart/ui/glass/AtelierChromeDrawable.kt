package com.example.zoomart.ui.glass

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Allocation-free 3D Atelier enamel, recessed well, smoked-glass, and sculpted
 * burnished-brass framing drawable obeying ZoomArt's unified 315° lighting rig:
 *
 *  - Upper-left (~315°) champagne highlight ridge (#FCE4A6)
 *  - Brushed antique brass body (#C9923B) and burnished bronze underside (#5C3A16)
 *  - Lower-right warm copper bounce (#F09446)
 *  - On API 33+, layered AGSL metallic brass / Fresnel sheen (frozen during canvas strokes)
 *  - On API 28–32, multi-stop Canvas bevel gradients preserve cohesive 3D relief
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
        RECESSED_WELL,
        SCULPTED_PILL,
        FROSTED_CARD,
        FROSTED_PILL,
    }

    private val boundsF = RectF()
    private val innerF = RectF()
    private val scrollPath = Path()
    private val facetPath = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    private val innerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    private val agslOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val innerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val recessShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val filigreePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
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
                    0xF416424A.toInt(), // deep teal-slate illuminated top-left
                    0xF50E2D33.toInt(), // mid teal enamel
                    0xF71F211B.toInt(), // subtle warm dark bronze bounce bottom-right
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.ACTIVE_GLOW_PILL -> LinearGradient(
                x0, y0, x0, y0 + h,
                intArrayOf(
                    0xF5F29D46.toInt(),
                    0xF4C8652B.toInt(),
                    0xF67A2E0F.toInt(),
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.INACTIVE_CHIP -> LinearGradient(
                x0, y0, x0, y0 + h,
                intArrayOf(0xDA16424A.toInt(), 0xE20A2126.toInt()),
                null,
                Shader.TileMode.CLAMP,
            )
            Style.RECESSED_WELL -> LinearGradient(
                x0, y0, x0, y0 + h,
                intArrayOf(
                    0xEE081C21.toInt(), // dark occluded upper well
                    0xEE0E2F36.toInt(), // deep enamel well center
                    0xEE143C44.toInt(), // subtle bounce floor
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.SCULPTED_PILL -> LinearGradient(
                x0, y0, x0, y0 + h,
                intArrayOf(
                    0xF215454E.toInt(),
                    0xF40C2A30.toInt(),
                    0xF6081B20.toInt(),
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.FROSTED_CARD -> LinearGradient(
                x0, y0, x0 + w * 0.4f, y0 + h,
                intArrayOf(0xAE181513.toInt(), 0xAD121110.toInt(), 0xB2102226.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.FROSTED_PILL -> LinearGradient(
                x0, y0, x0, y0 + h,
                intArrayOf(
                    0xCC183A40.toInt(),
                    0xD20F282E.toInt(),
                    0xD80A1D22.toInt(),
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        innerGlowPaint.shader = when (style) {
            Style.ACTIVE_GLOW_PILL -> RadialGradient(
                x0 + w * 0.5f,
                y0 + h * 0.35f,
                maxOf(w, h) * 0.65f,
                intArrayOf(0x66FCE4A6, 0x33F09446, Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.ENAMEL_CONTAINER -> RadialGradient(
                x0 + w * 0.25f,
                y0 + h * 0.18f,
                maxOf(w, h) * 0.72f,
                intArrayOf(0x284EDCE6, 0x18F09446, Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            else -> null
        }

        outerBorderPaint.shader = when (style) {
            Style.ENAMEL_CONTAINER, Style.SCULPTED_PILL -> LinearGradient(
                x0, y0, x0 + w, y0 + h,
                intArrayOf(
                    0xFFFCE4A6.toInt(), // 315° champagne key highlight
                    0xFFC9923B.toInt(), // brushed antique gold body
                    0xFF5C3A16.toInt(), // deep burnished bronze underside
                    0xFFD9A441.toInt(), // warm gold corner bounce
                ),
                floatArrayOf(0f, 0.35f, 0.78f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.ACTIVE_GLOW_PILL -> LinearGradient(
                x0, y0, x0 + w, y0 + h,
                intArrayOf(0xFFFCE4A6.toInt(), 0xFFF09446.toInt(), 0xFF8C4519.toInt()),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
            Style.RECESSED_WELL -> LinearGradient(
                x0, y0, x0 + w, y0 + h,
                intArrayOf(0x555C3A16, 0x88C9923B.toInt(), 0xB8FCE4A6.toInt()),
                null,
                Shader.TileMode.CLAMP,
            )
            Style.FROSTED_CARD -> LinearGradient(
                x0, y0, x0 + w, y0 + h,
                intArrayOf(0xE0FCE4A6.toInt(), 0xAAC9923B.toInt(), 0x705C3A16),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            else -> null
        }

        if (outerBorderPaint.shader == null) {
            outerBorderPaint.color = when (style) {
                Style.FROSTED_PILL -> 0xA8C9923B.toInt()
                Style.INACTIVE_CHIP -> 0x7E8C5E2A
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
            Style.ENAMEL_CONTAINER -> if (isOrnate) (2.3f * density).coerceAtLeast(2f) else (1.4f * density).coerceAtLeast(1.2f)
            Style.SCULPTED_PILL -> if (isOrnate) (2.0f * density).coerceAtLeast(1.6f) else (1.4f * density).coerceAtLeast(1.2f)
            Style.ACTIVE_GLOW_PILL -> (1.6f * density).coerceAtLeast(1.3f)
            Style.RECESSED_WELL -> (1.1f * density).coerceAtLeast(1f)
            Style.FROSTED_CARD -> (1.4f * density).coerceAtLeast(1.1f)
            Style.FROSTED_PILL -> (1.05f * density).coerceAtLeast(1f)
            Style.INACTIVE_CHIP -> (1.0f * density).coerceAtLeast(1f)
        }

        val half = strokePx * 0.5f
        boundsF.set(b.left + half, b.top + half, b.right - half, b.bottom - half)

        if (!borderOnly) {
            canvas.drawRoundRect(boundsF, radius, radius, fillPaint)
            if (innerGlowPaint.shader != null) {
                canvas.drawRoundRect(boundsF, radius, radius, innerGlowPaint)
            }
        }

        val w = b.width().toFloat()
        val h = b.height().toFloat()

        // Sparse atmospheric stardust micro-speckles on ornate enamel housings
        if (style == Style.ENAMEL_CONTAINER && isOrnate && !borderOnly && w > 48 * density && h > 36 * density) {
            stardustPaint.color = 0x46FCE4A6
            canvas.drawCircle(b.left + w * 0.16f, b.top + h * 0.28f, 1.0f * density, stardustPaint)
            canvas.drawCircle(b.left + w * 0.72f, b.top + h * 0.72f, 1.1f * density, stardustPaint)
            stardustPaint.color = 0x3C4EDCE6
            canvas.drawCircle(b.left + w * 0.44f, b.top + h * 0.22f, 0.9f * density, stardustPaint)
            canvas.drawCircle(b.left + w * 0.86f, b.top + h * 0.36f, 0.9f * density, stardustPaint)
            stardustPaint.color = 0x32F09446
            canvas.drawCircle(b.left + w * 0.28f, b.top + h * 0.78f, 0.85f * density, stardustPaint)
        }

        // Negative-depth inner occlusion & bottom catchlight on recessed wells & sculpted pills
        if (style == Style.RECESSED_WELL || style == Style.SCULPTED_PILL || style == Style.FROSTED_PILL) {
            val inset = strokePx + 0.9f * density
            val innerR = (radius - inset).coerceAtLeast(2f * density)
            val padX = (innerR * 0.55f).coerceAtLeast(4f * density)
            if (b.right - padX > b.left + padX) {
                // Dark upper-edge recessed cavity shadow
                recessShadowPaint.strokeWidth = 1.4f * density
                recessShadowPaint.color = 0x8202080A.toInt()
                canvas.drawLine(b.left + padX, b.top + inset, b.right - padX, b.top + inset, recessShadowPaint)
                // Soft lower-edge glass bounce catchlight
                sheenPaint.strokeWidth = 0.85f * density
                sheenPaint.color = if (style == Style.FROSTED_PILL) 0x38FCE4A6 else 0x344EDCE6
                canvas.drawLine(b.left + padX, b.bottom - inset, b.right - padX, b.bottom - inset, sheenPaint)
            }
        }

        // Upper specular ridge sheen (315° key light)
        if (style != Style.INACTIVE_CHIP && style != Style.RECESSED_WELL) {
            val inset = strokePx + 0.8f * density
            sheenPaint.strokeWidth = 0.95f * density
            sheenPaint.color = when (style) {
                Style.ACTIVE_GLOW_PILL -> 0x7FFCE4A6
                Style.FROSTED_CARD -> 0x4CFCE4A6
                Style.FROSTED_PILL -> 0x3EFCE4A6
                else -> 0x58FCE4A6
            }
            val padX = (radius * 0.62f).coerceAtLeast(6f * density)
            if (b.right - padX > b.left + padX) {
                canvas.drawLine(b.left + padX, b.top + inset, b.right - padX, b.top + inset, sheenPaint)
            }
        }

        // Outer 3D metallic brass housing
        outerBorderPaint.strokeWidth = strokePx
        canvas.drawRoundRect(boundsF, radius, radius, outerBorderPaint)

        // API 33+ AGSL anisotropic brass sheen / Fresnel glaze overlay
        val agsl = when (style) {
            Style.ENAMEL_CONTAINER, Style.SCULPTED_PILL, Style.ACTIVE_GLOW_PILL ->
                AtelierShaders.createBrassSheenShader(w, h)
            Style.FROSTED_CARD ->
                AtelierShaders.createFrostedGlassRimShader(w, h, radius)
            else -> null
        }
        if (agsl != null) {
            agslOverlayPaint.shader = agsl
            agslOverlayPaint.strokeWidth = strokePx * 1.4f
            canvas.drawRoundRect(boundsF, radius, radius, agslOverlayPaint)
        }

        // Secondary dark occlusion groove + inner brass/teal bevel + ornate scrollwork & diamond finials
        when (style) {
            Style.ENAMEL_CONTAINER -> {
                val grooveInset = strokePx + 1.0f * density
                innerF.set(b.left + grooveInset, b.top + grooveInset, b.right - grooveInset, b.bottom - grooveInset)
                val grooveR = (radius - grooveInset).coerceAtLeast(2f * density)
                recessShadowPaint.strokeWidth = 0.9f * density
                recessShadowPaint.color = 0x7A040A0D
                canvas.drawRoundRect(innerF, grooveR, grooveR, recessShadowPaint)

                if (isOrnate) {
                    val innerInset = strokePx + 2.5f * density
                    innerF.set(b.left + innerInset, b.top + innerInset, b.right - innerInset, b.bottom - innerInset)
                    val innerR = (radius - innerInset).coerceAtLeast(2f * density)
                    innerBorderPaint.strokeWidth = 0.9f * density
                    innerBorderPaint.color = 0x7AC9923B
                    canvas.drawRoundRect(innerF, innerR, innerR, innerBorderPaint)

                    // Subtle filigree scrollwork arcs tucked cleanly inside corners without colliding with content
                    drawCornerFiligree(canvas, b, strokePx + 2.2f * density)

                    val stud = 3.2f * density
                    if (w >= 80 * density && h >= 40 * density) {
                        drawFacetedDiamond(canvas, (b.left + b.right) * 0.5f, b.top + strokePx * 0.7f, stud)
                        drawFacetedDiamond(canvas, (b.left + b.right) * 0.5f, b.bottom - strokePx * 0.7f, stud)
                    }
                    if (h >= 96 * density && w >= 44 * density) {
                        drawFacetedDiamond(canvas, b.left + strokePx * 0.7f, (b.top + b.bottom) * 0.5f, stud)
                        drawFacetedDiamond(canvas, b.right - strokePx * 0.7f, (b.top + b.bottom) * 0.5f, stud)
                    }
                } else {
                    // Compact phone step-down: crisp slim 3D corner micro-studs only
                    val stud = 1.8f * density
                    val off = (radius * 0.38f).coerceAtLeast(3.5f * density)
                    drawFacetedDiamond(canvas, b.left + off, b.top + off, stud)
                    drawFacetedDiamond(canvas, b.right - off, b.top + off, stud)
                }
            }
            Style.SCULPTED_PILL -> {
                val inset = strokePx + 1.4f * density
                innerF.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
                innerBorderPaint.strokeWidth = 0.85f * density
                innerBorderPaint.color = 0x5EC9923B
                canvas.drawRoundRect(innerF, (radius - inset).coerceAtLeast(2f * density), (radius - inset).coerceAtLeast(2f * density), innerBorderPaint)

                if (w >= 48 * density && h >= 28 * density) {
                    val stud = if (isOrnate) 2.9f * density else 2.1f * density
                    drawFacetedDiamond(canvas, (b.left + b.right) * 0.5f, b.top + strokePx * 0.65f, stud)
                    drawFacetedDiamond(canvas, (b.left + b.right) * 0.5f, b.bottom - strokePx * 0.65f, stud)
                }
            }
            Style.FROSTED_CARD -> {
                val inset = strokePx + 1.5f * density
                innerF.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
                innerBorderPaint.strokeWidth = 0.75f * density
                innerBorderPaint.color = 0x2AF3E7D2
                canvas.drawRoundRect(innerF, (radius - inset).coerceAtLeast(2f * density), (radius - inset).coerceAtLeast(2f * density), innerBorderPaint)
            }
            else -> Unit
        }
    }

    private fun drawCornerFiligree(canvas: Canvas, b: Rect, off: Float) {
        val len = (minOf(b.width(), b.height()) * 0.14f).coerceIn(7f * density, 14f * density)
        if (b.width() < 70 * density || b.height() < 40 * density) return
        filigreePaint.strokeWidth = 1.0f * density
        filigreePaint.color = 0xB8D9A441.toInt()

        // Top-left scrollwork flourish
        scrollPath.rewind()
        scrollPath.moveTo(b.left + off, b.top + off + len)
        scrollPath.quadTo(b.left + off, b.top + off, b.left + off + len, b.top + off)
        // Top-right scrollwork flourish
        scrollPath.moveTo(b.right - off - len, b.top + off)
        scrollPath.quadTo(b.right - off, b.top + off, b.right - off, b.top + off + len)
        // Bottom-left scrollwork flourish
        scrollPath.moveTo(b.left + off, b.bottom - off - len)
        scrollPath.quadTo(b.left + off, b.bottom - off, b.left + off + len, b.bottom - off)
        // Bottom-right scrollwork flourish
        scrollPath.moveTo(b.right - off - len, b.bottom - off)
        scrollPath.quadTo(b.right - off, b.bottom - off, b.right - off, b.bottom - off - len)
        canvas.drawPath(scrollPath, filigreePaint)
    }

    /** Four-facet 3D diamond stud obeying the 315° upper-left light source. */
    private fun drawFacetedDiamond(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        // Upper-left bright champagne facet
        ornamentPaint.color = 0xFFFCE4A6.toInt()
        facetPath.rewind()
        facetPath.moveTo(cx, cy - r)
        facetPath.lineTo(cx, cy)
        facetPath.lineTo(cx - r, cy)
        facetPath.close()
        canvas.drawPath(facetPath, ornamentPaint)

        // Upper-right & lower-left antique gold mid facets
        ornamentPaint.color = 0xFFD9A441.toInt()
        facetPath.rewind()
        facetPath.moveTo(cx, cy - r)
        facetPath.lineTo(cx + r, cy)
        facetPath.lineTo(cx, cy)
        facetPath.close()
        canvas.drawPath(facetPath, ornamentPaint)

        facetPath.rewind()
        facetPath.moveTo(cx - r, cy)
        facetPath.lineTo(cx, cy)
        facetPath.lineTo(cx, cy + r)
        facetPath.close()
        canvas.drawPath(facetPath, ornamentPaint)

        // Lower-right deep burnished bronze shadow facet
        ornamentPaint.color = 0xFF6B4218.toInt()
        facetPath.rewind()
        facetPath.moveTo(cx + r, cy)
        facetPath.lineTo(cx, cy + r)
        facetPath.lineTo(cx, cy)
        facetPath.close()
        canvas.drawPath(facetPath, ornamentPaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        innerGlowPaint.alpha = alpha
        agslOverlayPaint.alpha = alpha
        outerBorderPaint.alpha = alpha
        innerBorderPaint.alpha = alpha
        recessShadowPaint.alpha = alpha
        sheenPaint.alpha = alpha
        filigreePaint.alpha = alpha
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
