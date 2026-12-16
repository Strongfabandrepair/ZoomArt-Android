package com.example.zoomart.model

import kotlin.math.pow

/**
 * Parametric brush definition. Everything is expressed in WORLD units, so a
 * stroke re-renders vector-crisp at any zoom level.
 */
enum class StampShape { ROUND, STAR, LEAF, CHISEL }

data class BrushSpec(
    val baseWidthWorld: Float = 6f,     // stroke width (world units) at full pressure
    val pressureResponse: Float = 2f,  // >1 favours light touch; 0 ignores pressure
    val minWidthRatio: Float = 0.15f,  // width floor at zero pressure
    val color: Int = (0xFF shl 24) or 0x16181D,
    val opacity: Float = 1f,
    val angleDeg: Float = 0f,        // calligraphy: rotates the nib normal
    val dashOn: Float = 0f,          // dash pattern (0 = solid outline)
    val dashOff: Float = 0f,
    val scatterWorld: Float = 0f,    // spray: random offset per stamp
    val spacingWorld: Float = 0f,    // stamp spacing (0 = continuous outline)
    val pressureOpacity: Boolean = false, // P1.2: pressure drives alpha, not just width
    val minOpacity: Float = DEFAULT_MIN_OPACITY, // alpha floor at zero pressure
    val stampShape: StampShape = StampShape.ROUND,
    val stampFlipX: Boolean = false,
    val stampFlipY: Boolean = false,
    val erase: Boolean = false,      // v0.7.0: erase-as-modifier — carve instead of draw
    // ----- Custom Brush Studio parametric extensions (additive, defaulted) -----
    val flow: Float = 1f,                                   // per-stamp alpha flow 0..1
    val hardness: Float = 1f,                               // 0 = soft airbrush, 1 = crisp edge
    val roundness: Float = 1f,                              // 0.1..1 stamp aspect ratio
    val rotationJitterDeg: Float = 0f,                      // 0..360 random rotation per stamp
    val followDirection: Boolean = false,                   // align stamp with stroke tangent
    val streamline: Float = 0f,                             // 0..1 live input stabilization
    val grainTexture: GrainTexture = GrainTexture.NONE,     // dual-texture grain source
    val grainScale: Float = 1f,                             // 0.25..4 texture scale
    val grainDepth: Float = 0f,                             // 0..1 texture modulation depth
    val grainContrast: Float = 1f,                          // 0.2..2.5 grain contrast
    val grainWorldSpace: Boolean = true,                    // true = world-space, false = screen-space
    val taperStart: Float = 0f,                             // 0..0.5 start taper fraction
    val taperEnd: Float = 0f,                               // 0..0.5 end taper fraction
    val tipSharpness: Float = 0.5f,                         // 0..1 taper tip profile
    val wetMix: Float = 0f,                                 // 0..1 wet mixing/pull ratio
    val paintLoad: Float = 1f,                              // 0..1 paint load before thinning
    val dilution: Float = 0f,                               // 0..1 pigment dilution
    val hueJitter: Float = 0f,                              // 0..1 per-dab hue variation
    val saturationJitter: Float = 0f,                       // 0..1 per-dab saturation variation
    val brightnessJitter: Float = 0f,                       // 0..1 per-dab brightness variation
    val glazeMode: Boolean = false,                         // Copic-style alpha accumulation
    val sizeCurve: DynamicsCurve = DynamicsCurve.LINEAR,    // Bezier pressure->size curve
    val opacityCurve: DynamicsCurve = DynamicsCurve.LINEAR, // Bezier pressure->opacity curve
    val tiltToSize: Float = 0f,                             // 0..1 stylus tilt widens stroke
    val tiltToOpacity: Float = 0f,                          // 0..1 stylus tilt modulates alpha
    val velocityToSize: Float = 0f,                         // -1..1 velocity widens/narrows stroke
    val velocityToScatter: Float = 0f,                      // 0..1 velocity increases scatter
    val customStampId: String = "",                         // custom imported alpha stamp id
) {
    /** True when any dual-texture / softness / wet / glaze / jitter studio feature is enabled. */
    fun usesStudioStampPipeline(): Boolean =
        grainTexture != GrainTexture.NONE && grainDepth > 0.01f ||
            hardness < 0.98f ||
            roundness < 0.98f ||
            flow < 0.99f ||
            rotationJitterDeg > 0.5f ||
            followDirection ||
            hueJitter > 0.005f ||
            saturationJitter > 0.005f ||
            brightnessJitter > 0.005f ||
            glazeMode ||
            wetMix > 0.01f ||
            dilution > 0.01f ||
            customStampId.isNotEmpty()

    /**
     * Maps normalized pressure [0..1] to a stroke width. The result is in the
     * units of [baseWidthWorld]: screen px at 1x for new strokes (commit-time
     * conversion), or level-local units for stored strokes.
     */
    fun widthForPressure(pressure01: Float): Float {
        val p = pressure01.coerceIn(0f, 1f)
        val curved = if (sizeCurve.isLinear()) p else sizeCurve.evaluate(p)
        val shaped = if (pressureResponse <= 0f) 1f else curved.pow(pressureResponse)
        return baseWidthWorld * (minWidthRatio + (1f - minWidthRatio) * shaped)
    }

    /** Full stylus dynamics width evaluator (pressure + tilt + velocity). */
    fun widthForDynamics(pressure01: Float, tiltRad: Float = 0f, velocityPxPerSec: Float = 0f): Float {
        var w = widthForPressure(pressure01)
        if (tiltToSize > 0.001f && tiltRad > 0f) {
            val tiltNorm = (tiltRad / 1.25f).coerceIn(0f, 1f)
            w *= (1f + tiltToSize * 1.4f * tiltNorm)
        }
        if (kotlin.math.abs(velocityToSize) > 0.001f && velocityPxPerSec > 0f) {
            val velNorm = (velocityPxPerSec / 1800f).coerceIn(0f, 1f)
            w *= (1f + velocityToSize * 0.55f * velNorm).coerceAtLeast(0.15f)
        }
        return w
    }

    /**
     * P1.2: per-point render alpha. For brushes with [pressureOpacity] set
     * (pencil), alpha = opacity * lerp(minOpacity, 1, pressure) — light
     * touches render faint, hard presses render at the brush's full opacity
     * while the width stays near constant. Every other brush returns its
     * plain [opacity] regardless of pressure.
     */
    fun alphaForPressure(pressure01: Float): Float {
        if (!pressureOpacity) return opacity
        val p = pressure01.coerceIn(0f, 1f)
        val curved = if (opacityCurve.isLinear()) p else opacityCurve.evaluate(p)
        return (opacity * (minOpacity + (1f - minOpacity) * curved)).coerceIn(0f, 1f)
    }

    /** Full stylus dynamics alpha evaluator (pressure + tilt + dilution + flow). */
    fun alphaForDynamics(pressure01: Float, tiltRad: Float = 0f): Float {
        var a = alphaForPressure(pressure01) * flow.coerceIn(0.02f, 1f)
        if (tiltToOpacity > 0.001f && tiltRad > 0f) {
            val tiltNorm = (tiltRad / 1.25f).coerceIn(0f, 1f)
            a *= (1f - tiltToOpacity * 0.55f * tiltNorm).coerceAtLeast(0.05f)
        }
        if (dilution > 0.001f) {
            a *= (1f - dilution * 0.55f).coerceAtLeast(0.08f)
        }
        return a.coerceIn(0.01f, 1f)
    }

    /**
     * P0/P1 screen-relative brush width: converts this spec's width-like
     * fields (defined as screen px at 1x) into level-LOCAL units for the
     * current camera zoom, so the on-screen stroke width stays constant
     * across all zoom levels. Applied once, at stroke-commit time.
     */
    fun scaledForLocalScale(localScale: Float): BrushSpec {
        if (localScale == 1f) return this
        val s = 1f / localScale
        return copy(
            baseWidthWorld = baseWidthWorld * s,
            dashOn = dashOn * s,
            dashOff = dashOff * s,
            scatterWorld = scatterWorld * s,
            spacingWorld = spacingWorld * s,
        )
    }

    companion object {
        /** Default [minOpacity] (also the codec's fallback when absent). */
        const val DEFAULT_MIN_OPACITY = 0.2f
    }
}

/** One sampled input point, stored in the owning LEVEL's local space. */
data class StrokePoint(
    val x: Float,
    val y: Float,
    val pressure01: Float,
    val tiltRad: Float = 0f,
    val azimuthRad: Float = 0f,
    val velocityPxPerSec: Float = 0f,
)

/**
 * A finished or in-progress stroke. Geometry lives in the local space of the
 * ZoomLevel whose id is [levelId] (the level the stroke was begun in) — the
 * invariant that keeps float precision intact at any zoom depth.
 */
class StrokeData(
    val brush: BrushSpec = BrushSpec(),
) {
    /** Owning zoom level (P0). Root (0) == legacy world space. */
    var levelId: Long = ZoomLevels.ROOT_ID
    private var _points = ArrayList<StrokePoint>()
    @Volatile private var sharedPoints = false
    val points: List<StrokePoint> get() = _points
    var geometryRevision = 0L
        private set

    /**
     * P3.2: end-taper fraction (0 = none). Lazy-brush strokes commit with
     * LazyBrush.TAPER_FRACTION so their first/last ~10% of arclength
     * smoothstep the rendered width down to a point. Serialized as an
     * additive codec field (absent -> 0 -> pre-P3 rendering, unchanged).
     */
    var taper: Float = 0f

    /** Layer-scoped DST_OUT masking eraser stroke when true. */
    var isMaskErase: Boolean = false

    /** Vector-slice boundary flags preventing cut endpoints from re-tapering. */
    var startCut: Boolean = false
    var endCut: Boolean = false

    /** Cumulative arc-length offset carried across split fragments for phase-locked stamping. */
    var arcOffset: Float = 0f

    /** Stable deterministic seed preserved across split fragments and copies. */
    var renderSeed: Long = 0x5EEDL

    // World-space bounding box, maintained incrementally for viewport culling.
    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE

    private fun detachPointsIfShared() {
        if (sharedPoints) {
            _points = ArrayList(_points)
            sharedPoints = false
        }
    }

    fun addPoint(p: StrokePoint) {
        detachPointsIfShared()
        geometryRevision++
        _points.add(p)
        if (p.x < minX) minX = p.x
        if (p.x > maxX) maxX = p.x
        if (p.y < minY) minY = p.y
        if (p.y > maxY) maxY = p.y
    }

    fun intersectsWorldRect(minXw: Float, minYw: Float, maxXw: Float, maxYw: Float): Boolean =
        !(maxX < minXw || minX > maxXw || maxY < minYw || minY > maxYw)

    /** Replaces all points and recomputes the bounding box (transforms). */
    fun setPoints(pts: List<StrokePoint>) {
        geometryRevision++
        if (sharedPoints || pts === _points) {
            _points = ArrayList(pts)
            sharedPoints = false
        } else {
            _points.clear()
            _points.addAll(pts)
        }
        minX = Float.MAX_VALUE; maxX = -Float.MAX_VALUE
        minY = Float.MAX_VALUE; maxY = -Float.MAX_VALUE
        for (p in _points) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
    }

    /** O(1) copy-on-write snapshot returning an immutable view of the current point buffer. */
    fun snapshotPoints(): List<StrokePoint> {
        sharedPoints = true
        return _points
    }

    /** Conservative ink inflation padding (world units) for spatial bounds & LOD checks. */
    fun maxInkPadding(): Float {
        val widthPad = maxOf(
            brush.baseWidthWorld.coerceAtLeast(0f),
            brush.baseWidthWorld.coerceAtLeast(0f) * 0.5f * (1f + brush.tiltToSize.coerceAtLeast(0f))
        )
        val scatterPad = brush.scatterWorld.coerceAtLeast(0f) +
            if (brush.velocityToScatter > 0f) brush.velocityToScatter * 8f else 0f
        return widthPad + scatterPad
    }

    /** Computes O([n]) tight world bounds of the trailing points into [out] = [minX, minY, maxX, maxY]. */
    fun lastTailBounds(n: Int, out: FloatArray): Boolean {
        val count = _points.size
        if (count == 0 || n <= 0 || out.size < 4) return false
        val start = (count - n).coerceAtLeast(0)
        var x0 = Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        for (i in start until count) {
            val p = _points[i]
            if (p.x < x0) x0 = p.x
            if (p.y < y0) y0 = p.y
            if (p.x > x1) x1 = p.x
            if (p.y > y1) y1 = p.y
        }
        val pad = maxInkPadding()
        out[0] = x0 - pad
        out[1] = y0 - pad
        out[2] = x1 + pad
        out[3] = y1 + pad
        return true
    }

    /** O(1) copy-on-write snapshot sharing the immutable point buffer until either copy is mutated. */
    fun cowCopy(): StrokeData {
        sharedPoints = true
        val copy = StrokeData(brush = brush)
        copy.levelId = levelId
        copy.taper = taper
        copy.isMaskErase = isMaskErase
        copy.startCut = startCut
        copy.endCut = endCut
        copy.arcOffset = arcOffset
        copy.renderSeed = renderSeed
        copy._points = _points
        copy.sharedPoints = true
        copy.geometryRevision = geometryRevision
        copy.minX = minX
        copy.maxX = maxX
        copy.minY = minY
        copy.maxY = maxY
        return copy
    }

    internal fun sharesPointBufferWith(other: StrokeData): Boolean = _points === other._points
}

/**
 * Rejects input points that moved less than a screen-pixel threshold, converted
 * to world units with the CURRENT zoom. Effect: stroke data stays dense
 * relative to what is visible, independent of zoom level.
 */
object StrokeSmoother {
    const val MIN_SEGMENT_SCREEN_PX = 1.5f

    fun shouldAdd(
        stroke: StrokeData,
        candidate: StrokePoint,
        camera: Camera,
        minScreenPx: Float = MIN_SEGMENT_SCREEN_PX,
    ): Boolean {
        val last = stroke.points.lastOrNull() ?: return true
        val eps = minScreenPx / camera.scale
        val dx = candidate.x - last.x
        val dy = candidate.y - last.y
        return dx * dx + dy * dy >= eps * eps
    }
}
