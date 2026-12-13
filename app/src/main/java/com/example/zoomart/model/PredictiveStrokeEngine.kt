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
 * - Progressive multi-pass smoothing without mutating raw input points during live drawing.
 * - On stroke lift (levels >= 2), detects straight lines, circular arcs, circles,
 *   ellipses, triangles, rectangles/squares, regular N-gons, and 5-point stars
 *   within level-scaled tolerances in level-local coordinates.
 * - Sharp corners and concave star spikes are preserved at all sensitivity levels
 *   (including level 5) rather than collapsing into circles or ovals.
 */
object PredictiveStrokeEngine {

    enum class RecognizedShape {
        FREEHAND, LINE, CIRCLE, ELLIPSE, ARC, TRIANGLE, RECTANGLE, POLYGON, STAR
    }

    data class Result(
        val points: List<StrokePoint>,
        val recognized: RecognizedShape,
    )

    private data class Candidate(
        val shape: RecognizedShape,
        val meanErr: Float,
        val points: List<StrokePoint>,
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

        if (clamped >= 2) {
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            var pathLen = 0f
            for (i in points.indices) {
                val p = points[i]
                if (p.x < minX) minX = p.x; if (p.x > maxX) maxX = p.x
                if (p.y < minY) minY = p.y; if (p.y > maxY) maxY = p.y
                if (i > 0) {
                    pathLen += hypot(p.x - points[i - 1].x, p.y - points[i - 1].y)
                }
            }
            val diag = hypot(maxX - minX, maxY - minY)
            if (diag >= 1e-3f) {
                tryFitLine(points, clamped)?.let { return Result(it, RecognizedShape.LINE) }

                val closeDist = hypot(points.last().x - points.first().x, points.last().y - points.first().y)
                val isClosed = points.size >= 10 &&
                    closeDist <= maxOf(diag * (0.24f + clamped * 0.03f), pathLen * 0.14f) &&
                    pathLen > diag * 1.55f

                if (isClosed) {
                    classifyClosedShape(points, clamped, diag)?.let { return it }
                } else {
                    tryFitArc(points, clamped, diag)?.let { return Result(it, RecognizedShape.ARC) }
                }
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

    private fun tryFitArc(pts: List<StrokePoint>, level: Int, diag: Float): List<StrokePoint>? {
        if (pts.size < 8) return null

        // Reject sharp open corners (e.g. L/V shapes or zigzags) so they do not masquerade as arcs.
        val openSampled = resampleOpen(pts, 16)
        if (openSampled.size >= 5) {
            var maxTurnDeg = 0f
            for (i in 1 until openSampled.lastIndex) {
                val t = turningAngleDeg(openSampled[i - 1], openSampled[i], openSampled[i + 1])
                if (t > maxTurnDeg) maxTurnDeg = t
            }
            if (maxTurnDeg > 55f) return null
        }

        val p1 = pts.first()
        val p2 = pts[pts.size / 2]
        val p3 = pts.last()

        val d = 2f * (p1.x * (p2.y - p3.y) + p2.x * (p3.y - p1.y) + p3.x * (p1.y - p2.y))
        if (abs(d) < 1e-4f) return null
        val p1Sq = p1.x * p1.x + p1.y * p1.y
        val p2Sq = p2.x * p2.x + p2.y * p2.y
        val p3Sq = p3.x * p3.x + p3.y * p3.y
        val cx = (p1Sq * (p2.y - p3.y) + p2Sq * (p3.y - p1.y) + p3Sq * (p1.y - p2.y)) / d
        val cy = (p1Sq * (p3.x - p2.x) + p2Sq * (p1.x - p3.x) + p3Sq * (p2.x - p1.x)) / d
        val radius = hypot(p1.x - cx, p1.y - cy)
        val chord = hypot(p3.x - p1.x, p3.y - p1.y)
        if (!radius.isFinite() || radius < chord * 0.45f || radius > chord * 6f || radius < diag * 0.2f) return null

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
        val d12 = normAngleDelta(a1, a2)
        val d23 = normAngleDelta(a2, a3)
        if (d12 * d23 <= 0f) return null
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

    private fun classifyClosedShape(rawPts: List<StrokePoint>, level: Int, diag: Float): Result? {
        val closedRaw = ArrayList<StrokePoint>(rawPts.size + 1)
        closedRaw.addAll(rawPts)
        if (hypot(rawPts.last().x - rawPts.first().x, rawPts.last().y - rawPts.first().y) > 1e-3f) {
            closedRaw.add(rawPts.first())
        }
        val loop = resampleOpen(closedRaw, 97).dropLast(1) // 96 uniform samples around closed loop
        if (loop.size < 24) return null

        var cx = 0f; var cy = 0f
        for (p in loop) { cx += p.x; cy += p.y }
        cx /= loop.size
        cy /= loop.size

        var avgR = 0f
        var angleSweep = 0f
        var prevAng = atan2(loop[0].y - cy, loop[0].x - cx)
        for (i in loop.indices) {
            val dx = loop[i].x - cx
            val dy = loop[i].y - cy
            avgR += hypot(dx, dy)
            if (i > 0) {
                val ang = atan2(dy, dx)
                angleSweep += normAngleDelta(prevAng, ang)
                prevAng = ang
            }
        }
        angleSweep += normAngleDelta(prevAng, atan2(loop[0].y - cy, loop[0].x - cx))
        avgR /= loop.size
        if (avgR < 1e-3f) return null

        val avgPressure = rawPts.map { it.pressure01 }.average().toFloat().coerceIn(0.05f, 1f)
        val dir = if (angleSweep >= 0f) 1f else -1f

        // 1. Self-intersecting 1-stroke 5-point pentagram star (~4*PI sweep)
        if (abs(angleSweep) in (PI * 3.1).toFloat()..(PI * 4.9).toFloat()) {
            tryFitPentagramStar(closedRaw, level, diag, avgR, avgPressure)?.let {
                return Result(it.points, it.shape)
            }
            return null
        }

        // Single-loop closed shapes must sweep ~2*PI radians
        if (abs(angleSweep) !in (PI * 1.45).toFloat()..(PI * 2.55).toFloat()) {
            return null
        }

        // 2. 5-point outline star (alternating 5 outer peaks and 5 inner valleys)
        val starCandidate = tryFitOutlineStar(loop, level, cx, cy, avgR, dir, avgPressure)
        if (starCandidate != null) {
            return Result(starCandidate.points, RecognizedShape.STAR)
        }

        // 3. Ellipse / Circle candidate (computed up front so polygon arbitration can compare)
        val ellipseCandidate = tryFitEllipseOrCircle(loop, rawPts, level, cx, cy, angleSweep, avgPressure)

        // 4. Convex polygon candidate (Triangle, Rectangle/Square, Pentagon/Hexagon)
        val polyCandidate = tryFitPolygon(
            loop = loop,
            level = level,
            diag = diag,
            cx = cx,
            cy = cy,
            avgR = avgR,
            dir = dir,
            avgPressure = avgPressure,
            ellipseMeanErr = ellipseCandidate?.meanErr,
        )

        if (polyCandidate != null) {
            if (ellipseCandidate == null) {
                return Result(polyCandidate.points, polyCandidate.shape)
            }
            val preferPolygon = when (polyCandidate.shape) {
                RecognizedShape.TRIANGLE, RecognizedShape.RECTANGLE ->
                    polyCandidate.meanErr <= ellipseCandidate.meanErr * 1.15f
                RecognizedShape.POLYGON ->
                    polyCandidate.meanErr < ellipseCandidate.meanErr * 0.78f
                else -> false
            }
            if (preferPolygon) {
                return Result(polyCandidate.points, polyCandidate.shape)
            }
        }

        return ellipseCandidate?.let { Result(it.points, it.shape) }
    }

    private fun tryFitPentagramStar(
        closedRaw: List<StrokePoint>,
        level: Int,
        diag: Float,
        avgR: Float,
        avgPressure: Float,
    ): Candidate? {
        val eps = diag * (0.045f + (level - 2).coerceAtLeast(0) * 0.008f)
        val simplified = rdpOpen(closedRaw, eps).toMutableList()
        if (simplified.size >= 2 &&
            hypot(simplified.first().x - simplified.last().x, simplified.first().y - simplified.last().y) < diag * 0.16f
        ) {
            simplified.removeAt(simplified.lastIndex)
        }
        val verts = pruneClosedVertices(simplified, minTurnDeg = 30f, minEdgeLen = diag * 0.14f)
        if (verts.size != 5) return null

        // Each pentagram corner should be an acute reversal (~144° exterior turn) and edges long
        for (i in verts.indices) {
            val prev = verts[(i + 4) % 5]
            val cur = verts[i]
            val next = verts[(i + 1) % 5]
            val turn = turningAngleDeg(prev, cur, next)
            if (turn < 105f || turn > 172f) return null
            if (hypot(next.x - cur.x, next.y - cur.y) < diag * 0.38f) return null
        }

        val err = meanClosedPolylineError(closedRaw, verts) / avgR
        if (err > 0.085f + level * 0.012f) return null

        // Snap into a crisp 5-point pentagram fitted to the 5 vertices' center and radii
        var vx = 0f; var vy = 0f
        for (v in verts) { vx += v.x; vy += v.y }
        vx /= 5f; vy /= 5f
        var outerR = 0f
        for (v in verts) outerR += hypot(v.x - vx, v.y - vy)
        outerR /= 5f
        val startAng = atan2(verts[0].y - vy, verts[0].x - vx)
        val a1 = atan2(verts[1].y - vy, verts[1].x - vx)
        val stepSign = if (normAngleDelta(startAng, a1) >= 0f) 1f else -1f
        val snappedVerts = ArrayList<StrokePoint>(5)
        for (k in 0 until 5) {
            val ang = startAng + stepSign * (k * 4.0 * PI / 5.0).toFloat()
            snappedVerts.add(StrokePoint(vx + outerR * cos(ang), vy + outerR * sin(ang), avgPressure))
        }
        val snappedErr = meanClosedPolylineError(closedRaw, snappedVerts) / avgR
        val finalVerts = if (snappedErr <= err * 1.45f) snappedVerts else verts.map { it.copy(pressure01 = avgPressure) }
        return Candidate(RecognizedShape.STAR, minOf(err, snappedErr), densifyClosedPolygon(finalVerts, 12, avgPressure))
    }

    private fun tryFitOutlineStar(
        loop: List<StrokePoint>,
        level: Int,
        cx: Float,
        cy: Float,
        avgR: Float,
        dir: Float,
        avgPressure: Float,
    ): Candidate? {
        val n = loop.size
        val radii = FloatArray(n) { hypot(loop[it].x - cx, loop[it].y - cy) }
        val smoothR = FloatArray(n) { i ->
            0.25f * radii[(i - 1 + n) % n] + 0.5f * radii[i] + 0.25f * radii[(i + 1) % n]
        }

        val win = 3
        val extrema = ArrayList<Pair<Int, Boolean>>() // index -> isPeak
        for (i in 0 until n) {
            val v = smoothR[i]
            var isPeak = true
            var isValley = true
            for (k in 1..win) {
                val prev = smoothR[(i - k + n) % n]
                val next = smoothR[(i + k) % n]
                if (v < prev || v <= next) isPeak = false
                if (v > prev || v >= next) isValley = false
            }
            if (isPeak) extrema.add(i to true)
            else if (isValley) extrema.add(i to false)
        }

        // Collapse adjacent same-type extrema by keeping the stronger one
        val merged = ArrayList<Pair<Int, Boolean>>()
        for (ex in extrema) {
            if (merged.isEmpty() || merged.last().second != ex.second) {
                merged.add(ex)
            } else {
                val prevIdx = merged.last().first
                val replace = if (ex.second) smoothR[ex.first] > smoothR[prevIdx] else smoothR[ex.first] < smoothR[prevIdx]
                if (replace) merged[merged.lastIndex] = ex
            }
        }
        if (merged.size >= 2 && merged.first().second == merged.last().second) {
            val first = merged.first()
            val last = merged.last()
            val keepLast = if (first.second) smoothR[last.first] > smoothR[first.first] else smoothR[last.first] < smoothR[first.first]
            if (keepLast) merged[0] = last
            merged.removeAt(merged.lastIndex)
        }

        if (merged.size != 10) return null
        val peaks = merged.filter { it.second }.map { it.first }
        val valleys = merged.filter { !it.second }.map { it.first }
        if (peaks.size != 5 || valleys.size != 5) return null

        val meanOuter = peaks.map { radii[it] }.average().toFloat()
        val meanInner = valleys.map { radii[it] }.average().toFloat()
        if (meanOuter < 1e-3f) return null
        val ratio = meanInner / meanOuter
        if (ratio !in 0.22f..0.76f) return null

        // Check every spike has meaningful prominence above its neighboring valleys
        for (idx in merged.indices) {
            if (!merged[idx].second) continue
            val pR = radii[merged[idx].first]
            val vPrev = radii[merged[(idx + 9) % 10].first]
            val vNext = radii[merged[(idx + 1) % 10].first]
            if ((pR - vPrev) / meanOuter < 0.16f || (pR - vNext) / meanOuter < 0.16f) return null
        }

        val detectedVerts = merged.map { loop[it.first] }
        val rawMeanErr = meanClosedPolylineError(loop, detectedVerts) / meanOuter
        val rawMaxErr = maxClosedPolylineError(loop, detectedVerts) / meanOuter
        if (rawMeanErr > 0.065f + level * 0.012f || rawMaxErr > 0.18f + level * 0.025f) return null

        // Compute average phase angle for the 5 outer spikes
        var sumSin = 0.0
        var sumCos = 0.0
        val step2PiOver5 = 2.0 * PI / 5.0
        peaks.forEachIndexed { k, pIdx ->
            val a = atan2((loop[pIdx].y - cy).toDouble(), (loop[pIdx].x - cx).toDouble())
            val expectedOffset = dir.toDouble() * k * step2PiOver5
            val phase = a - expectedOffset
            sumCos += cos(phase)
            sumSin += sin(phase)
        }
        val baseAngle = atan2(sumSin, sumCos).toFloat()

        val snappedVerts = ArrayList<StrokePoint>(10)
        for (k in 0 until 10) {
            val r = if (k % 2 == 0) meanOuter else meanInner
            val ang = baseAngle + dir * (k * PI / 5.0).toFloat()
            snappedVerts.add(StrokePoint(cx + r * cos(ang), cy + r * sin(ang), avgPressure))
        }
        val snappedErr = meanClosedPolylineError(loop, snappedVerts) / meanOuter
        val chosenVerts = if (snappedErr <= 0.085f + level * 0.015f) snappedVerts else detectedVerts
        return Candidate(RecognizedShape.STAR, minOf(rawMeanErr, snappedErr), densifyClosedPolygon(chosenVerts, 6, avgPressure))
    }

    private fun tryFitPolygon(
        loop: List<StrokePoint>,
        level: Int,
        diag: Float,
        cx: Float,
        cy: Float,
        avgR: Float,
        dir: Float,
        avgPressure: Float,
        ellipseMeanErr: Float?,
    ): Candidate? {
        // Anchor loop at the point farthest from the centroid so simplification starts on a corner.
        var anchorIdx = 0
        var bestDist = -1f
        for (i in loop.indices) {
            val d = hypot(loop[i].x - cx, loop[i].y - cy)
            if (d > bestDist) {
                bestDist = d
                anchorIdx = i
            }
        }
        val anchored = ArrayList<StrokePoint>(loop.size + 1)
        for (i in loop.indices) anchored.add(loop[(anchorIdx + i) % loop.size])
        anchored.add(anchored.first())

        val eps = diag * (0.040f + (level - 2).coerceAtLeast(0) * 0.006f)
        val simplified = rdpOpen(anchored, eps).dropLast(1)
        val verts = pruneClosedVertices(simplified, minTurnDeg = 24f, minEdgeLen = diag * 0.10f)
        val k = verts.size
        if (k !in 3..6) return null

        // Consistent winding guarantees a convex polygon (rejects figure-8s and concave scribbles).
        var sign = 0
        for (i in verts.indices) {
            val a = verts[i]
            val b = verts[(i + 1) % k]
            val c = verts[(i + 2) % k]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = if (cross >= 0f) 1 else -1
            if (sign == 0) sign = s else if (sign != s) return null
        }

        val polyMeanErr = meanClosedPolylineError(loop, verts) / avgR
        val polyMaxErr = maxClosedPolylineError(loop, verts) / avgR

        return when (k) {
            3 -> {
                for (i in verts.indices) {
                    val turn = turningAngleDeg(verts[(i + 2) % 3], verts[i], verts[(i + 1) % 3])
                    if (turn < 55f || turn > 168f) return null
                }
                if (polyMeanErr > 0.065f + level * 0.012f || polyMaxErr > 0.16f + level * 0.025f) return null
                Candidate(RecognizedShape.TRIANGLE, polyMeanErr, densifyClosedPolygon(verts, 12, avgPressure))
            }
            4 -> {
                val maxCornerDev = 30f + level * 4f
                for (i in verts.indices) {
                    val turn = turningAngleDeg(verts[(i + 3) % 4], verts[i], verts[(i + 1) % 4])
                    if (abs(turn - 90f) > maxCornerDev) return null
                }
                val snappedRect = fitOrientedRectangle(loop, verts, level, dir, avgPressure) ?: return null
                val rectMeanErr = meanClosedPolylineError(loop, snappedRect) / avgR
                val rectMaxErr = maxClosedPolylineError(loop, snappedRect) / avgR
                if (rectMeanErr > 0.068f + level * 0.012f || rectMaxErr > 0.19f + level * 0.025f) return null
                Candidate(RecognizedShape.RECTANGLE, rectMeanErr, densifyClosedPolygon(snappedRect, 12, avgPressure))
            }
            else -> {
                for (i in verts.indices) {
                    val turn = turningAngleDeg(verts[(i + k - 1) % k], verts[i], verts[(i + 1) % k])
                    if (turn < 25f || turn > 145f) return null
                }
                if (polyMeanErr > 0.048f + level * 0.008f || polyMaxErr > 0.13f + level * 0.020f) return null
                if (ellipseMeanErr != null && polyMeanErr >= ellipseMeanErr * 0.78f) return null
                Candidate(RecognizedShape.POLYGON, polyMeanErr, densifyClosedPolygon(verts, 10, avgPressure))
            }
        }
    }

    private fun fitOrientedRectangle(
        loop: List<StrokePoint>,
        verts: List<StrokePoint>,
        level: Int,
        dir: Float,
        avgPressure: Float,
    ): List<StrokePoint>? {
        // Compute dominant edge orientation mod 90 degrees (4*angle circular mean)
        var sumSin4 = 0.0
        var sumCos4 = 0.0
        for (i in verts.indices) {
            val a = verts[i]
            val b = verts[(i + 1) % 4]
            val dx = (b.x - a.x).toDouble()
            val dy = (b.y - a.y).toDouble()
            val len = hypot(dx, dy)
            val ang = atan2(dy, dx)
            sumCos4 += len * cos(4.0 * ang)
            sumSin4 += len * sin(4.0 * ang)
        }
        var theta = (0.25 * atan2(sumSin4, sumCos4)).toFloat()
        // Snap near-axis-aligned rectangles cleanly to 0 degrees
        val mod90 = ((theta % (PI / 2).toFloat()) + (PI / 2).toFloat()) % (PI / 2).toFloat()
        val distToAxis = minOf(mod90, (PI / 2).toFloat() - mod90)
        if (distToAxis < Math.toRadians(12.0).toFloat()) {
            theta = 0f
        }

        val c = cos(theta)
        val s = sin(theta)
        var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE
        var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
        for (p in loop) {
            val u = p.x * c + p.y * s
            val v = -p.x * s + p.y * c
            if (u < minU) minU = u; if (u > maxU) maxU = u
            if (v < minV) minV = v; if (v > maxV) maxV = v
        }
        var w = maxU - minU
        var h = maxV - minV
        if (w < 1e-3f || h < 1e-3f) return null

        val uc = 0.5f * (minU + maxU)
        val vc = 0.5f * (minV + maxV)
        val squareRatio = abs(w - h) / maxOf(w, h)
        if (squareRatio < 0.14f + (level - 2).coerceAtLeast(0) * 0.015f) {
            val side = 0.5f * (w + h)
            w = side
            h = side
        }
        val hw = 0.5f * w
        val hh = 0.5f * h
        fun toWorld(u: Float, v: Float) = StrokePoint(u * c - v * s, u * s + v * c, avgPressure)
        val ccwCorners = listOf(
            toWorld(uc - hw, vc - hh),
            toWorld(uc + hw, vc - hh),
            toWorld(uc + hw, vc + hh),
            toWorld(uc - hw, vc + hh),
        )
        // Start from the corner nearest to loop[0] and follow the stroke's winding direction
        var bestStart = 0
        var bestD = Float.MAX_VALUE
        for (i in ccwCorners.indices) {
            val d = hypot(ccwCorners[i].x - loop[0].x, ccwCorners[i].y - loop[0].y)
            if (d < bestD) { bestD = d; bestStart = i }
        }
        val step = if (dir >= 0f) 1 else 3
        return (0 until 4).map { idx -> ccwCorners[(bestStart + idx * step) % 4] }
    }

    private fun tryFitEllipseOrCircle(
        loop: List<StrokePoint>,
        rawPts: List<StrokePoint>,
        level: Int,
        cx: Float,
        cy: Float,
        angleSweep: Float,
        avgPressure: Float,
    ): Candidate? {
        // PCA orientation for tilted ellipses; axis-aligned when near-circular
        var cxx = 0.0; var cyy = 0.0; var cxy = 0.0
        for (p in loop) {
            val dx = (p.x - cx).toDouble()
            val dy = (p.y - cy).toDouble()
            cxx += dx * dx; cyy += dy * dy; cxy += dx * dy
        }
        var phi = (0.5 * atan2(2.0 * cxy, cxx - cyy)).toFloat()
        if (abs(phi) < Math.toRadians(12.0).toFloat() || abs(abs(phi) - (PI / 2).toFloat()) < Math.toRadians(12.0).toFloat()) {
            phi = 0f
        }
        val c = cos(phi)
        val s = sin(phi)
        var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE
        var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
        for (p in loop) {
            val u = (p.x - cx) * c + (p.y - cy) * s
            val v = -(p.x - cx) * s + (p.y - cy) * c
            if (u < minU) minU = u; if (u > maxU) maxU = u
            if (v < minV) minV = v; if (v > maxV) maxV = v
        }
        val rx = 0.5f * (maxU - minU)
        val ry = 0.5f * (maxV - minV)
        val avgR = 0.5f * (rx + ry)
        if (rx < 1e-3f || ry < 1e-3f || avgR < 1e-3f) return null

        val uCenter = 0.5f * (minU + maxU)
        val vCenter = 0.5f * (minV + maxV)
        val fitCx = cx + uCenter * c - vCenter * s
        val fitCy = cy + uCenter * s + vCenter * c

        var sumErr = 0f
        var maxErr = 0f
        for (p in loop) {
            val u = (p.x - fitCx) * c + (p.y - fitCy) * s
            val v = -(p.x - fitCx) * s + (p.y - fitCy) * c
            val r = hypot(u / rx, v / ry)
            val err = abs(r - 1f)
            sumErr += err
            if (err > maxErr) maxErr = err
        }
        val meanErr = sumErr / loop.size
        val tolMean = 0.055f + (level - 2).coerceAtLeast(0) * 0.018f
        val tolMax = 0.14f + (level - 2).coerceAtLeast(0) * 0.032f
        if (meanErr > tolMean || maxErr > tolMax) return null

        val isCircle = abs(rx - ry) / maxOf(rx, ry) < (0.12f + (level - 2).coerceAtLeast(0) * 0.025f)
        val finalRx = if (isCircle) avgR else rx
        val finalRy = if (isCircle) avgR else ry
        val finalPhi = if (isCircle) 0f else phi
        val fc = cos(finalPhi)
        val fs = sin(finalPhi)

        val u0 = (rawPts[0].x - fitCx) * fc + (rawPts[0].y - fitCy) * fs
        val v0 = -(rawPts[0].x - fitCx) * fs + (rawPts[0].y - fitCy) * fc
        val startAngle = atan2(v0 / finalRy, u0 / finalRx)
        val dir = if (angleSweep >= 0f) 1f else -1f
        val samples = 64
        val out = ArrayList<StrokePoint>(samples + 1)
        for (i in 0..samples) {
            val theta = startAngle + dir * (2.0 * PI * i / samples).toFloat()
            val lu = finalRx * cos(theta)
            val lv = finalRy * sin(theta)
            out.add(
                StrokePoint(
                    x = fitCx + lu * fc - lv * fs,
                    y = fitCy + lu * fs + lv * fc,
                    pressure01 = avgPressure,
                )
            )
        }
        return Candidate(if (isCircle) RecognizedShape.CIRCLE else RecognizedShape.ELLIPSE, meanErr, out)
    }

    private fun resampleOpen(pts: List<StrokePoint>, count: Int): List<StrokePoint> {
        if (pts.size <= 2 || count <= 2) return pts
        val cum = FloatArray(pts.size)
        for (i in 1 until pts.size) {
            cum[i] = cum[i - 1] + hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        }
        val total = cum.last()
        if (total < 1e-4f) return pts
        val out = ArrayList<StrokePoint>(count)
        var seg = 0
        for (k in 0 until count) {
            val target = total * k / (count - 1).toFloat()
            while (seg < pts.lastIndex - 1 && cum[seg + 1] < target) seg++
            val segLen = (cum[seg + 1] - cum[seg]).coerceAtLeast(1e-6f)
            val t = ((target - cum[seg]) / segLen).coerceIn(0f, 1f)
            val a = pts[seg]
            val b = pts[seg + 1]
            out.add(
                a.copy(
                    x = a.x + (b.x - a.x) * t,
                    y = a.y + (b.y - a.y) * t,
                    pressure01 = a.pressure01 + (b.pressure01 - a.pressure01) * t,
                )
            )
        }
        return out
    }

    private fun rdpOpen(pts: List<StrokePoint>, eps: Float): List<StrokePoint> {
        if (pts.size < 3) return pts
        val first = pts.first()
        val last = pts.last()
        var maxDist = -1f
        var maxIdx = -1
        for (i in 1 until pts.lastIndex) {
            val d = pointToSegmentDist(pts[i], first, last)
            if (d > maxDist) {
                maxDist = d
                maxIdx = i
            }
        }
        return if (maxDist > eps && maxIdx > 0) {
            val left = rdpOpen(pts.subList(0, maxIdx + 1), eps)
            val right = rdpOpen(pts.subList(maxIdx, pts.size), eps)
            left.dropLast(1) + right
        } else {
            listOf(first, last)
        }
    }

    private fun pruneClosedVertices(
        pts: List<StrokePoint>,
        minTurnDeg: Float,
        minEdgeLen: Float,
    ): List<StrokePoint> {
        val cur = pts.toMutableList()
        var changed = true
        while (changed && cur.size > 3) {
            changed = false
            for (i in cur.indices) {
                val prev = cur[(i - 1 + cur.size) % cur.size]
                val p = cur[i]
                val next = cur[(i + 1) % cur.size]
                val edgeLen = hypot(next.x - p.x, next.y - p.y)
                val turn = turningAngleDeg(prev, p, next)
                if (edgeLen < minEdgeLen || turn < minTurnDeg) {
                    cur.removeAt(i)
                    changed = true
                    break
                }
            }
        }
        return cur
    }

    private fun densifyClosedPolygon(
        verts: List<StrokePoint>,
        samplesPerEdge: Int,
        pressure: Float,
    ): List<StrokePoint> {
        if (verts.isEmpty()) return emptyList()
        val steps = samplesPerEdge.coerceAtLeast(2)
        val out = ArrayList<StrokePoint>(verts.size * steps + 1)
        for (i in verts.indices) {
            val a = verts[i]
            val b = verts[(i + 1) % verts.size]
            for (s in 0 until steps) {
                val t = s.toFloat() / steps.toFloat()
                out.add(
                    StrokePoint(
                        x = a.x + (b.x - a.x) * t,
                        y = a.y + (b.y - a.y) * t,
                        pressure01 = pressure,
                    )
                )
            }
        }
        out.add(out.first().copy())
        return out
    }

    private fun meanClosedPolylineError(pts: List<StrokePoint>, verts: List<StrokePoint>): Float {
        if (pts.isEmpty() || verts.size < 2) return Float.MAX_VALUE
        var sum = 0f
        for (p in pts) sum += distToClosedPolyline(p, verts)
        return sum / pts.size
    }

    private fun maxClosedPolylineError(pts: List<StrokePoint>, verts: List<StrokePoint>): Float {
        if (pts.isEmpty() || verts.size < 2) return Float.MAX_VALUE
        var maxD = 0f
        for (p in pts) {
            val d = distToClosedPolyline(p, verts)
            if (d > maxD) maxD = d
        }
        return maxD
    }

    private fun distToClosedPolyline(p: StrokePoint, verts: List<StrokePoint>): Float {
        var best = Float.MAX_VALUE
        for (i in verts.indices) {
            val d = pointToSegmentDist(p, verts[i], verts[(i + 1) % verts.size])
            if (d < best) best = d
        }
        return best
    }

    private fun pointToSegmentDist(p: StrokePoint, a: StrokePoint, b: StrokePoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-8f) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        val projX = a.x + dx * t
        val projY = a.y + dy * t
        return hypot(p.x - projX, p.y - projY)
    }

    private fun turningAngleDeg(a: StrokePoint, b: StrokePoint, c: StrokePoint): Float {
        val ux = b.x - a.x
        val uy = b.y - a.y
        val vx = c.x - b.x
        val vy = c.y - b.y
        val lenU = hypot(ux, uy)
        val lenV = hypot(vx, vy)
        if (lenU < 1e-5f || lenV < 1e-5f) return 0f
        val dot = ((ux * vx + uy * vy) / (lenU * lenV)).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(dot.toDouble())).toFloat()
    }

    private fun normAngleDelta(from: Float, to: Float): Float {
        var delta = to - from
        while (delta > PI) delta -= (2.0 * PI).toFloat()
        while (delta < -PI) delta += (2.0 * PI).toFloat()
        return delta
    }
}
