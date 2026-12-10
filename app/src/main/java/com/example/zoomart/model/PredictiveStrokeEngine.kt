package com.example.zoomart.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Sketchbook-style Predictive Stroke engine (Levels 1-5):
 * - Progressive multi-pass Chaikin / moving-average smoothing without mutating
 *   raw input points during live drawing.
 * - On stroke lift (levels >= 2), detects straight lines, circles, ellipses,
 *   and circular arcs within level-scaled tolerances and snaps cleanly in
 *   level-local coordinates (preserving infinite-zoom precision).
 */
object PredictiveStrokeEngine {

    enum class RecognizedShape { FREEHAND, LINE, CIRCLE, ELLIPSE, ARC }

    data class Result(
        val points: List<StrokePoint>,
        val recognized: RecognizedShape,
    )

    /** Live non-destructive smoothing for preview rendering. */
    fun smoothPreview(points: List<StrokePoint>, level: Int): List<StrokePoint> {
        val clamped = level.coerceIn(0, 5)
        if (clamped == 0 || points.size < 3) return points
        val passes = when (clamped) {
            1 -> 1
            2 -> 2
            3 -> 2
            4 -> 3
            else -> 4
        }
        return laplacianSmooth(points, passes, weight = 0.25f + clamped * 0.06f)
    }

    /** Finalizes a stroke on pen-up: recognizes geometry (level >= 2) or smooths curves. */
    fun finalizeStroke(points: List<StrokePoint>, level: Int): Result {
        val clamped = level.coerceIn(0, 5)
        if (clamped == 0 || points.size < 4) return Result(points, RecognizedShape.FREEHAND)

        // Attempt straight-line detection first
        if (clamped >= 2) {
            tryFitLine(points, clamped)?.let { return Result(it, RecognizedShape.LINE) }
            tryFitEllipseOrCircle(points, clamped)?.let { return it }
            if (clamped >= 3) {
                tryFitArc(points, clamped)?.let { return Result(it, RecognizedShape.ARC) }
            }
        }

        val smoothed = laplacianSmooth(points, passes = clamped + 1, weight = 0.30f + clamped * 0.05f)
        return Result(smoothed, RecognizedShape.FREEHAND)
    }

    private fun laplacianSmooth(pts: List<StrokePoint>, passes: Int, weight: Float): List<StrokePoint> {
        var cur = pts
        val w = weight.coerceIn(0.05f, 0.65f)
        repeat(passes) {
            if (cur.size < 3) return cur
            val next = ArrayList<StrokePoint>(cur.size)
            next.add(cur.first())
            for (i in 1 until cur.lastIndex) {
                val prev = cur[i - 1]
                val p = cur[i]
                val nxt = cur[i + 1]
                val mx = 0.5f * (prev.x + nxt.x)
                val my = 0.5f * (prev.y + nxt.y)
                val mp = 0.5f * (prev.pressure01 + nxt.pressure01)
                next.add(
                    p.copy(
                        x = p.x + (mx - p.x) * w,
                        y = p.y + (my - p.y) * w,
                        pressure01 = p.pressure01 + (mp - p.pressure01) * (w * 0.5f),
                    )
                )
            }
            next.add(cur.last())
            cur = next
        }
        return cur
    }

    private fun tryFitLine(pts: List<StrokePoint>, level: Int): List<StrokePoint>? {
        val a = pts.first()
        val b = pts.last()
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len < 1e-3f) return null

        // Total arc length must be close to chord length (not a loop or zigzag)
        var pathLen = 0f
        for (i in 1 until pts.size) {
            pathLen += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        if (pathLen > len * (1.06f + level * 0.025f)) return null

        val maxAllowedDev = len * (0.025f + level * 0.012f)
        var maxDev = 0f
        for (p in pts) {
            val cross = abs((p.x - a.x) * dy - (p.y - a.y) * dx) / len
            if (cross > maxDev) maxDev = cross
        }
        if (maxDev > maxAllowedDev) return null

        val count = maxOf(8, minOf(32, pts.size))
        val out = ArrayList<StrokePoint>(count)
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1).toFloat()
            val src = pts[((t * pts.lastIndex).toInt()).coerceIn(0, pts.lastIndex)]
            out.add(src.copy(x = a.x + dx * t, y = a.y + dy * t))
        }
        return out
    }

    private fun tryFitEllipseOrCircle(pts: List<StrokePoint>, level: Int): Result? {
        if (pts.size < 10) return null
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (p in pts) {
            if (p.x < minX) minX = p.x; if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y; if (p.y > maxY) maxY = p.y
        }
        val rx = (maxX - minX) * 0.5f
        val ry = (maxY - minY) * 0.5f
        val avgR = 0.5f * (rx + ry)
        if (rx < 1e-3f || ry < 1e-3f || avgR < 1e-3f) return null

        // Endpoints must nearly close the loop
        val closeDist = hypot(pts.last().x - pts.first().x, pts.last().y - pts.first().y)
        if (closeDist > avgR * (0.45f + level * 0.07f)) return null

        val cx = 0.5f * (minX + maxX)
        val cy = 0.5f * (minY + maxY)

        // Check normalized radial residual against ellipse (x-cx)^2/rx^2 + (y-cy)^2/ry^2 = 1
        var sumErr = 0f
        var maxErr = 0f
        var angleSweep = 0f
        var prevAng = atan2((pts[0].y - cy) / ry, (pts[0].x - cx) / rx)
        for (i in pts.indices) {
            val nx = (pts[i].x - cx) / rx
            val ny = (pts[i].y - cy) / ry
            val r = hypot(nx, ny)
            val err = abs(r - 1f)
            sumErr += err
            if (err > maxErr) maxErr = err
            if (i > 0) {
                val ang = atan2(ny, nx)
                var d = ang - prevAng
                while (d > PI) d -= (2.0 * PI).toFloat()
                while (d < -PI) d += (2.0 * PI).toFloat()
                angleSweep += d
                prevAng = ang
            }
        }
        val meanErr = sumErr / pts.size
        val tolMean = 0.08f + level * 0.025f
        val tolMax = 0.22f + level * 0.045f
        if (meanErr > tolMean || maxErr > tolMax) return null
        if (abs(angleSweep) < (PI * 1.45).toFloat()) return null

        val isCircle = abs(rx - ry) / maxOf(rx, ry) < (0.12f + level * 0.025f)
        val finalRx = if (isCircle) avgR else rx
        val finalRy = if (isCircle) avgR else ry
        val startAngle = atan2((pts[0].y - cy) / ry, (pts[0].x - cx) / rx)
        val dir = if (angleSweep >= 0f) 1f else -1f
        val samples = 64
        val avgPressure = pts.map { it.pressure01 }.average().toFloat().coerceIn(0.05f, 1f)
        val out = ArrayList<StrokePoint>(samples + 1)
        for (i in 0..samples) {
            val theta = startAngle + dir * (2.0 * PI * i / samples).toFloat()
            out.add(
                StrokePoint(
                    x = cx + finalRx * cos(theta),
                    y = cy + finalRy * sin(theta),
                    pressure01 = avgPressure,
                )
            )
        }
        return Result(out, if (isCircle) RecognizedShape.CIRCLE else RecognizedShape.ELLIPSE)
    }

    private fun tryFitArc(pts: List<StrokePoint>, level: Int): List<StrokePoint>? {
        if (pts.size < 8) return null
        val p1 = pts.first()
        val p2 = pts[pts.size / 2]
        val p3 = pts.last()

        // Circumcircle of (p1, p2, p3)
        val d = 2f * (p1.x * (p2.y - p3.y) + p2.x * (p3.y - p1.y) + p3.x * (p1.y - p2.y))
        if (abs(d) < 1e-4f) return null
        val p1Sq = p1.x * p1.x + p1.y * p1.y
        val p2Sq = p2.x * p2.x + p2.y * p2.y
        val p3Sq = p3.x * p3.x + p3.y * p3.y
        val cx = (p1Sq * (p2.y - p3.y) + p2Sq * (p3.y - p1.y) + p3Sq * (p1.y - p2.y)) / d
        val cy = (p1Sq * (p3.x - p2.x) + p2Sq * (p1.x - p3.x) + p3Sq * (p2.x - p1.x)) / d
        val radius = hypot(p1.x - cx, p1.y - cy)
        val chord = hypot(p3.x - p1.x, p3.y - p1.y)
        if (!radius.isFinite() || radius < chord * 0.45f || radius > chord * 6f) return null

        var sumErr = 0f
        var maxErr = 0f
        for (p in pts) {
            val err = abs(hypot(p.x - cx, p.y - cy) - radius) / radius
            sumErr += err
            if (err > maxErr) maxErr = err
        }
        val meanErr = sumErr / pts.size
        if (meanErr > 0.045f + level * 0.012f || maxErr > 0.14f + level * 0.025f) return null

        val a1 = atan2(p1.y - cy, p1.x - cx)
        val a2 = atan2(p2.y - cy, p2.x - cx)
        val a3 = atan2(p3.y - cy, p3.x - cx)
        fun normDelta(from: Float, to: Float): Float {
            var delta = to - from
            while (delta > PI) delta -= (2.0 * PI).toFloat()
            while (delta < -PI) delta += (2.0 * PI).toFloat()
            return delta
        }
        val d12 = normDelta(a1, a2)
        val d23 = normDelta(a2, a3)
        if (d12 * d23 <= 0f) return null // inflection, not a single arc
        val totalSweep = d12 + d23
        if (abs(totalSweep) < 0.35f || abs(totalSweep) > (PI * 1.65).toFloat()) return null

        val count = maxOf(16, minOf(48, pts.size))
        val out = ArrayList<StrokePoint>(count)
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1).toFloat()
            val ang = a1 + totalSweep * t
            val src = pts[((t * pts.lastIndex).toInt()).coerceIn(0, pts.lastIndex)]
            out.add(src.copy(x = cx + radius * cos(ang), y = cy + radius * sin(ang)))
        }
        return out
    }
}
