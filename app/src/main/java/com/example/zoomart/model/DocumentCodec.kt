package com.example.zoomart.model

/**
 * Session codec v3 (P0): hand-rolled JSON writer + parser for
 * autosave/restore. Deliberately dependency-free so the whole round trip is
 * verifiable on a plain JVM, and cross-checkable by any other JSON parser.
 *
 * v3 adds nested zoom levels:
 *  - "levels":[{id,parentId,originX,originY,scaleToParent}] (root first,
 *    parentId -1; parents always precede children)
 *  - strokes and images carry "level":<id>
 *  - bookmarks carry "levelId":<id>; the camera carries "levelId"
 *
 * Old v1/v2 session files migrate losslessly: absent "levels" means just the
 * root level, and absent per-item level fields default to ROOT_ID — every
 * legacy stroke/image/pin becomes root-level content, byte-for-byte the
 * same geometry it always was.
 */
object DocumentCodec {

    class JsonError(message: String) : RuntimeException(message)

    data class SessionData(val document: DrawingDocument, val camera: Camera)

    private val DEFAULT_COLOR = (0xFF shl 24) or 0x16181D

    /**
     * ARGB read that tolerates UNSIGNED 0..4294967295 encodings (e.g. from
     * non-app tools): JVM double->int conversion saturates out-of-range
     * values to 0x7FFFFFFF, which would silently white out colors, so
     * values above Int.MAX_VALUE wrap into the signed ARGB range first.
     */
    private fun argbOf(d: Double?, fallback: Int): Int {
        if (d == null) return fallback
        return if (d >= 2147483648.0 && d < 4294967296.0) {
            (d - 4294967296.0).toInt()
        } else {
            d.toInt()
        }
    }

    fun toJson(document: DrawingDocument, camera: Camera): String = buildString {
        append("{\"version\":3")
        append(",\"camera\":")
        appendCameraJson(this, camera)
        append(",\"activeLayer\":").append(document.activeLayerIndex)
        append(",\"levels\":[")
        document.levelTree.allLevels().forEachIndexed { li, lvl ->
            if (li > 0) append(",")
            appendLevelJson(this, lvl)
        }
        append("]")
        append(",\"layers\":[")
        document.layers.forEachIndexed { li, layer ->
            if (li > 0) append(",")
            append("{\"name\":\"").append(escape(layer.name))
            append("\",\"visible\":").append(layer.isVisible)
            append(",\"opacity\":").append(layer.opacity)
            // P2.5: layer lock + blend (absent in pre-P2 v3 files ->
            // locked=false, blend=NORMAL on read; lossless migration)
            append(",\"locked\":").append(layer.locked)
            append(",\"blend\":\"").append(layer.blend.name).append("\"")
            if (layer.alphaLock) append(",\"alphaLock\":true")
            if (layer.clippingMask) append(",\"clippingMask\":true")
            append(",\"images\":[")
            layer.images.forEachIndexed { ii, img ->
                if (ii > 0) append(",")
                append("{\"path\":\"").append(escape(img.path))
                append("\",\"x\":").append(img.x)
                append(",\"y\":").append(img.y)
                append(",\"w\":").append(img.w)
                append(",\"h\":").append(img.h)
                append(",\"level\":").append(img.levelId)
                // P4.2/P4.3: image v2 fields — emitted only when non-default
                // so pre-P4 files round-trip byte-identically. The DISPLAY
                // filter is UI-state and deliberately NOT serialized.
                if (img.alpha != 1f) append(",\"alpha\":").append(img.alpha)
                if (img.locked) append(",\"locked\":").append(img.locked)
                if (img.rotation != 0f) append(",\"rot\":").append(img.rotation)
                if (img.flipH) append(",\"flipH\":true")
                append("}")
            }
            append("],\"strokes\":[")
            layer.strokes.forEachIndexed { si, stroke ->
                if (si > 0) append(",")
                appendStrokeJson(this, stroke)
            }
            append("]")
            // P3.1: parametric shapes (absent in pre-P3 files -> none)
            if (layer.shapes.isNotEmpty()) {
                append(",\"shapes\":[")
                layer.shapes.forEachIndexed { si, sh ->
                    if (si > 0) append(",")
                    appendShapeJson(this, sh)
                }
                append("]")
            }
            // P3.3: smudge gestures (absent in pre-P3 files -> none)
            if (layer.smudges.isNotEmpty()) {
                append(",\"smudges\":[")
                layer.smudges.forEachIndexed { si, sm ->
                    if (si > 0) append(",")
                    appendSmudgeJson(this, sm)
                }
                append("]")
            }
            append("}")
        }
        append("]")
        append(",\"bookmarks\":[")
        document.bookmarks.forEachIndexed { bi, b ->
            if (bi > 0) append(",")
            append("{\"worldX\":").append(b.worldX)
            append(",\"worldY\":").append(b.worldY)
            append(",\"scale\":").append(b.scale)
            append(",\"label\":\"").append(escape(b.label))
            append("\",\"levelId\":").append(b.levelId).append("}")
        }
        append("]}")
    }

    internal fun appendCameraJson(sb: StringBuilder, camera: Camera) {
        sb.append("{\"levelId\":").append(camera.level.id)
        sb.append(",\"scale\":").append(camera.scale)
        sb.append(",\"transX\":").append(camera.transX)
        sb.append(",\"transY\":").append(camera.transY).append("}")
    }

    internal fun appendLevelJson(sb: StringBuilder, lvl: ZoomLevel) {
        sb.append("{\"id\":").append(lvl.id)
        sb.append(",\"parentId\":").append(lvl.parent?.id ?: -1L)
        sb.append(",\"originX\":").append(lvl.originX)
        sb.append(",\"originY\":").append(lvl.originY)
        sb.append(",\"scaleToParent\":").append(lvl.scaleToParent).append("}")
    }

    internal fun appendStrokeJson(sb: StringBuilder, stroke: StrokeData) {
        sb.append("{\"brush\":{\"width\":").append(stroke.brush.baseWidthWorld)
        sb.append(",\"response\":").append(stroke.brush.pressureResponse)
        sb.append(",\"minRatio\":").append(stroke.brush.minWidthRatio)
        sb.append(",\"color\":").append(stroke.brush.color)
        sb.append(",\"opacity\":").append(stroke.brush.opacity)
        sb.append(",\"pOpacity\":").append(stroke.brush.pressureOpacity)
        sb.append(",\"minOp\":").append(stroke.brush.minOpacity)
        sb.append(",\"stampShape\":\"").append(stroke.brush.stampShape.name).append("\"")
        sb.append(",\"stampFlipX\":").append(stroke.brush.stampFlipX)
        sb.append(",\"stampFlipY\":").append(stroke.brush.stampFlipY)
        if (stroke.brush.angleDeg != 0f) sb.append(",\"angle\":").append(stroke.brush.angleDeg)
        if (stroke.brush.dashOn != 0f) sb.append(",\"dashOn\":").append(stroke.brush.dashOn)
        if (stroke.brush.dashOff != 0f) sb.append(",\"dashOff\":").append(stroke.brush.dashOff)
        if (stroke.brush.scatterWorld != 0f) sb.append(",\"scatter\":").append(stroke.brush.scatterWorld)
        if (stroke.brush.spacingWorld != 0f) sb.append(",\"spacing\":").append(stroke.brush.spacingWorld)
        if (stroke.brush.erase) sb.append(",\"erase\":true")
        // Custom Brush Studio extended fields (emitted only when non-default for byte stability)
        val b = stroke.brush
        if (b.flow != 1f) sb.append(",\"flow\":").append(b.flow)
        if (b.hardness != 1f) sb.append(",\"hardness\":").append(b.hardness)
        if (b.roundness != 1f) sb.append(",\"roundness\":").append(b.roundness)
        if (b.rotationJitterDeg != 0f) sb.append(",\"rotJitter\":").append(b.rotationJitterDeg)
        if (b.followDirection) sb.append(",\"followDir\":true")
        if (b.streamline != 0f) sb.append(",\"streamline\":").append(b.streamline)
        if (b.grainTexture != GrainTexture.NONE) sb.append(",\"grain\":\"").append(b.grainTexture.name).append("\"")
        if (b.grainScale != 1f) sb.append(",\"grainScale\":").append(b.grainScale)
        if (b.grainDepth != 0f) sb.append(",\"grainDepth\":").append(b.grainDepth)
        if (b.grainContrast != 1f) sb.append(",\"grainContrast\":").append(b.grainContrast)
        if (!b.grainWorldSpace) sb.append(",\"grainWorld\":false")
        if (b.taperStart != 0f) sb.append(",\"taperStart\":").append(b.taperStart)
        if (b.taperEnd != 0f) sb.append(",\"taperEnd\":").append(b.taperEnd)
        if (b.tipSharpness != 0.5f) sb.append(",\"tipSharp\":").append(b.tipSharpness)
        if (b.wetMix != 0f) sb.append(",\"wetMix\":").append(b.wetMix)
        if (b.paintLoad != 1f) sb.append(",\"paintLoad\":").append(b.paintLoad)
        if (b.dilution != 0f) sb.append(",\"dilution\":").append(b.dilution)
        if (b.hueJitter != 0f) sb.append(",\"hueJ\":").append(b.hueJitter)
        if (b.saturationJitter != 0f) sb.append(",\"satJ\":").append(b.saturationJitter)
        if (b.brightnessJitter != 0f) sb.append(",\"briJ\":").append(b.brightnessJitter)
        if (b.glazeMode) sb.append(",\"glaze\":true")
        if (!b.sizeCurve.isLinear()) sb.append(",\"sizeCurve\":\"").append(b.sizeCurve.toCompactString()).append("\"")
        if (!b.opacityCurve.isLinear()) sb.append(",\"opCurve\":\"").append(b.opacityCurve.toCompactString()).append("\"")
        if (b.tiltToSize != 0f) sb.append(",\"tiltSize\":").append(b.tiltToSize)
        if (b.tiltToOpacity != 0f) sb.append(",\"tiltOp\":").append(b.tiltToOpacity)
        if (b.velocityToSize != 0f) sb.append(",\"velSize\":").append(b.velocityToSize)
        if (b.velocityToScatter != 0f) sb.append(",\"velScatter\":").append(b.velocityToScatter)
        if (b.customStampId.isNotEmpty()) sb.append(",\"stampId\":\"").append(escape(b.customStampId)).append("\"")
        sb.append("}")
        sb.append(",\"level\":").append(stroke.levelId)
        // P3.2: lazy-brush taper (absent in pre-P3 files -> 0)
        if (stroke.taper != 0f) sb.append(",\"taper\":").append(stroke.taper)
        if (stroke.isMaskErase) sb.append(",\"maskErase\":true")
        if (stroke.startCut) sb.append(",\"startCut\":true")
        if (stroke.endCut) sb.append(",\"endCut\":true")
        if (stroke.arcOffset != 0f) sb.append(",\"arcOffset\":").append(stroke.arcOffset)
        if (stroke.renderSeed != 0x5EEDL) sb.append(",\"renderSeed\":").append(stroke.renderSeed)
        sb.append(",\"points\":[")
        stroke.points.forEachIndexed { pi, p ->
            if (pi > 0) sb.append(",")
            sb.append(p.x).append(",").append(p.y).append(",").append(p.pressure01)
        }
        sb.append("]}")
    }

    internal fun appendShapeJson(sb: StringBuilder, sh: ShapeData) {
        sb.append("{\"type\":\"").append(sh.type.name)
        sb.append("\",\"level\":").append(sh.levelId)
        sb.append(",\"x0\":").append(sh.x0)
        sb.append(",\"y0\":").append(sh.y0)
        sb.append(",\"x1\":").append(sh.x1)
        sb.append(",\"y1\":").append(sh.y1)
        sb.append(",\"fillOn\":").append(sh.fillOn)
        sb.append(",\"fillColor\":").append(sh.fillColor)
        sb.append(",\"outlineColor\":").append(sh.outlineColor)
        sb.append(",\"outlineWidth\":").append(sh.outlineWidthWorld)
        sb.append(",\"round\":").append(sh.cornerRoundness)
        sb.append(",\"count\":").append(sh.pointCount).append("}")
    }

    internal fun appendSmudgeJson(sb: StringBuilder, sm: SmudgeData) {
        sb.append("{\"level\":").append(sm.levelId)
        sb.append(",\"stamps\":[")
        sm.stamps.forEachIndexed { ti, st ->
            if (ti > 0) sb.append(",")
            sb.append(st.x).append(",").append(st.y).append(",")
            sb.append(st.radius).append(",").append(st.color).append(",")
            sb.append(st.alpha)
        }
        sb.append("]}")
    }

    private fun escape(s: String): String = buildString {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c.code < 32) append("\\u" + c.code.toString(16).padStart(4, '0')) else append(c)
        }
    }

    internal fun parseJsonObject(text: String): Map<*, *> {
        if (text.length > 64 * 1024 * 1024) throw JsonError("Document exceeds 64 MiB limit")
        val parsed = Parser(text).document()
        return parsed as? Map<*, *> ?: throw JsonError("root is not a JSON object")
    }

    fun fromJson(text: String): SessionData {
        val root = parseJsonObject(text)
        if ((root["version"] as? Double ?: 1.0) > 3.0) throw JsonError("newer document version")

        DocumentValidation.check(root)
        val doc = DrawingDocument()

        // ----- levels (absent in v1/v2 => single root level: migration) -----
        doc.levelTree.clear()
        parseLevelsList(root["levels"] as? List<*>, doc.levelTree)

        // ----- camera (levelId absent in v1/v2 => root) -----
        val camMap = root["camera"] as? Map<*, *> ?: throw JsonError("missing camera object")
        val camera = parseCameraMap(camMap, doc.levelTree)

        doc.layers.clear()
        (root["layers"] as? List<*>)?.forEach { layerAny ->
            val lm = layerAny as? Map<*, *> ?: return@forEach
            val layer = LayerData(name = lm["name"] as? String ?: "Layer")
            layer.isVisible = lm["visible"] as? Boolean ?: true
            layer.opacity = (lm["opacity"] as? Double ?: 1.0).toFloat()
            // P2.5: lock + blend; absent fields default (pre-P2 v3 files)
            layer.locked = lm["locked"] as? Boolean ?: false
            layer.blend = LayerBlend.fromName(lm["blend"] as? String)
            layer.alphaLock = lm["alphaLock"] as? Boolean ?: false
            layer.clippingMask = lm["clippingMask"] as? Boolean ?: false
            (lm["images"] as? List<*>)?.forEach { imgAny ->
                val im = imgAny as? Map<*, *> ?: return@forEach
                val path = im["path"] as? String ?: return@forEach
                layer.images.add(
                    PlacedImage(
                        path,
                        (im["x"] as? Double ?: 0.0).toFloat(),
                        (im["y"] as? Double ?: 0.0).toFloat(),
                        (im["w"] as? Double ?: 100.0).toFloat(),
                        (im["h"] as? Double ?: 100.0).toFloat(),
                        (im["level"] as? Double ?: ZoomLevels.ROOT_ID.toDouble()).toLong(),
                        // P4.2/P4.3: absent in pre-P4 files -> defaults
                        // (alpha 1, unlocked, unrotated) — lossless migration
                        (im["alpha"] as? Double ?: 1.0).toFloat().coerceIn(0f, 1f),
                        im["locked"] as? Boolean ?: false,
                        (im["rot"] as? Double ?: 0.0).toFloat(),
                    ).also { it.flipH = im["flipH"] as? Boolean ?: false }
                )
            }
            (lm["strokes"] as? List<*>)?.forEach { strokeAny ->
                val sm = strokeAny as? Map<*, *> ?: return@forEach
                parseStrokeMap(sm)?.let { layer.strokes.add(it) }
            }
            // P3.1: parametric shapes; unknown type names are SKIPPED so a
            // newer session degrades gracefully instead of failing to load
            (lm["shapes"] as? List<*>)?.forEach { shAny ->
                val shm = shAny as? Map<*, *> ?: return@forEach
                parseShapeMap(shm)?.let { layer.shapes.add(it) }
            }
            // P3.3: smudge gestures; malformed stamp rows are dropped
            (lm["smudges"] as? List<*>)?.forEach { smAny ->
                val smm = smAny as? Map<*, *> ?: return@forEach
                parseSmudgeMap(smm)?.let { layer.smudges.add(it) }
            }
            doc.layers.add(layer)
        }
        (root["bookmarks"] as? List<*>)?.forEach { bAny ->
            val bm = bAny as? Map<*, *> ?: return@forEach
            doc.bookmarks.add(
                Bookmark(
                    worldX = (bm["worldX"] as? Double ?: 0.0).toFloat(),
                    worldY = (bm["worldY"] as? Double ?: 0.0).toFloat(),
                    scale = (bm["scale"] as? Double ?: 1.0).toFloat(),
                    label = bm["label"] as? String ?: "",
                    levelId = (bm["levelId"] as? Double ?: ZoomLevels.ROOT_ID.toDouble()).toLong(),
                )
            )
        }
        val maxIndex = (doc.layers.size - 1).coerceAtLeast(0)
        doc.activeLayerIndex =
            ((root["activeLayer"] as? Double)?.toInt() ?: maxIndex).coerceIn(0, maxIndex)
        doc.reindex()
        return SessionData(doc, camera)
    }

    internal fun parseLevelsList(levels: List<*>?, tree: LevelTree) {
        levels?.forEach { lvlAny ->
            val lm = lvlAny as? Map<*, *> ?: return@forEach
            val id = (lm["id"] as? Double ?: return@forEach).toLong()
            val parentId = (lm["parentId"] as? Double)?.toLong() ?: -1L
            val levelScale = (lm["scaleToParent"] as? Double ?: ZoomLevels.THRESHOLD.toDouble()).toFloat()
            if (!levelScale.isFinite() || (id != ZoomLevels.ROOT_ID && levelScale <= 1f))
                throw JsonError("invalid zoom level scale")
            tree.attach(
                id,
                parentId,
                (lm["originX"] as? Double ?: 0.0).toFloat(),
                (lm["originY"] as? Double ?: 0.0).toFloat(),
                levelScale,
            )
        }
    }

    internal fun parseCameraMap(camMap: Map<*, *>, tree: LevelTree): Camera {
        val camLevelId = (camMap["levelId"] as? Double ?: ZoomLevels.ROOT_ID.toDouble()).toLong()
        val camera = Camera(
            scale = (camMap["scale"] as? Double ?: 1.0).toFloat(),
            transX = (camMap["transX"] as? Double ?: 0.0).toFloat(),
            transY = (camMap["transY"] as? Double ?: 0.0).toFloat(),
            level = tree.byId(camLevelId) ?: tree.root,
        )
        if (!camera.scale.isFinite() || camera.scale <= 0f ||
            !camera.transX.isFinite() || !camera.transY.isFinite()) throw JsonError("invalid camera")
        return camera
    }

    internal fun parseStrokeMap(sm: Map<*, *>): StrokeData? {
        val bm = sm["brush"] as? Map<*, *>
        val brush = BrushSpec(
            baseWidthWorld = (bm?.get("width") as? Double ?: 6.0).toFloat(),
            pressureResponse = (bm?.get("response") as? Double ?: 2.0).toFloat(),
            minWidthRatio = (bm?.get("minRatio") as? Double ?: 0.15).toFloat(),
            color = argbOf(bm?.get("color") as? Double, DEFAULT_COLOR),
            opacity = (bm?.get("opacity") as? Double ?: 1.0).toFloat(),
            angleDeg = (bm?.get("angle") as? Double ?: 0.0).toFloat(),
            dashOn = (bm?.get("dashOn") as? Double ?: 0.0).toFloat(),
            dashOff = (bm?.get("dashOff") as? Double ?: 0.0).toFloat(),
            scatterWorld = (bm?.get("scatter") as? Double ?: 0.0).toFloat(),
            spacingWorld = (bm?.get("spacing") as? Double ?: 0.0).toFloat(),
            erase = bm?.get("erase") as? Boolean ?: false,
            // P1.2 fields; absent in older files -> plain opacity brushes
            pressureOpacity = bm?.get("pOpacity") as? Boolean ?: false,
            stampFlipX = bm?.get("stampFlipX") as? Boolean ?: false,
            stampFlipY = bm?.get("stampFlipY") as? Boolean ?: false,
            stampShape = StampShape.values().firstOrNull { it.name == bm?.get("stampShape") } ?: StampShape.ROUND,
            minOpacity = (bm?.get("minOp") as? Double ?: BrushSpec.DEFAULT_MIN_OPACITY.toDouble()).toFloat(),
            flow = (bm?.get("flow") as? Double ?: 1.0).toFloat().coerceIn(0.02f, 1f),
            hardness = (bm?.get("hardness") as? Double ?: 1.0).toFloat().coerceIn(0f, 1f),
            roundness = (bm?.get("roundness") as? Double ?: 1.0).toFloat().coerceIn(0.1f, 1f),
            rotationJitterDeg = (bm?.get("rotJitter") as? Double ?: 0.0).toFloat().coerceIn(0f, 360f),
            followDirection = bm?.get("followDir") as? Boolean ?: false,
            streamline = (bm?.get("streamline") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            grainTexture = GrainTexture.fromName(bm?.get("grain") as? String),
            grainScale = (bm?.get("grainScale") as? Double ?: 1.0).toFloat().coerceIn(0.25f, 4f),
            grainDepth = (bm?.get("grainDepth") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            grainContrast = (bm?.get("grainContrast") as? Double ?: 1.0).toFloat().coerceIn(0.2f, 2.5f),
            grainWorldSpace = bm?.get("grainWorld") as? Boolean ?: true,
            taperStart = (bm?.get("taperStart") as? Double ?: 0.0).toFloat().coerceIn(0f, 0.5f),
            taperEnd = (bm?.get("taperEnd") as? Double ?: 0.0).toFloat().coerceIn(0f, 0.5f),
            tipSharpness = (bm?.get("tipSharp") as? Double ?: 0.5).toFloat().coerceIn(0f, 1f),
            wetMix = (bm?.get("wetMix") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            paintLoad = (bm?.get("paintLoad") as? Double ?: 1.0).toFloat().coerceIn(0f, 1f),
            dilution = (bm?.get("dilution") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            hueJitter = (bm?.get("hueJ") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            saturationJitter = (bm?.get("satJ") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            brightnessJitter = (bm?.get("briJ") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            glazeMode = bm?.get("glaze") as? Boolean ?: false,
            sizeCurve = DynamicsCurve.fromCompactString(bm?.get("sizeCurve") as? String),
            opacityCurve = DynamicsCurve.fromCompactString(bm?.get("opCurve") as? String),
            tiltToSize = (bm?.get("tiltSize") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            tiltToOpacity = (bm?.get("tiltOp") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            velocityToSize = (bm?.get("velSize") as? Double ?: 0.0).toFloat().coerceIn(-1f, 1f),
            velocityToScatter = (bm?.get("velScatter") as? Double ?: 0.0).toFloat().coerceIn(0f, 1f),
            customStampId = bm?.get("stampId") as? String ?: "",
        )
        val stroke = StrokeData(brush = brush)
        stroke.levelId = (sm["level"] as? Double ?: ZoomLevels.ROOT_ID.toDouble()).toLong()
        stroke.taper = (sm["taper"] as? Double ?: 0.0).toFloat()
        stroke.isMaskErase = sm["maskErase"] as? Boolean ?: false
        stroke.startCut = sm["startCut"] as? Boolean ?: false
        stroke.endCut = sm["endCut"] as? Boolean ?: false
        stroke.arcOffset = (sm["arcOffset"] as? Double ?: 0.0).toFloat().coerceAtLeast(0f)
        stroke.renderSeed = (sm["renderSeed"] as? Double)?.toLong() ?: 0x5EEDL
        val pts = sm["points"] as? List<*> ?: emptyList<Any?>()
        var k = 0
        while (k + 3 <= pts.size) {
            stroke.addPoint(
                StrokePoint(
                    (pts[k] as? Double ?: 0.0).toFloat(),
                    (pts[k + 1] as? Double ?: 0.0).toFloat(),
                    (pts[k + 2] as? Double ?: 0.0).toFloat(),
                )
            )
            k += 3
        }
        return if (stroke.points.isNotEmpty()) stroke else null
    }

    internal fun parseShapeMap(shm: Map<*, *>): ShapeData? {
        val type = ShapeType.fromName(shm["type"] as? String) ?: return null
        val shape = ShapeData(
            type,
            (shm["level"] as? Double ?: ZoomLevels.ROOT_ID.toDouble()).toLong(),
        )
        shape.setAnchors(
            (shm["x0"] as? Double ?: 0.0).toFloat(),
            (shm["y0"] as? Double ?: 0.0).toFloat(),
            (shm["x1"] as? Double ?: 0.0).toFloat(),
            (shm["y1"] as? Double ?: 0.0).toFloat(),
        )
        shape.fillOn = shm["fillOn"] as? Boolean ?: true
        shape.fillColor = argbOf(shm["fillColor"] as? Double, 0xFF2E66F6.toInt())
        shape.outlineColor = argbOf(shm["outlineColor"] as? Double, 0xFF16181D.toInt())
        shape.outlineWidthWorld = (shm["outlineWidth"] as? Double ?: 4.0).toFloat()
        shape.cornerRoundness = (shm["round"] as? Double ?: 0.25).toFloat()
        shape.pointCount = (shm["count"] as? Double ?: 5.0).toInt().coerceAtLeast(3)
        return shape
    }

    internal fun parseSmudgeMap(smm: Map<*, *>): SmudgeData? {
        val smudge = SmudgeData(
            (smm["level"] as? Double ?: ZoomLevels.ROOT_ID.toDouble()).toLong()
        )
        val stamps = smm["stamps"] as? List<*> ?: emptyList<Any?>()
        var k = 0
        while (k + 5 <= stamps.size) {
            smudge.stamps.add(
                StampData(
                    (stamps[k] as? Double ?: 0.0).toFloat(),
                    (stamps[k + 1] as? Double ?: 0.0).toFloat(),
                    (stamps[k + 2] as? Double ?: 0.0).toFloat(),
                    argbOf(stamps[k + 3] as? Double, 0),
                    (stamps[k + 4] as? Double ?: 1.0).toFloat().coerceIn(0f, 1f),
                )
            )
            k += 5
        }
        return if (smudge.stamps.isNotEmpty()) smudge else null
    }

    // ---------------- iterative explicit-stack JSON parser ----------------
    private class Parser(private val s: String) {
        private var i = 0
        private var tokens = 0

        private sealed interface Frame {
            class ArrFrame(val list: MutableList<Any?> = mutableListOf()) : Frame
            class ObjFrame(
                val map: LinkedHashMap<String, Any?> = LinkedHashMap(),
                var pendingKey: String? = null,
            ) : Frame
        }

        fun document(): Any? {
            val result = value()
            ws()
            if (i != s.length) fail("trailing data")
            return result
        }

        fun value(): Any? {
            val stack = ArrayDeque<Frame>()
            while (true) {
                ws()
                if (i >= s.length) fail("unexpected end of input")
                if (++tokens > 4000000 || stack.size + 1 > 64) fail("Document complexity limit")
                val immediate: Any? = when (s[i]) {
                    '{' -> {
                        i++
                        ws()
                        if (i < s.length && s[i] == '}') {
                            i++
                            LinkedHashMap<String, Any?>()
                        } else {
                            val obj = Frame.ObjFrame()
                            ws()
                            val key = str()
                            ws()
                            if (i >= s.length || s[i] != ':') fail("expected ':'")
                            i++
                            if (obj.map.containsKey(key)) fail("Duplicate key")
                            obj.pendingKey = key
                            stack.addLast(obj)
                            continue
                        }
                    }
                    '[' -> {
                        i++
                        ws()
                        if (i < s.length && s[i] == ']') {
                            i++
                            mutableListOf<Any?>()
                        } else {
                            stack.addLast(Frame.ArrFrame())
                            continue
                        }
                    }
                    '\"' -> str()
                    't' -> { expect("true"); true }
                    'f' -> { expect("false"); false }
                    'n' -> { expect("null"); null }
                    else -> num()
                }

                var completed = immediate
                while (true) {
                    if (stack.isEmpty()) return completed
                    when (val top = stack.last()) {
                        is Frame.ArrFrame -> {
                            top.list.add(completed)
                            ws()
                            if (i < s.length && s[i] == ',') {
                                i++
                                break
                            }
                            if (i < s.length && s[i] == ']') {
                                i++
                                stack.removeLast()
                                completed = top.list
                                continue
                            }
                            fail("expected ',' or ']'")
                        }
                        is Frame.ObjFrame -> {
                            val k = top.pendingKey ?: fail("expected key")
                            top.pendingKey = null
                            top.map[k] = completed
                            ws()
                            if (i < s.length && s[i] == ',') {
                                i++
                                ws()
                                val nextKey = str()
                                ws()
                                if (i >= s.length || s[i] != ':') fail("expected ':'")
                                i++
                                if (top.map.containsKey(nextKey)) fail("Duplicate key")
                                top.pendingKey = nextKey
                                break
                            }
                            if (i < s.length && s[i] == '}') {
                                i++
                                stack.removeLast()
                                completed = top.map
                                continue
                            }
                            fail("expected ',' or '}'")
                        }
                    }
                }
            }
        }

        private fun ws() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun fail(msg: String): Nothing = throw JsonError(msg + " (at " + i + ")")

        private fun expect(word: String) {
            if (!s.startsWith(word, i)) fail("expected '" + word + "'")
            i += word.length
        }

        private fun str(): String {
            if (i >= s.length || s[i] != '\"') fail("expected string")
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i]
                if (c == '\"') { i++; return sb.toString() }
                if (c == '\\') {
                    i++
                    if (i >= s.length) fail("unterminated escape")
                    when (s[i]) {
                        '\"' -> sb.append('\"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'b' -> sb.append('\b')
                        'u' -> {
                            if (i + 4 >= s.length) fail("short unicode escape")
                            val code = s.substring(i + 1, i + 5).toIntOrNull(16) ?: fail("bad unicode escape")
                            sb.append(code.toChar())
                            i += 4
                        }
                        'f' -> sb.append('')
                        else -> fail("bad escape")
                    }
                    i++
                } else {
                    sb.append(c)
                    i++
                }
            }
            fail("unterminated string")
        }

        private fun num(): Double {
            val start = i
            while (i < s.length) {
                val c = s[i]
                if (!(c.isDigit() || c == '.' || c == '-' || c == '+' || c == 'e' || c == 'E')) break
                i++
            }
            if (i == start) fail("bad number")
            return try {
                s.substring(start, i).toDouble().also { if (!it.isFinite()) fail("non-finite number") }
            } catch (e: NumberFormatException) {
                fail("bad number")
            }
        }
    }
}
