package com.example.zoomart.model

/**
 * App-level state: camera + document + current brush + in-progress stroke.
 * Touch events arrive from the View already converted to WORLD coordinates;
 * this class holds no Android imports by design so the whole drawing
 * pipeline is verifiable on the JVM.
 */
class DrawingViewModel(
    val camera: Camera = Camera(),
    var document: DrawingDocument = DrawingDocument(),
) {
    enum class Symmetry { OFF, VERTICAL, HORIZONTAL, FOUR_WAY, RADIAL }
    enum class SelectionMode { MARQUEE, LASSO, MAGIC_WAND }
    enum class FillMode { SOLID, LINEAR_GRADIENT, RADIAL_GRADIENT }

    var symmetry = Symmetry.OFF
    var radialSymmetryAxes = 6
        set(value) { field = value.coerceIn(2, 16) }
    var symmetryCenterX = 0f
    var symmetryCenterY = 0f
    var predictiveStrokeLevel = 0
        set(value) { field = value.coerceIn(0, 5) }
    val guideState = DrawingGuideState()
    var selectionMode = SelectionMode.MARQUEE
    var fillMode = FillMode.SOLID
    var fillTolerance = 32
        set(value) { field = value.coerceIn(0, 255) }
    var fillSecondaryColor: Int = 0xFF88DFD0.toInt()
    var colorlessBlender = false
    var eraserMode: EraserMode = EraserMode.MASK
    var activePresetId: String = BrushLibraryCatalog.DEFAULT_PRESET_ID
    /** Display override when a non-catalog brush (e.g., BrushPresets / saved atelier ink) is chosen. */
    var activeBrushDisplayName: String? = null

    private var strokeSymmetry = Symmetry.OFF
    private var strokeRadialAxes = 6
    private var axisX = 0f
    private var axisY = 0f
    private var streamlineX = 0f
    private var streamlineY = 0f
    private var streamlineInit = false

    /** Reflections & radial rotations share pressure, dynamics, level and taper; committed copies remain editable. */
    fun symmetryCopies(stroke: StrokeData, points: List<StrokePoint> = stroke.points): List<StrokeData> {
        if (strokeSymmetry == Symmetry.RADIAL) {
            val axes = strokeRadialAxes.coerceIn(2, 16)
            val out = ArrayList<StrokeData>(axes - 1)
            for (k in 1 until axes) {
                val deg = 360f * k / axes.toFloat()
                val rad = Math.toRadians(deg.toDouble())
                val c = kotlin.math.cos(rad).toFloat()
                val s = kotlin.math.sin(rad).toFloat()
                val rotBrush = stroke.brush.copy(angleDeg = (stroke.brush.angleDeg + deg) % 360f)
                val copy = StrokeData(rotBrush)
                copy.levelId = stroke.levelId
                copy.taper = stroke.taper
                copy.isMaskErase = stroke.isMaskErase
                copy.startCut = stroke.startCut
                copy.endCut = stroke.endCut
                copy.arcOffset = stroke.arcOffset
                copy.renderSeed = stroke.renderSeed
                for (p in points) {
                    val dx = p.x - axisX
                    val dy = p.y - axisY
                    copy.addPoint(
                        p.copy(
                            x = axisX + dx * c - dy * s,
                            y = axisY + dx * s + dy * c,
                        )
                    )
                }
                if (copy.points != points) out.add(copy)
            }
            return out
        }
        val mirrors = when (strokeSymmetry) {
            Symmetry.OFF, Symmetry.RADIAL -> emptyList()
            Symmetry.VERTICAL -> listOf(true to false)
            Symmetry.HORIZONTAL -> listOf(false to true)
            Symmetry.FOUR_WAY -> listOf(true to false, false to true, true to true)
        }
        return mirrors.map { (flipX, flipY) ->
            val brush = if (stroke.brush.spacingWorld > 0f) stroke.brush.copy(
                stampFlipX = stroke.brush.stampFlipX xor flipX, stampFlipY = stroke.brush.stampFlipY xor flipY
            ) else stroke.brush.copy(angleDeg = if (flipX != flipY) ((-stroke.brush.angleDeg % 180f) + 180f) % 180f else stroke.brush.angleDeg)
            StrokeData(brush).also { copy ->
                copy.levelId = stroke.levelId; copy.taper = stroke.taper
                copy.isMaskErase = stroke.isMaskErase
                copy.startCut = stroke.startCut
                copy.endCut = stroke.endCut
                copy.arcOffset = stroke.arcOffset
                copy.renderSeed = stroke.renderSeed
                points.forEach { p ->
                    copy.addPoint(
                        p.copy(
                            x = if (flipX) 2 * axisX - p.x else p.x,
                            y = if (flipY) 2 * axisY - p.y else p.y,
                        )
                    )
                }
            }
        }.filter { it.points != points }.distinctBy { it.points }
    }
    var currentBrush: BrushSpec = BrushSpec()
    var inProgress: StrokeData? = null

    init {
        // The camera always tracks this document's level tree (P0).
        camera.level = document.levelTree.root
        // P1.3b: selection rects/deltas are expressed in the camera's frame.
        document.selection.camera = camera
    }

    fun beginStroke(
        worldX: Float,
        worldY: Float,
        pressure01: Float,
        tiltRad: Float = 0f,
        azimuthRad: Float = 0f,
        velocityPxPerSec: Float = 0f,
    ) {
        // P2.2: locked layers reject new strokes (visibility unaffected).
        if (document.activeLayer.locked) return
        // P0: the stroke lives in the CURRENT level, and brush width-like
        // fields are converted to level-local units at commit time so the
        // on-screen width stays constant across zoom levels.
        strokeSymmetry = symmetry
        strokeRadialAxes = radialSymmetryAxes
        axisX = symmetryCenterX
        axisY = symmetryCenterY
        val stroke = StrokeData(brush = currentBrush.scaledForLocalScale(camera.scale))
        stroke.levelId = camera.level.id
        stroke.taper = maxOf(currentBrush.taperStart, currentBrush.taperEnd)
        stroke.addPoint(StrokePoint(worldX, worldY, pressure01, tiltRad, azimuthRad, velocityPxPerSec))
        inProgress = stroke
    }

    /** Returns true when the point passed the zoom-aware distance filter. */
    fun extendStroke(
        worldX: Float,
        worldY: Float,
        pressure01: Float,
        tiltRad: Float = 0f,
        azimuthRad: Float = 0f,
        velocityPxPerSec: Float = 0f,
    ): Boolean {
        val stroke = inProgress ?: return false
        val candidate = StrokePoint(worldX, worldY, pressure01, tiltRad, azimuthRad, velocityPxPerSec)
        if (!StrokeSmoother.shouldAdd(stroke, candidate, camera)) return false
        stroke.addPoint(candidate)
        return true
    }

    /** Finishes the stroke; commits it unless it degenerated to a tap. */
    fun endStroke(): StrokeData? {
        val stroke = inProgress
        inProgress = null
        return if (stroke != null && document.commitStrokeGroup(listOf(stroke) + symmetryCopies(stroke))) stroke else null
    }

    // ----- P3.2 lazy brush (screen-space rope feeding the stroke commit) -----

    /** Master toggle; the rope radius lives in [lazyBrush] (screen px 0-200). */
    var lazyEnabled = false
    val lazyBrush = LazyBrush()

    /** True when the stabilizer actually trails the pen (toggle + radius). */
    val lazyActive: Boolean get() = lazyEnabled && lazyBrush.radiusScreen > 0f

    /**
     * DRAW entry in SCREEN coordinates (the View always routes stylus
     * drawing through this; it converts to level-local itself). When the
     * stabilizer is on, the rope's brush point — not the raw pen — becomes
     * the stroke sample, converted through the camera so density is
     * correct at any zoom/level.
     */
    fun beginStrokeAtScreen(
        screenX: Float,
        screenY: Float,
        pressure01: Float,
        tiltRad: Float = 0f,
        azimuthRad: Float = 0f,
        velocityPxPerSec: Float = 0f,
    ) {
        streamlineX = screenX
        streamlineY = screenY
        streamlineInit = true
        if (lazyActive) {
            lazyBrush.begin(screenX, screenY)
            beginStroke(camera.screenToLocalX(screenX), camera.screenToLocalY(screenY), pressure01, tiltRad, azimuthRad, velocityPxPerSec)
        } else {
            beginStroke(camera.screenToLocalX(screenX), camera.screenToLocalY(screenY), pressure01, tiltRad, azimuthRad, velocityPxPerSec)
        }
    }

    /** Rope-fed + streamline-stabilized extend; returns true when a point joined the stroke. */
    fun extendStrokeAtScreen(
        screenX: Float,
        screenY: Float,
        pressure01: Float,
        tiltRad: Float = 0f,
        azimuthRad: Float = 0f,
        velocityPxPerSec: Float = 0f,
    ): Boolean {
        var sx = screenX
        var sy = screenY
        val sl = currentBrush.streamline.coerceIn(0f, 0.92f)
        if (sl > 0.01f && streamlineInit) {
            val alpha = (1f - sl * 0.85f).coerceIn(0.08f, 1f)
            streamlineX += (sx - streamlineX) * alpha
            streamlineY += (sy - streamlineY) * alpha
            sx = streamlineX
            sy = streamlineY
        }
        if (!lazyActive) {
            return extendStroke(
                camera.screenToLocalX(sx), camera.screenToLocalY(sy), pressure01, tiltRad, azimuthRad, velocityPxPerSec)
        }
        val b = lazyBrush.feed(sx, sy)
        return extendStroke(camera.screenToLocalX(b[0]), camera.screenToLocalY(b[1]), pressure01, tiltRad, azimuthRad, velocityPxPerSec)
    }

    /**
     * Ends the stroke; applies lazy-brush smoothing and/or Predictive Stroke
     * (levels 1-5) non-destructively at lift time, preserving world-space precision.
     */
    fun endStrokeLazy(): StrokeData? {
        val stroke = inProgress ?: return null
        streamlineInit = false
        if (lazyActive && stroke.points.size >= 2) {
            val smoothed = LazyBrush.smoothPoints(stroke.points.toList())
            if (smoothed.size >= 2) {
                stroke.setPoints(smoothed)
                stroke.taper = maxOf(stroke.taper, LazyBrush.TAPER_FRACTION)
            }
        }
        if (predictiveStrokeLevel > 0 && stroke.points.size >= 4) {
            val res = PredictiveStrokeEngine.finalizeStroke(stroke.points.toList(), predictiveStrokeLevel)
            if (res.points.size >= 2) {
                stroke.setPoints(res.points)
            }
        }
        lazyBrush.end()
        return endStroke()
    }

    // ----- P3.1 shapes (drag with live rubber-band preview) -----

    var armedShapeType: ShapeType = ShapeType.RECTANGLE
    var shapeFillOn = true
    var shapeFillColor: Int = 0xFF2E66F6.toInt()
    var shapeOutlineColor: Int = 0xFF16181D.toInt()
    /** Outline weight in SCREEN px at 1x (converted to level-local at commit). */
    var shapeOutlineWidthScreen = 6f
    var shapeRoundness = 0.25f
    var shapePointCount = 5
    var shapeConstrain = false
    var shapeFromCenter = false

    /** Live rubber-band shape while a SHAPE gesture runs (rendered like inProgress). */
    var inProgressShape: ShapeData? = null
    private var shapeAnchorX = 0f
    private var shapeAnchorY = 0f

    /** Begins a shape drag at the level-local point under the pen. */
    fun beginShapeGesture(localX: Float, localY: Float) {
        if (document.activeLayer.locked) return // P2.2: locked layers take no content
        val shape = ShapeData(armedShapeType, camera.level.id)
        shape.fillOn = shapeFillOn
        shape.fillColor = shapeFillColor
        shape.outlineColor = shapeOutlineColor
        shape.cornerRoundness = shapeRoundness
        shape.pointCount = shapePointCount
        shape.setAnchors(localX, localY, localX, localY)
        shapeAnchorX = localX
        shapeAnchorY = localY
        inProgressShape = shape
    }

    /** Rubber-bands the drag corner (constrain / from-center applied live). */
    fun extendShapeGesture(localX: Float, localY: Float) {
        val shape = inProgressShape ?: return
        val a = ShapeGeometry.resolveAnchors(
            shape.type, shapeAnchorX, shapeAnchorY, localX, localY,
            shapeConstrain, shapeFromCenter,
        )
        shape.setAnchors(a[0], a[1], a[2], a[3])
    }

    /**
     * Commits the dragged shape (one undo step). The outline width
     * converts from screen px to level-local units at commit — the same
     * screen-relative contract as brush widths. Degenerate taps and
     * locked layers commit nothing.
     */
    fun endShapeGesture(): ShapeData? {
        val shape = inProgressShape
        inProgressShape = null
        if (shape == null || shape.isDegenerate()) return null
        shape.outlineWidthWorld = shapeOutlineWidthScreen / camera.scale
        return if (document.commitShape(shape)) shape else null
    }

    // ----- P3.3 smudge (sampled-color carry -> vector soft stamps) -----

    var smudgeStrength = 0.7f   // 0..1
    var smudgeSizeScreen = 40f  // stamp diameter in screen px
    var smudgeSoftness = 0.5f   // 0 = hard edge, 1 = fully soft falloff
    var smudgeIntervalScreenPx = SmudgeMath.DEFAULT_INTERVAL_SCREEN_PX

    /** Live gesture trail while smudging (rendered like inProgress). */
    var inProgressSmudge: SmudgeData? = null
    private var smudgeCarried = 0xFF shl 24
    private var smudgeLastX = 0f
    private var smudgeLastY = 0f

    /**
     * Begins a smudge gesture: [sampler] reads the COMPOSED color at
     * (screen px) — the View renders the full scene (blends included) to
     * one snapshot bitmap at gesture start and samples from it, which the
     * spec explicitly allows. The first stamp deposits the color under the
     * pen.
     */
    fun beginSmudge(screenX: Float, screenY: Float, pressure01: Float, sampler: (Int, Int) -> Int) {
        if (document.activeLayer.locked) return // P2.2
        smudgeCarried = 0xFF shl 24 or sampler(screenX.toInt(), screenY.toInt())
        val smudge = SmudgeData(camera.level.id)
        inProgressSmudge = smudge
        smudgeLastX = camera.screenToLocalX(screenX)
        smudgeLastY = camera.screenToLocalY(screenY)
        depositStamp(smudge, screenX, screenY, pressure01)
    }

    /**
     * Sample step: re-samples the composed color under the pen, mixes the
     * carried color 80/20, and deposits a stamp when the pen has moved at
     * least [smudgeIntervalScreenPx] screen px since the last deposit.
     * Returns true when a stamp landed.
     */
    fun extendSmudge(screenX: Float, screenY: Float, pressure01: Float, sampler: (Int, Int) -> Int): Boolean {
        val smudge = inProgressSmudge ?: return false
        val localX = camera.screenToLocalX(screenX)
        val localY = camera.screenToLocalY(screenY)
        if (!SmudgeMath.shouldDeposit(
                smudgeLastX, smudgeLastY, localX, localY,
                smudgeIntervalScreenPx, camera.scale)
        ) return false
        smudgeCarried = SmudgeMath.mixCarried(
            smudgeCarried, 0xFF shl 24 or sampler(screenX.toInt(), screenY.toInt()))
        depositStamp(smudge, screenX, screenY, pressure01)
        smudgeLastX = localX
        smudgeLastY = localY
        return true
    }

    private fun depositStamp(smudge: SmudgeData, screenX: Float, screenY: Float, pressure01: Float) {
        smudge.stamps.add(
            StampData(
                x = camera.screenToLocalX(screenX),
                y = camera.screenToLocalY(screenY),
                radius = SmudgeMath.radiusLocal(smudgeSizeScreen, camera.scale),
                color = smudgeCarried,
                alpha = SmudgeMath.stampAlpha(smudgeStrength, pressure01),
            )
        )
    }

    /** Commits the whole stamp trail as ONE undoable gesture. */
    fun endSmudge(): SmudgeData? {
        val smudge = inProgressSmudge
        inProgressSmudge = null
        if (smudge == null || smudge.stamps.isEmpty()) return null
        return if (document.commitSmudge(smudge)) smudge else null
    }

    // ----- eraser (splits strokes under the eraser path; one undo per gesture) -----

    var eraserRadiusWorld = 40f
    private val eraseCenters = mutableListOf<StrokePoint>()
    private var eraseBefore: List<StrokeData>? = null
    private var eraseLayer: LayerData? = null
    private val erasePairs = mutableListOf<Pair<StrokeData, List<StrokeData>>>()

    private fun maskEraserSpec(): BrushSpec {
        val diameterLocal = (eraserRadiusWorld * 2f / camera.scale.coerceAtLeast(1e-6f)).coerceAtLeast(1e-4f)
        val isEraserPreset = activePresetId.contains("eraser", ignoreCase = true)
        val isSoft = isEraserPreset && currentBrush.hardness < 0.98f
        return BrushSpec(
            baseWidthWorld = diameterLocal,
            pressureResponse = if (isSoft) currentBrush.pressureResponse else 0f,
            minWidthRatio = if (isSoft) currentBrush.minWidthRatio else 1f,
            opacity = if (isEraserPreset) currentBrush.opacity.coerceIn(0.05f, 1f) else 1f,
            hardness = if (isSoft) currentBrush.hardness else 1f,
            flow = if (isSoft) currentBrush.flow else 1f,
            roundness = if (isEraserPreset) currentBrush.roundness else 1f,
            angleDeg = if (isEraserPreset) currentBrush.angleDeg else 0f,
            spacingWorld = (diameterLocal * 0.14f).coerceAtLeast(1e-4f),
            erase = true,
        )
    }

    fun beginErase(worldX: Float, worldY: Float) {
        if (eraserMode == EraserMode.MASK) {
            if (document.activeLayer.locked) return
            strokeSymmetry = symmetry
            strokeRadialAxes = radialSymmetryAxes
            axisX = symmetryCenterX
            axisY = symmetryCenterY
            val stroke = StrokeData(brush = maskEraserSpec()).apply {
                levelId = camera.level.id
                isMaskErase = true
                addPoint(StrokePoint(worldX, worldY, 1f))
            }
            inProgress = stroke
            return
        }
        eraseLayer = document.activeLayer
        eraseBefore = document.activeLayer.strokes.toList()
        eraseCenters.clear()
        erasePairs.clear()
        eraseCenters.add(StrokePoint(worldX, worldY, 0f))
    }

    /**
     * P4.6 (the long-deferred carryover): CROSS-LEVEL ERASER (in [EraserMode.SLICE])
     * or layer-scoped DST_OUT masking eraser (in [EraserMode.MASK]).
     */
    fun eraseTo(worldX: Float, worldY: Float): Boolean {
        if (eraserMode == EraserMode.MASK) {
            val stroke = inProgress?.takeIf { it.isMaskErase } ?: return false
            if (document.activeLayer.locked) { cancelGesture(); return false }
            val candidate = StrokePoint(worldX, worldY, 1f)
            if (!StrokeSmoother.shouldAdd(stroke, candidate, camera, minScreenPx = 1.0f)) return false
            stroke.addPoint(candidate)
            return true
        }
        if (eraseLayer != null && eraseLayer !== document.activeLayer) { cancelGesture();return false }
        val layer = document.activeLayer
        if (layer.locked) return false
        eraseCenters.add(StrokePoint(worldX, worldY, 0f))
        // Only the newest sweep is new work; previous sweeps are already applied.
        val sweep = eraseCenters.takeLast(2)
        val cam = camera
        // screen-constant eraser: the radius in CAMERA-local units
        val radiusCam = eraserRadiusWorld / cam.scale
        // camera-frame bbox of the whole erase path, padded by the radius —
        // the cheap pre-filter before any per-level conversion
        var pMinX = Float.MAX_VALUE; var pMinY = Float.MAX_VALUE
        var pMaxX = -Float.MAX_VALUE; var pMaxY = -Float.MAX_VALUE
        for (c in sweep) {
            pMinX = minOf(pMinX, c.x); pMinY = minOf(pMinY, c.y)
            pMaxX = maxOf(pMaxX, c.x); pMaxY = maxOf(pMaxY, c.y)
        }
        pMinX -= radiusCam; pMinY -= radiusCam; pMaxX += radiusCam; pMaxY += radiusCam
        val visibleById = HashSet<Long>()
        for (lvl in visibleLevels()) visibleById.add(lvl.id)
        var changed = false
        for (stroke in layer.strokes.toList()) {
            if (stroke.isMaskErase) continue
            if (stroke.levelId !in visibleById) continue
            val lvl = cam.level.tree.byId(stroke.levelId) ?: continue
            val t = cam.transformTo(lvl)
            val k = t[0]
            if (!k.isFinite() || k <= 0f) continue
            // project the stroke bbox into the camera frame (P1.3b math)
            val kk = k / cam.scale
            val ox = (t[1] - cam.transX) / cam.scale
            val oy = (t[2] - cam.transY) / cam.scale
            val sMinX = stroke.minX * kk + ox
            val sMinY = stroke.minY * kk + oy
            val sMaxX = stroke.maxX * kk + ox
            val sMaxY = stroke.maxY * kk + oy
            val inkPadding = stroke.brush.baseWidthWorld * kk * 0.5f
            if (sMaxX + inkPadding < pMinX || sMinX - inkPadding > pMaxX ||
                sMaxY + inkPadding < pMinY || sMinY - inkPadding > pMaxY) continue
            // convert only the centers that can possibly reach this stroke
            val radiusLvl = radiusCam * cam.scale / k
            val centers = ArrayList<StrokePoint>(eraseCenters.size)
            for (c in sweep) {
                val lx = (cam.localToScreenX(c.x) - t[1]) / k
                val ly = (cam.localToScreenY(c.y) - t[2]) / k
                centers.add(StrokePoint(lx, ly, 0f))
            }
            if (centers.isEmpty()) continue
            val fragments = StrokeEraser.erase(stroke, centers, radiusLvl)
            val erased = fragments.size != 1 || fragments[0] !== stroke
            if (erased && document.replaceStrokeDirect(layer, stroke, fragments)) {
                erasePairs.add(stroke to fragments)
                changed = true
            }
        }
        return changed
    }

    fun cancelGesture() {
        inProgress=null; inProgressShape=null; inProgressSmudge=null; lazyBrush.end()
        eraseBefore?.let { before -> eraseLayer?.let { layer -> layer.strokes.clear();layer.strokes.addAll(before);document.reindex() } }
        eraseBefore=null;eraseLayer=null;erasePairs.clear();eraseCenters.clear()
        document.selection.cancelTransform()
    }

    fun endErase() {
        val liveMask = inProgress?.takeIf { it.isMaskErase }
        if (liveMask != null) {
            inProgress = null
            if (liveMask.points.size == 1) {
                val p = liveMask.points[0]
                liveMask.addPoint(p.copy(x = p.x + 1e-4f))
            }
            document.commitStrokeGroup(listOf(liveMask) + symmetryCopies(liveMask))
            return
        }
        val layer=eraseLayer ?: document.activeLayer
        eraseBefore=null;eraseLayer=null
        document.recordAppliedErase(layer, erasePairs.toList())
        eraseCenters.clear()
        erasePairs.clear()
    }

    // ----- selection / transform (active layer) -----

    /**
     * The level set a marquee can see: the camera's parent chain (root down
     * to the camera level) plus the camera level's children — the same set
     * the renderer composes (drawScene).
     */
    fun visibleLevels(): List<ZoomLevel> {
        val chain = ArrayList<ZoomLevel>()
        var l: ZoomLevel? = camera.level
        while (l != null) {
            chain.add(l)
            l = l.parent
        }
        val out = ArrayList<ZoomLevel>(chain.size + 4)
        for (i in chain.indices.reversed()) out.add(chain[i]) // root first
        out.addAll(document.levelTree.childrenOf(camera.level))
        return out
    }

    /**
     * P1.3b: marquee select across every VISIBLE level. The rect is in the
     * camera level's frame; strokes of other levels are hit-tested by
     * projecting their bboxes into it.
     */
    fun selectInWorldRect(minX: Float, minY: Float, maxX: Float, maxY: Float): Boolean =
        document.selection.selectInRectAcrossLevels(camera, visibleLevels(), minX, minY, maxX, maxY)

    fun placeImage(path: String, aspect: Float): PlacedImage? {
        if (document.activeLayer.locked) return null // P2.2: locked layers take no content
        val vp = camera.visibleLocalRect(1080f, 2340f) // fallback if view unsized
        val w = (vp[2] - vp[0]) * 0.6f
        val h = w / aspect
        val cx = (vp[0] + vp[2]) / 2f
        val cy = (vp[1] + vp[3]) / 2f
        val img = PlacedImage(path, cx - w / 2f, cy - h / 2f, w, h, camera.level.id)
        document.activeLayer.images.add(img)
        document.notifyContentMutated()
        return img
    }

    // ----- P4.1/P4.3: image v2 -----

    /**
     * P4.1: the import path MainActivity uses — the bitmap lands on a NEW
     * layer above the active one, which becomes active (ONE undo step;
     * see DrawingDocument.importImageOnNewLayer). The legacy
     * [placeImage] stays for the pre-P4 active-layer contract the tests
     * pin.
     */
    fun importImageOnNewLayer(path: String, aspect: Float): PlacedImage? =
        document.importImageOnNewLayer(path, aspect, camera)

    /**
     * P4.3: the image the Image panel acts on — the SELECTED image when
     * the Select tool holds one, else the most recently placed image on
     * the active layer.
     */
    fun currentImage(): PlacedImage? {
        document.selection.selectedImages.firstOrNull()?.let { return it }
        return document.activeLayer.images.lastOrNull()
    }

    /** P4.3: one-tap tracing mode (alpha 40% + lock + fresh layer above). */
    fun beginTracingMode(image: PlacedImage): Boolean =
        document.beginTracingMode(image)

    // ----- P4.5: demo content (nested rings + camera tour targets) -----

    /** What [seedDemoContent] built — the flight's level targets per leg. */
    class DemoPlan(val levels: List<ZoomLevel>, val layers: List<LayerData>)

    /** Number of nested demo levels (root ring + 3 deeper rings). */
    val demoDepth: Int get() = DEMO_DEPTHS

    /** Half-extent of every demo ring, in its OWN level's local units. */
    val demoHalfLocal: Float get() = DEMO_HALF_LOCAL

    /**
     * P4.5: DEMO — programmatically draws nested content with the app's
     * own model APIs: a chain of [DEMO_DEPTHS] zoom levels rooted at the
     * origin (childAt origin reuse — repeated runs share levels instead
     * of forking duplicates), each carrying a FRESH layer with concentric
     * star/rect/ellipse shapes centered on (0,0) in that level's local
     * frame. Zooming in 100x per step reveals the next ring filling the
     * screen exactly like the previous one did (the classic endless-zoom
     * effect).
     *
     * UNDO DECISION (documented): seeded WITHOUT commands — demo scenery
     * is not a user action, so the undo stack stays clean and Undo/Redo
     * keep covering real edits only. The demo layers are ordinary layers:
     * delete/reorder/lock them in the Layers panel if unwanted.
     */
    fun seedDemoContent(): DemoPlan {
        val tree = camera.level.tree
        val levels = ArrayList<ZoomLevel>(DEMO_DEPTHS)
        var lvl = tree.root
        for (d in 0 until DEMO_DEPTHS) {
            if (d > 0) lvl = tree.childAt(lvl, 0f, 0f)
            levels.add(lvl)
        }
        val layers = ArrayList<LayerData>(DEMO_DEPTHS)
        for ((d, level) in levels.withIndex()) {
            // names count EXISTING layers so repeated runs stay distinguishable
            val layer = LayerData(name = "Demo " + (document.layers.size + 1))
            layer.shapes.add(
                demoShape(ShapeType.STAR, level.id, 0xFFE5484D.toInt(), filled = true, points = 5))
            layer.shapes.add(
                demoShape(ShapeType.RECTANGLE, level.id, 0xFF2E66F6.toInt(), filled = false, points = 5))
            layer.shapes.add(
                demoShape(ShapeType.ELLIPSE, level.id, 0xFF30A46C.toInt(), filled = false, points = 5))
            document.layers.add(layer)
            layers.add(layer)
        }
        document.notifyContentMutated()
        return DemoPlan(levels, layers)
    }

    private fun demoShape(
        type: ShapeType,
        levelId: Long,
        color: Int,
        filled: Boolean,
        points: Int,
    ): ShapeData {
        val s = ShapeData(type, levelId)
        s.fillOn = filled
        s.fillColor = color
        s.outlineColor = color
        s.outlineWidthWorld = 6f
        s.pointCount = points
        s.setAnchors(-DEMO_HALF_LOCAL, -DEMO_HALF_LOCAL, DEMO_HALF_LOCAL, DEMO_HALF_LOCAL)
        return s
    }

    companion object {
        /** Demo ring count: the root ring plus three deeper rings. */
        const val DEMO_DEPTHS = 4

        /** Half-extent of a demo ring in its own level's local units. */
        const val DEMO_HALF_LOCAL = 300f
    }

    fun undo(): Boolean = document.undo()
    fun redo(): Boolean = document.redo()

    /** v0.7.0: erase-as-modifier — toggle carve mode on the current brush. */
    var eraseOnCurrentBrush: Boolean
        get() = currentBrush.erase
        set(value) {
            currentBrush = currentBrush.copy(erase = value)
        }

    /** v0.7.0: select a brush preset and reset erase (smart switch back to draw). */
    fun selectBrushPreset(spec: BrushSpec) {
        currentBrush = spec.copy(erase = false)
    }

    fun addBookmark(worldX: Float, worldY: Float, label: String): Bookmark =
        document.addBookmark(worldX, worldY, camera.scale, label, camera.level.id)

    fun serialize(): String = DocumentCodec.toJson(document, camera)

    /**
     * Restores a parsed session in place. The camera instance is kept (the
     * View may hold references to it); the document is swapped. If the file
     * contained no layers, a fallback layer keeps drawing safe.
     */
    fun restore(session: DocumentCodec.SessionData) {
        document = session.document
        document.selection.camera = camera // P1.3b: keep the camera wired
        camera.setTo(session.camera)
        if (document.layers.isEmpty()) {
            document.layers.add(LayerData(name = "Layer 1"))
        }
        document.activeLayerIndex = document.activeLayerIndex.coerceIn(0, document.layers.size - 1)
        // The camera must reference a level of the NEW document's tree.
        if (camera.level.tree !== document.levelTree) {
            camera.level = document.levelTree.byId(camera.level.id) ?: document.levelTree.root
        }
        inProgress = null
        inProgressShape = null
        inProgressSmudge = null
        document.reindex()
    }
}
