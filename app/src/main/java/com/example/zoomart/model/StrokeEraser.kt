package com.example.zoomart.model

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Pure geometry: carves swept eraser capsules ([centers] with radius + half ink width)
 * out of a stroke's polyline using exact analytic circle + strip capsule intersection,
 * splitting into non-empty fragments while preserving exact curve geometry, stylus dynamics,
 * cumulative arc-length phase, render seed, and cut-end taper flags.
 */
object StrokeEraser {

    fun erase(
        stroke: StrokeData,
        centers: List<StrokePoint>,
        radius: Float,
    ): List<StrokeData> {
        val pts = stroke.points
        if (pts.size < 2 || centers.isEmpty() || radius <= 0f) return listOf(stroke)
        if (stroke.isMaskErase) return listOf(stroke)

        val effectiveRadius = radius + stroke.brush.baseWidthWorld.coerceAtLeast(0f) * 0.5f
        val rSq = effectiveRadius.toDouble() * effectiveRadius.toDouble()

        // Coarse bbox rejection before exact intersection math.
        var cMinX = Float.MAX_VALUE
        var cMinY = Float.MAX_VALUE
        var cMaxX = -Float.MAX_VALUE
        var cMaxY = -Float.MAX_VALUE
        for (i in 0 until centers.size) {
            val c = centers[i]
            if (c.x < cMinX) cMinX = c.x
            if (c.y < cMinY) cMinY = c.y
            if (c.x > cMaxX) cMaxX = c.x
            if (c.y > cMaxY) cMaxY = c.y
        }
        if (stroke.maxX < cMinX - effectiveRadius || stroke.minX > cMaxX + effectiveRadius ||
            stroke.maxY < cMinY - effectiveRadius || stroke.minY > cMaxY + effectiveRadius
        ) {
            return listOf(stroke)
        }

        fun pointInsideEraser(px: Float, py: Float): Boolean {
            if (centers.size == 1) {
                val dx = (px - centers[0].x).toDouble()
                val dy = (py - centers[0].y).toDouble()
                return dx * dx + dy * dy <= rSq
            }
            for (j in 1 until centers.size) {
                if (distToSegmentSq(px.toDouble(), py.toDouble(),
                        centers[j - 1].x.toDouble(), centers[j - 1].y.toDouble(),
                        centers[j].x.toDouble(), centers[j].y.toDouble()) <= rSq
                ) {
                    return true
                }
            }
            return false
        }

        data class RawSpan(
            val pts: ArrayList<StrokePoint>,
            val startArc: Float,
            val startCut: Boolean,
            val endCut: Boolean,
        )

        val spans = ArrayList<RawSpan>()
        var currentPts = ArrayList<StrokePoint>()
        var currentStartArc = stroke.arcOffset
        var currentStartCut = stroke.startCut
        var arcCursor = stroke.arcOffset
        var anyErased = false

        if (!pointInsideEraser(pts[0].x, pts[0].y)) {
            currentPts.add(pts[0])
        } else {
            anyErased = true
        }

        val cutTs = ArrayList<Float>(12)
        for (segIdx in 1 until pts.size) {
            val a = pts[segIdx - 1]
            val b = pts[segIdx]
            val sdx = (b.x - a.x).toDouble()
            val sdy = (b.y - a.y).toDouble()
            val segLenSq = sdx * sdx + sdy * sdy
            val segLen = sqrt(segLenSq).toFloat()
            if (segLen < 1e-6f) continue

            cutTs.clear()
            cutTs.add(0f)
            cutTs.add(1f)

            // Exact circle intersections at every center node.
            for (ci in 0 until centers.size) {
                val c = centers[ci]
                val ox = a.x.toDouble() - c.x.toDouble()
                val oy = a.y.toDouble() - c.y.toDouble()
                val bCoeff = 2.0 * (sdx * ox + sdy * oy)
                val cCoeff = ox * ox + oy * oy - rSq
                val disc = bCoeff * bCoeff - 4.0 * segLenSq * cCoeff
                if (disc >= 0.0) {
                    val sqrtDisc = sqrt(disc)
                    val t1 = ((-bCoeff - sqrtDisc) / (2.0 * segLenSq)).toFloat()
                    val t2 = ((-bCoeff + sqrtDisc) / (2.0 * segLenSq)).toFloat()
                    if (t1 > 1e-5f && t1 < 1f - 1e-5f) cutTs.add(t1)
                    if (t2 > 1e-5f && t2 < 1f - 1e-5f && abs(t2 - t1) > 1e-5f) cutTs.add(t2)
                }
            }

            // Exact parallel-strip intersections for every capsule segment c[j-1] -> c[j].
            for (j in 1 until centers.size) {
                val c0 = centers[j - 1]
                val c1 = centers[j]
                val cx = (c1.x - c0.x).toDouble()
                val cy = (c1.y - c0.y).toDouble()
                val cLen = hypot(cx, cy)
                if (cLen < 1e-6) continue
                val ux = cx / cLen
                val uy = cy / cLen
                // Signed perpendicular offset d(t) = (P(t) - c0) x u = d0 + slope * t
                val ox = a.x.toDouble() - c0.x.toDouble()
                val oy = a.y.toDouble() - c0.y.toDouble()
                val d0 = ox * uy - oy * ux
                val slope = sdx * uy - sdy * ux
                if (abs(slope) > 1e-9) {
                    for (sign in -1..1 step 2) {
                        val t = ((sign * effectiveRadius.toDouble() - d0) / slope).toFloat()
                        if (t > 1e-5f && t < 1f - 1e-5f) {
                            val px = a.x + sdx * t - c0.x
                            val py = a.y + sdy * t - c0.y
                            val proj = px * ux + py * uy
                            if (proj >= -1e-4 && proj <= cLen + 1e-4) {
                                cutTs.add(t)
                            }
                        }
                    }
                }
            }
            cutTs.sort()

            for (k in 0 until cutTs.size - 1) {
                val t0 = cutTs[k]
                val t1 = cutTs[k + 1]
                if (t1 - t0 <= 1e-5f) continue
                val tMid = (t0 + t1) * 0.5f
                val midX = (a.x + sdx * tMid).toFloat()
                val midY = (a.y + sdy * tMid).toFloat()
                if (pointInsideEraser(midX, midY)) {
                    anyErased = true
                    if (currentPts.isNotEmpty()) {
                        if (t0 > 1e-5f) {
                            val exitPt = interpolatePoint(a, b, t0)
                            if (hypot(exitPt.x - currentPts.last().x, exitPt.y - currentPts.last().y) > 1e-4f) {
                                currentPts.add(exitPt)
                            }
                        }
                        if (currentPts.size >= 2) {
                            spans.add(RawSpan(currentPts, currentStartArc, currentStartCut, endCut = true))
                        }
                        currentPts = ArrayList()
                    }
                } else {
                    val enterPt = if (t0 <= 1e-5f) a else interpolatePoint(a, b, t0)
                    val endPt = if (t1 >= 1f - 1e-5f) b else interpolatePoint(a, b, t1)
                    if (currentPts.isEmpty()) {
                        currentStartArc = arcCursor + segLen * t0
                        currentStartCut = if (segIdx == 1 && t0 <= 1e-5f) stroke.startCut else true
                        currentPts.add(enterPt)
                    } else if (t0 > 1e-5f && hypot(enterPt.x - currentPts.last().x, enterPt.y - currentPts.last().y) > 1e-4f) {
                        currentPts.add(enterPt)
                    }
                    if (hypot(endPt.x - currentPts.last().x, endPt.y - currentPts.last().y) > 1e-4f) {
                        currentPts.add(endPt)
                    }
                }
            }
            arcCursor += segLen
        }

        if (currentPts.size >= 2) {
            spans.add(RawSpan(currentPts, currentStartArc, currentStartCut, stroke.endCut))
        }

        if (!anyErased) return listOf(stroke)

        val out = ArrayList<StrokeData>(spans.size)
        for (i in 0 until spans.size) {
            val sp = spans[i]
            if (sp.pts.size < 2) continue
            val frag = StrokeData(stroke.brush)
            frag.levelId = stroke.levelId
            frag.taper = stroke.taper
            frag.startCut = sp.startCut
            frag.endCut = sp.endCut
            frag.arcOffset = sp.startArc
            frag.renderSeed = stroke.renderSeed
            frag.isMaskErase = false
            for (pi in 0 until sp.pts.size) frag.addPoint(sp.pts[pi])
            out.add(frag)
        }
        return out
    }

    private fun distToSegmentSq(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 1e-12) {
            val ex = px - ax
            val ey = py - ay
            return ex * ex + ey * ey
        }
        val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0.0, 1.0)
        val cx = ax + t * dx
        val cy = ay + t * dy
        val rx = px - cx
        val ry = py - cy
        return rx * rx + ry * ry
    }

    private fun interpolatePoint(a: StrokePoint, b: StrokePoint, t: Float): StrokePoint {
        var dAz = (b.azimuthRad - a.azimuthRad) % (2f * Math.PI.toFloat())
        if (dAz > Math.PI.toFloat()) dAz -= 2f * Math.PI.toFloat()
        if (dAz < -Math.PI.toFloat()) dAz += 2f * Math.PI.toFloat()
        return StrokePoint(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            pressure01 = a.pressure01 + (b.pressure01 - a.pressure01) * t,
            tiltRad = a.tiltRad + (b.tiltRad - a.tiltRad) * t,
            azimuthRad = a.azimuthRad + dAz * t,
            velocityPxPerSec = a.velocityPxPerSec + (b.velocityPxPerSec - a.velocityPxPerSec) * t,
        )
    }
}
