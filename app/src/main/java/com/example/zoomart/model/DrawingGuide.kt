package com.example.zoomart.model

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Interactive drawing guides & assists (Sketchbook Tablet / Pro parity). */
enum class GuideMode(val displayName: String) {
    NONE("Off"),
    STRAIGHT_RULER("Straight Ruler"),
    ELLIPSE_GUIDE("Ellipse Guide"),
    FRENCH_CURVE("French Curve"),
    PERSPECTIVE_GRID("Perspective Grid");
}

/**
 * Screen-space interactive guide geometry & stroke constraint projection.
 * Coordinates are kept in unrotated canvas screen space so strokes automatically
 * inherit infinite-zoom world-space conversion when passed to [DrawingViewModel].
 */
class DrawingGuideState {
    var mode: GuideMode = GuideMode.NONE
    var centerX: Float = 540f
    var centerY: Float = 540f
    var angleDeg: Float = 0f
    var radiusX: Float = 240f
    var radiusY: Float = 140f
    var perspectiveHorizonY: Float = 480f
    var perspectiveSpreadX: Float = 420f
    var frenchCurveVariant: Int = 0 // 0 = classic scroll, 1 = sweeping arch, 2 = S-curve
    var initialized: Boolean = false

    // Locked perspective ray chosen at stroke start (vpX, vpY, dirX, dirY)
    private var activeRayOriginX: Float = 0f
    private var activeRayOriginY: Float = 0f
    private var activeRayDirX: Float = 1f
    private var activeRayDirY: Float = 0f
    private var hasActivePerspectiveRay: Boolean = false

    fun ensureInitialized(viewW: Float, viewH: Float) {
        if (initialized || viewW <= 0f || viewH <= 0f) return
        centerX = viewW * 0.5f
        centerY = viewH * 0.5f
        radiusX = minOf(viewW, viewH) * 0.28f
        radiusY = radiusX * 0.6f
        perspectiveHorizonY = viewH * 0.45f
        perspectiveSpreadX = viewW * 0.38f
        initialized = true
    }

    fun resetPerspectiveStroke() {
        hasActivePerspectiveRay = false
    }

    /**
     * Projects an incoming screen point onto the active guide.
     * When [isStrokeStart] is true for perspective mode, the stroke direction locks
     * to vertical or the nearest vanishing point once the pen moves.
     */
    fun constrainScreenPoint(
        x: Float,
        y: Float,
        startX: Float,
        startY: Float,
        isStrokeStart: Boolean,
    ): Pair<Float, Float> {
        return when (mode) {
            GuideMode.NONE -> x to y
            GuideMode.STRAIGHT_RULER -> projectOntoLine(x, y, centerX, centerY, angleDeg)
            GuideMode.ELLIPSE_GUIDE -> projectOntoEllipse(x, y)
            GuideMode.FRENCH_CURVE -> projectOntoFrenchCurve(x, y)
            GuideMode.PERSPECTIVE_GRID -> projectOntoPerspective(x, y, startX, startY, isStrokeStart)
        }
    }

    private fun projectOntoLine(x: Float, y: Float, ox: Float, oy: Float, deg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(deg.toDouble())
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        val t = (x - ox) * dx + (y - oy) * dy
        return (ox + dx * t) to (oy + dy * t)
    }

    private fun projectOntoEllipse(x: Float, y: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angleDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val rx = radiusX.coerceAtLeast(16f)
        val ry = radiusY.coerceAtLeast(16f)
        // Transform point into ellipse local frame
        val lx = (x - centerX) * c + (y - centerY) * s
        val ly = -(x - centerX) * s + (y - centerY) * c
        val theta = atan2(ly / ry, lx / rx)
        val ex = rx * cos(theta)
        val ey = ry * sin(theta)
        // Transform back to screen frame
        val sx = centerX + ex * c - ey * s
        val sy = centerY + ex * s + ey * c
        return sx to sy
    }

    /** Samples the active French Curve cubic Bezier (64 segments) in screen space. */
    fun frenchCurvePoints(samples: Int = 64): List<Pair<Float, Float>> {
        val scale = radiusX.coerceAtLeast(100f)
        val (p0, p1, p2, p3) = when (frenchCurveVariant % 3) {
            1 -> arrayOf(
                -scale to scale * 0.45f,
                -scale * 0.45f to -scale * 0.95f,
                scale * 0.45f to -scale * 0.95f,
                scale to scale * 0.45f,
            )
            2 -> arrayOf(
                -scale to scale * 0.55f,
                -scale * 0.25f to -scale * 0.95f,
                scale * 0.25f to scale * 0.95f,
                scale to -scale * 0.55f,
            )
            else -> arrayOf(
                -scale to scale * 0.5f,
                -scale * 0.85f to -scale * 0.9f,
                scale * 0.55f to -scale * 0.55f,
                scale to scale * 0.1f,
            )
        }
        val rad = Math.toRadians(angleDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val out = ArrayList<Pair<Float, Float>>(samples + 1)
        for (i in 0..samples) {
            val t = i.toFloat() / samples.toFloat()
            val inv = 1f - t
            val lx = inv * inv * inv * p0.first +
                3f * inv * inv * t * p1.first +
                3f * inv * t * t * p2.first +
                t * t * t * p3.first
            val ly = inv * inv * inv * p0.second +
                3f * inv * inv * t * p1.second +
                3f * inv * t * t * p2.second +
                t * t * t * p3.second
            out.add((centerX + lx * c - ly * s) to (centerY + lx * s + ly * c))
        }
        return out
    }

    private fun projectOntoFrenchCurve(x: Float, y: Float): Pair<Float, Float> {
        val pts = frenchCurvePoints(72)
        var bestX = x
        var bestY = y
        var bestDistSq = Float.MAX_VALUE
        for (i in 0 until pts.lastIndex) {
            val (ax, ay) = pts[i]
            val (bx, by) = pts[i + 1]
            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq < 1e-6f) 0f else (((x - ax) * dx + (y - ay) * dy) / lenSq).coerceIn(0f, 1f)
            val px = ax + dx * t
            val py = ay + dy * t
            val dSq = (x - px) * (x - px) + (y - py) * (y - py)
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestX = px
                bestY = py
            }
        }
        return bestX to bestY
    }

    fun leftVanishingPoint(): Pair<Float, Float> =
        (centerX - perspectiveSpreadX) to perspectiveHorizonY

    fun rightVanishingPoint(): Pair<Float, Float> =
        (centerX + perspectiveSpreadX) to perspectiveHorizonY

    private fun projectOntoPerspective(
        x: Float,
        y: Float,
        startX: Float,
        startY: Float,
        isStrokeStart: Boolean,
    ): Pair<Float, Float> {
        if (isStrokeStart) {
            hasActivePerspectiveRay = false
            activeRayOriginX = x
            activeRayOriginY = y
            return x to y
        }
        val moveDx = x - startX
        val moveDy = y - startY
        val moveLen = hypot(moveDx, moveDy)
        if (!hasActivePerspectiveRay) {
            if (moveLen < 10f) return x to y
            val mx = moveDx / moveLen
            val my = moveDy / moveLen

            // 3 candidate axes: vertical, ray to Left VP, ray to Right VP
            val (lvx, lvy) = leftVanishingPoint()
            val (rvx, rvy) = rightVanishingPoint()
            val candidates = ArrayList<Pair<Float, Float>>(3)
            candidates.add(0f to 1f)
            val lLen = hypot(lvx - startX, lvy - startY)
            if (lLen > 1f) candidates.add(((lvx - startX) / lLen) to ((lvy - startY) / lLen))
            val rLen = hypot(rvx - startX, rvy - startY)
            if (rLen > 1f) candidates.add(((rvx - startX) / rLen) to ((rvy - startY) / rLen))

            var bestDot = -1f
            var bestDir = 0f to 1f
            for (dir in candidates) {
                val dot = kotlin.math.abs(mx * dir.first + my * dir.second)
                if (dot > bestDot) {
                    bestDot = dot
                    bestDir = dir
                }
            }
            activeRayOriginX = startX
            activeRayOriginY = startY
            activeRayDirX = bestDir.first
            activeRayDirY = bestDir.second
            hasActivePerspectiveRay = true
        }
        val t = (x - activeRayOriginX) * activeRayDirX + (y - activeRayOriginY) * activeRayDirY
        return (activeRayOriginX + activeRayDirX * t) to (activeRayOriginY + activeRayDirY * t)
    }

    /** Nudges guide center (for on-canvas guide handle drags). */
    fun offsetBy(dx: Float, dy: Float) {
        centerX += dx
        centerY += dy
        perspectiveHorizonY += dy
    }

    fun rotateBy(deltaDeg: Float) {
        angleDeg = ((angleDeg + deltaDeg) % 360f + 360f) % 360f
    }

    companion object {
        const val HANDLE_RADIUS_DP = 16f
    }
}
