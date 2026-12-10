package com.example.zoomart.model

import kotlin.math.abs

/** Sketchbook-inspired brush drawer categories. */
enum class BrushCategory(val displayName: String, val shortLabel: String) {
    PENCILS("Primary / Pencils", "Pencil"),
    MARKERS("Markers", "Marker"),
    AIRBRUSH_PAINT("Airbrushes & Paint", "Paint"),
    SMUDGE_ERASE("Smudge, Blur & Erasers", "Smudge"),
    CUSTOM("Custom Brushes", "Custom");

    companion object {
        fun fromName(name: String?): BrushCategory =
            entries.firstOrNull { it.name == name } ?: CUSTOM
    }
}

/** Tool behavior bound to a brush preset. */
enum class PresetToolMode {
    DRAW, SMUDGE, BLUR, SHARPEN, ERASE;

    companion object {
        fun fromName(name: String?): PresetToolMode =
            entries.firstOrNull { it.name == name } ?: DRAW
    }
}

/** Seamless procedural grain/paper textures for the dual-texture stamp pipeline. */
enum class GrainTexture(val displayName: String) {
    NONE("None"),
    CANVAS("Canvas"),
    COLD_PRESS_WATERCOLOR("Cold Press Watercolor"),
    ROUGH_TOOTH("Rough Tooth"),
    MARKER_BLEED("Marker Bleed"),
    HALFTONE("Halftone");

    companion object {
        fun fromName(name: String?): GrainTexture =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

/**
 * Cubic Bezier dynamics response curve from (0, 0) through (x1, y1) and (x2, y2) to (1, 1).
 * Maps normalized stylus inputs (pressure, tilt, velocity) to brush size/opacity/flow/scatter.
 */
data class DynamicsCurve(
    val x1: Float = 0.25f,
    val y1: Float = 0.25f,
    val x2: Float = 0.75f,
    val y2: Float = 0.75f,
) {
    fun isLinear(): Boolean =
        abs(x1 - y1) < 0.01f && abs(x2 - y2) < 0.01f

    /** Evaluates y(t) for input t in [0..1] by solving Bezier x(u) = t. */
    fun evaluate(t: Float): Float {
        val xTarget = t.coerceIn(0f, 1f)
        if (xTarget <= 0f) return 0f
        if (xTarget >= 1f) return 1f
        if (isLinear()) return xTarget
        val cx1 = x1.coerceIn(0f, 1f)
        val cx2 = x2.coerceIn(0f, 1f)
        var lo = 0f
        var hi = 1f
        var u = xTarget
        for (i in 0 until 14) {
            val inv = 1f - u
            val bx = 3f * inv * inv * u * cx1 + 3f * inv * u * u * cx2 + u * u * u
            if (bx < xTarget) lo = u else hi = u
            u = 0.5f * (lo + hi)
        }
        val inv = 1f - u
        val by = 3f * inv * inv * u * y1.coerceIn(0f, 1f) +
            3f * inv * u * u * y2.coerceIn(0f, 1f) +
            u * u * u
        return by.coerceIn(0f, 1f)
    }

    fun toCompactString(): String = "$x1,$y1,$x2,$y2"

    companion object {
        val LINEAR = DynamicsCurve(0.25f, 0.25f, 0.75f, 0.75f)
        val SOFT_TOUCH = DynamicsCurve(0.15f, 0.55f, 0.45f, 0.90f)
        val FIRM_PRESS = DynamicsCurve(0.55f, 0.10f, 0.85f, 0.45f)
        val S_CURVE = DynamicsCurve(0.42f, 0.05f, 0.58f, 0.95f)

        fun fromCompactString(s: String?): DynamicsCurve {
            if (s.isNullOrBlank()) return LINEAR
            val parts = s.split(",")
            if (parts.size != 4) return LINEAR
            val a = parts[0].toFloatOrNull() ?: return LINEAR
            val b = parts[1].toFloatOrNull() ?: return LINEAR
            val c = parts[2].toFloatOrNull() ?: return LINEAR
            val d = parts[3].toFloatOrNull() ?: return LINEAR
            return DynamicsCurve(
                a.coerceIn(0f, 1f),
                b.coerceIn(0f, 1f),
                c.coerceIn(0f, 1f),
                d.coerceIn(0f, 1f),
            )
        }
    }
}

/**
 * Serializable Brush Preset wrapping a parametric [BrushSpec] with Sketchbook
 * category metadata, tool mode, and JSON import/export support.
 */
data class BrushPreset(
    val id: String,
    val name: String,
    val category: BrushCategory,
    val toolMode: PresetToolMode = PresetToolMode.DRAW,
    val spec: BrushSpec,
    val description: String = "",
    val builtIn: Boolean = true,
) {
    fun toJson(): String = BrushPresetCodec.toJson(this)

    companion object {
        fun fromJson(json: String): BrushPreset? = BrushPresetCodec.fromJson(json)
        fun listToJson(presets: List<BrushPreset>): String = BrushPresetCodec.listToJson(presets)
        fun listFromJson(json: String): List<BrushPreset> = BrushPresetCodec.listFromJson(json)
    }
}

/** Dependency-free JSON serializer/parser for [BrushPreset] import/export and persistence. */
object BrushPresetCodec {

    fun toJson(preset: BrushPreset): String = buildString {
        val s = preset.spec
        append("{\"id\":\"").append(escape(preset.id))
        append("\",\"name\":\"").append(escape(preset.name))
        append("\",\"category\":\"").append(preset.category.name)
        append("\",\"toolMode\":\"").append(preset.toolMode.name)
        append("\",\"description\":\"").append(escape(preset.description))
        append("\",\"builtIn\":").append(preset.builtIn)
        append(",\"spec\":{")
        append("\"baseWidthWorld\":").append(s.baseWidthWorld)
        append(",\"pressureResponse\":").append(s.pressureResponse)
        append(",\"minWidthRatio\":").append(s.minWidthRatio)
        append(",\"color\":").append(s.color)
        append(",\"opacity\":").append(s.opacity)
        append(",\"flow\":").append(s.flow)
        append(",\"hardness\":").append(s.hardness)
        append(",\"roundness\":").append(s.roundness)
        append(",\"angleDeg\":").append(s.angleDeg)
        append(",\"dashOn\":").append(s.dashOn)
        append(",\"dashOff\":").append(s.dashOff)
        append(",\"scatterWorld\":").append(s.scatterWorld)
        append(",\"spacingWorld\":").append(s.spacingWorld)
        append(",\"rotationJitterDeg\":").append(s.rotationJitterDeg)
        append(",\"followDirection\":").append(s.followDirection)
        append(",\"streamline\":").append(s.streamline)
        append(",\"pressureOpacity\":").append(s.pressureOpacity)
        append(",\"minOpacity\":").append(s.minOpacity)
        append(",\"stampShape\":\"").append(s.stampShape.name).append("\"")
        append(",\"stampFlipX\":").append(s.stampFlipX)
        append(",\"stampFlipY\":").append(s.stampFlipY)
        append(",\"erase\":").append(s.erase)
        append(",\"grainTexture\":\"").append(s.grainTexture.name).append("\"")
        append(",\"grainScale\":").append(s.grainScale)
        append(",\"grainDepth\":").append(s.grainDepth)
        append(",\"grainContrast\":").append(s.grainContrast)
        append(",\"grainWorldSpace\":").append(s.grainWorldSpace)
        append(",\"taperStart\":").append(s.taperStart)
        append(",\"taperEnd\":").append(s.taperEnd)
        append(",\"tipSharpness\":").append(s.tipSharpness)
        append(",\"wetMix\":").append(s.wetMix)
        append(",\"paintLoad\":").append(s.paintLoad)
        append(",\"dilution\":").append(s.dilution)
        append(",\"hueJitter\":").append(s.hueJitter)
        append(",\"saturationJitter\":").append(s.saturationJitter)
        append(",\"brightnessJitter\":").append(s.brightnessJitter)
        append(",\"glazeMode\":").append(s.glazeMode)
        append(",\"sizeCurve\":\"").append(s.sizeCurve.toCompactString()).append("\"")
        append(",\"opacityCurve\":\"").append(s.opacityCurve.toCompactString()).append("\"")
        append(",\"tiltToSize\":").append(s.tiltToSize)
        append(",\"tiltToOpacity\":").append(s.tiltToOpacity)
        append(",\"velocityToSize\":").append(s.velocityToSize)
        append(",\"velocityToScatter\":").append(s.velocityToScatter)
        append(",\"customStampId\":\"").append(escape(s.customStampId)).append("\"")
        append("}}")
    }

    fun listToJson(presets: List<BrushPreset>): String = buildString {
        append("[")
        presets.forEachIndexed { idx, p ->
            if (idx > 0) append(",")
            append(toJson(p))
        }
        append("]")
    }

    fun fromJson(json: String): BrushPreset? = runCatching {
        val map = MiniJson(json).parseValue() as? Map<*, *> ?: return null
        parseMap(map)
    }.getOrNull()

    fun listFromJson(json: String): List<BrushPreset> = runCatching {
        val list = MiniJson(json).parseValue() as? List<*> ?: return emptyList()
        list.mapNotNull { (it as? Map<*, *>)?.let(::parseMap) }
    }.getOrDefault(emptyList())

    private fun parseMap(m: Map<*, *>): BrushPreset? {
        val id = m["id"] as? String ?: return null
        val name = m["name"] as? String ?: "Custom Brush"
        val sm = m["spec"] as? Map<*, *> ?: emptyMap<String, Any?>()
        val colorVal = sm["color"] as? Double
        val colorInt = if (colorVal == null) {
            (0xFF shl 24) or 0x16181D
        } else if (colorVal >= 2147483648.0 && colorVal < 4294967296.0) {
            (colorVal - 4294967296.0).toInt()
        } else {
            colorVal.toInt()
        }
        val spec = BrushSpec(
            baseWidthWorld = num(sm["baseWidthWorld"], 6f).coerceIn(0.5f, 300f),
            pressureResponse = num(sm["pressureResponse"], 2f).coerceIn(0f, 5f),
            minWidthRatio = num(sm["minWidthRatio"], 0.15f).coerceIn(0f, 1f),
            color = colorInt,
            opacity = num(sm["opacity"], 1f).coerceIn(0.01f, 1f),
            angleDeg = num(sm["angleDeg"], 0f),
            dashOn = num(sm["dashOn"], 0f).coerceAtLeast(0f),
            dashOff = num(sm["dashOff"], 0f).coerceAtLeast(0f),
            scatterWorld = num(sm["scatterWorld"], 0f).coerceAtLeast(0f),
            spacingWorld = num(sm["spacingWorld"], 0f).coerceAtLeast(0f),
            pressureOpacity = sm["pressureOpacity"] as? Boolean ?: false,
            minOpacity = num(sm["minOpacity"], BrushSpec.DEFAULT_MIN_OPACITY).coerceIn(0f, 1f),
            stampShape = StampShape.entries.firstOrNull { it.name == sm["stampShape"] } ?: StampShape.ROUND,
            stampFlipX = sm["stampFlipX"] as? Boolean ?: false,
            stampFlipY = sm["stampFlipY"] as? Boolean ?: false,
            erase = sm["erase"] as? Boolean ?: false,
            flow = num(sm["flow"], 1f).coerceIn(0.02f, 1f),
            hardness = num(sm["hardness"], 1f).coerceIn(0f, 1f),
            roundness = num(sm["roundness"], 1f).coerceIn(0.1f, 1f),
            rotationJitterDeg = num(sm["rotationJitterDeg"], 0f).coerceIn(0f, 360f),
            followDirection = sm["followDirection"] as? Boolean ?: false,
            streamline = num(sm["streamline"], 0f).coerceIn(0f, 1f),
            grainTexture = GrainTexture.fromName(sm["grainTexture"] as? String),
            grainScale = num(sm["grainScale"], 1f).coerceIn(0.25f, 4f),
            grainDepth = num(sm["grainDepth"], 0f).coerceIn(0f, 1f),
            grainContrast = num(sm["grainContrast"], 1f).coerceIn(0.2f, 2.5f),
            grainWorldSpace = sm["grainWorldSpace"] as? Boolean ?: true,
            taperStart = num(sm["taperStart"], 0f).coerceIn(0f, 0.5f),
            taperEnd = num(sm["taperEnd"], 0f).coerceIn(0f, 0.5f),
            tipSharpness = num(sm["tipSharpness"], 0.5f).coerceIn(0f, 1f),
            wetMix = num(sm["wetMix"], 0f).coerceIn(0f, 1f),
            paintLoad = num(sm["paintLoad"], 1f).coerceIn(0f, 1f),
            dilution = num(sm["dilution"], 0f).coerceIn(0f, 1f),
            hueJitter = num(sm["hueJitter"], 0f).coerceIn(0f, 1f),
            saturationJitter = num(sm["saturationJitter"], 0f).coerceIn(0f, 1f),
            brightnessJitter = num(sm["brightnessJitter"], 0f).coerceIn(0f, 1f),
            glazeMode = sm["glazeMode"] as? Boolean ?: false,
            sizeCurve = DynamicsCurve.fromCompactString(sm["sizeCurve"] as? String),
            opacityCurve = DynamicsCurve.fromCompactString(sm["opacityCurve"] as? String),
            tiltToSize = num(sm["tiltToSize"], 0f).coerceIn(0f, 1f),
            tiltToOpacity = num(sm["tiltToOpacity"], 0f).coerceIn(0f, 1f),
            velocityToSize = num(sm["velocityToSize"], 0f).coerceIn(-1f, 1f),
            velocityToScatter = num(sm["velocityToScatter"], 0f).coerceIn(0f, 1f),
            customStampId = sm["customStampId"] as? String ?: "",
        )
        return BrushPreset(
            id = id,
            name = name,
            category = BrushCategory.fromName(m["category"] as? String),
            toolMode = PresetToolMode.fromName(m["toolMode"] as? String),
            spec = spec,
            description = m["description"] as? String ?: "",
            builtIn = m["builtIn"] as? Boolean ?: false,
        )
    }

    private fun num(v: Any?, fallback: Float): Float = (v as? Double)?.toFloat()?.takeIf { it.isFinite() } ?: fallback

    private fun escape(s: String): String = buildString {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(c)
        }
    }

    private class MiniJson(private val s: String) {
        private var i = 0
        fun parseValue(): Any? {
            ws()
            if (i >= s.length) return null
            return when (s[i]) {
                '{' -> parseObj()
                '[' -> parseArr()
                '"' -> parseStr()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> parseNum()
            }
        }
        private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun parseObj(): Map<String, Any?> {
            i++; val out = LinkedHashMap<String, Any?>(); ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (i < s.length) {
                ws(); val k = parseStr(); ws()
                if (i < s.length && s[i] == ':') i++
                out[k] = parseValue(); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; break }
                break
            }
            return out
        }
        private fun parseArr(): List<Any?> {
            i++; val out = ArrayList<Any?>(); ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (i < s.length) {
                out.add(parseValue()); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; break }
                break
            }
            return out
        }
        private fun parseStr(): String {
            if (i >= s.length || s[i] != '"') return ""
            i++; val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                if (c == '"') return sb.toString()
                if (c == '\\' && i < s.length) {
                    when (val e = s[i++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        else -> sb.append(e)
                    }
                } else sb.append(c)
            }
            return sb.toString()
        }
        private fun parseNum(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in ".-+eE")) i++
            return s.substring(start, i).toDoubleOrNull() ?: 0.0
        }
    }
}

/**
 * Sketchbook-inspired categorized Brush Library containing Pencils/Pens,
 * Markers (including Copic-style glaze), Airbrushes & Paint, and Smudge/Blur/Erasers.
 */
object BrushLibraryCatalog {

    const val DEFAULT_PRESET_ID = "hb_pencil"

    val builtInPresets: List<BrushPreset> = listOf(
        // ==================== PRIMARY / PENCILS ====================
        BrushPreset(
            id = "technical_pencil",
            name = "Technical Pencil",
            category = BrushCategory.PENCILS,
            spec = BrushSpec(
                baseWidthWorld = 2.2f, pressureResponse = 0.8f, minWidthRatio = 0.72f,
                opacity = 0.88f, pressureOpacity = true, minOpacity = 0.25f,
                hardness = 0.95f, spacingWorld = 0.6f, grainTexture = GrainTexture.ROUGH_TOOTH,
                grainDepth = 0.35f, grainScale = 1.2f,
            ),
            description = "Crisp mechanical drafting lead with subtle paper tooth.",
        ),
        BrushPreset(
            id = "hb_pencil",
            name = "HB Pencil",
            category = BrushCategory.PENCILS,
            spec = BrushSpec(
                baseWidthWorld = 4.5f, pressureResponse = 1.1f, minWidthRatio = 0.55f,
                opacity = 0.78f, pressureOpacity = true, minOpacity = 0.16f,
                hardness = 0.82f, spacingWorld = 1.1f, scatterWorld = 0.45f,
                grainTexture = GrainTexture.ROUGH_TOOTH, grainDepth = 0.52f, grainScale = 1.0f,
                tiltToSize = 0.55f, tiltToOpacity = 0.25f,
            ),
            description = "Balanced everyday graphite sketch pencil with tilt shading.",
        ),
        BrushPreset(
            id = "2b_pencil",
            name = "2B Pencil",
            category = BrushCategory.PENCILS,
            spec = BrushSpec(
                baseWidthWorld = 7.5f, pressureResponse = 1.3f, minWidthRatio = 0.45f,
                opacity = 0.85f, pressureOpacity = true, minOpacity = 0.15f,
                hardness = 0.72f, spacingWorld = 1.4f, scatterWorld = 0.9f,
                grainTexture = GrainTexture.ROUGH_TOOTH, grainDepth = 0.65f, grainScale = 0.9f,
                tiltToSize = 0.7f,
            ),
            description = "Soft dark graphite for expressive value sketching.",
        ),
        BrushPreset(
            id = "charcoal",
            name = "Charcoal",
            category = BrushCategory.PENCILS,
            spec = BrushSpec(
                baseWidthWorld = 18f, pressureResponse = 1.2f, minWidthRatio = 0.4f,
                opacity = 0.82f, pressureOpacity = true, minOpacity = 0.12f,
                hardness = 0.62f, roundness = 0.68f, spacingWorld = 3.2f,
                scatterWorld = 3.2f, rotationJitterDeg = 45f,
                grainTexture = GrainTexture.ROUGH_TOOTH, grainDepth = 0.82f, grainContrast = 1.5f,
                tiltToSize = 0.8f,
            ),
            description = "Textured vine charcoal with heavy paper grain pickup.",
        ),
        BrushPreset(
            id = "pastel",
            name = "Pastel",
            category = BrushCategory.PENCILS,
            spec = BrushSpec(
                baseWidthWorld = 22f, pressureResponse = 1.0f, minWidthRatio = 0.55f,
                opacity = 0.72f, pressureOpacity = true, minOpacity = 0.18f,
                hardness = 0.68f, roundness = 0.75f, spacingWorld = 4f,
                scatterWorld = 2.8f, rotationJitterDeg = 30f,
                grainTexture = GrainTexture.CANVAS, grainDepth = 0.75f, grainContrast = 1.35f,
            ),
            description = "Chalky dry pastel stick over woven canvas tooth.",
        ),
        BrushPreset(
            id = "fountain_pen",
            name = "Fountain Pen",
            category = BrushCategory.PENCILS,
            spec = BrushSpec(
                baseWidthWorld = 7f, pressureResponse = 2.2f, minWidthRatio = 0.14f,
                opacity = 1f, angleDeg = 32f, streamline = 0.35f,
                taperStart = 0.08f, taperEnd = 0.14f, tipSharpness = 0.85f,
                sizeCurve = DynamicsCurve.S_CURVE,
            ),
            description = "Smooth calligraphic steel nib with responsive pressure swell.",
        ),
        BrushPreset(
            id = "ballpoint_pen",
            name = "Ballpoint Pen",
            category = BrushCategory.PENCILS,
            spec = BrushSpec(
                baseWidthWorld = 3.4f, pressureResponse = 1.4f, minWidthRatio = 0.52f,
                opacity = 0.92f, pressureOpacity = true, minOpacity = 0.35f,
                hardness = 0.92f, streamline = 0.15f,
            ),
            description = "Clean everyday ink rollerball with light-pressure shading.",
        ),
        BrushPreset(
            id = "inking_pen",
            name = "Inking Pen",
            category = BrushCategory.PENCILS,
            spec = BrushSpec(
                baseWidthWorld = 6.5f, pressureResponse = 2.6f, minWidthRatio = 0.06f,
                opacity = 1f, streamline = 0.45f,
                taperStart = 0.12f, taperEnd = 0.16f, tipSharpness = 0.95f,
                sizeCurve = DynamicsCurve.SOFT_TOUCH,
            ),
            description = "Tapered comic & manga G-pen for crisp lineart.",
        ),

        // ==================== MARKERS ====================
        BrushPreset(
            id = "chisel_marker",
            name = "Chisel Tip Marker",
            category = BrushCategory.MARKERS,
            spec = BrushSpec(
                baseWidthWorld = 26f, pressureResponse = 0.4f, minWidthRatio = 0.78f,
                opacity = 0.62f, angleDeg = 35f, roundness = 0.28f, hardness = 0.94f,
                stampShape = StampShape.CHISEL, spacingWorld = 2.8f,
                grainTexture = GrainTexture.MARKER_BLEED, grainDepth = 0.28f,
                glazeMode = true,
            ),
            description = "Angled broad chisel tip for architectural & product rendering.",
        ),
        BrushPreset(
            id = "fine_marker",
            name = "Fine Tip Marker",
            category = BrushCategory.MARKERS,
            spec = BrushSpec(
                baseWidthWorld = 8f, pressureResponse = 0.5f, minWidthRatio = 0.75f,
                opacity = 0.74f, hardness = 0.95f, spacingWorld = 1.6f,
                grainTexture = GrainTexture.MARKER_BLEED, grainDepth = 0.2f,
                glazeMode = true,
            ),
            description = "Precision bullet-nib marker with subtle alcohol feathering.",
        ),
        BrushPreset(
            id = "brush_marker",
            name = "Brush Marker",
            category = BrushCategory.MARKERS,
            spec = BrushSpec(
                baseWidthWorld = 18f, pressureResponse = 1.9f, minWidthRatio = 0.18f,
                opacity = 0.68f, hardness = 0.88f, spacingWorld = 2.2f,
                followDirection = true, streamline = 0.3f,
                taperStart = 0.08f, taperEnd = 0.14f,
                grainTexture = GrainTexture.MARKER_BLEED, grainDepth = 0.25f,
                glazeMode = true,
            ),
            description = "Flexible felt brush nib with smooth glazing overlap.",
        ),
        BrushPreset(
            id = "copic_blending_marker",
            name = "Copic Blending Marker",
            category = BrushCategory.MARKERS,
            spec = BrushSpec(
                baseWidthWorld = 24f, pressureResponse = 0.8f, minWidthRatio = 0.55f,
                opacity = 0.36f, flow = 0.48f, hardness = 0.86f, roundness = 0.42f,
                angleDeg = 28f, stampShape = StampShape.CHISEL, spacingWorld = 2.4f,
                grainTexture = GrainTexture.MARKER_BLEED, grainDepth = 0.32f,
                wetMix = 0.25f, glazeMode = true,
            ),
            description = "Alcohol glaze marker with true alpha-accumulation layering.",
        ),

        // ==================== AIRBRUSHES & PAINT ====================
        BrushPreset(
            id = "soft_airbrush",
            name = "Soft Airbrush",
            category = BrushCategory.AIRBRUSH_PAINT,
            spec = BrushSpec(
                baseWidthWorld = 56f, pressureResponse = 0.7f, minWidthRatio = 0.55f,
                opacity = 0.32f, flow = 0.35f, pressureOpacity = true, minOpacity = 0.06f,
                hardness = 0.08f, spacingWorld = 6f,
            ),
            description = "Ultra-smooth feathered airbrush for glows and gradients.",
        ),
        BrushPreset(
            id = "hard_airbrush",
            name = "Hard Airbrush",
            category = BrushCategory.AIRBRUSH_PAINT,
            spec = BrushSpec(
                baseWidthWorld = 34f, pressureResponse = 1.0f, minWidthRatio = 0.4f,
                opacity = 0.55f, flow = 0.6f, pressureOpacity = true, minOpacity = 0.12f,
                hardness = 0.62f, spacingWorld = 4f,
            ),
            description = "Focused airbrush with defined core and soft halo.",
        ),
        BrushPreset(
            id = "watercolor_wash",
            name = "Watercolor Wash",
            category = BrushCategory.AIRBRUSH_PAINT,
            spec = BrushSpec(
                baseWidthWorld = 38f, pressureResponse = 1.2f, minWidthRatio = 0.35f,
                opacity = 0.38f, flow = 0.55f, pressureOpacity = true, minOpacity = 0.14f,
                hardness = 0.42f, roundness = 0.78f, spacingWorld = 5f,
                scatterWorld = 2.4f, rotationJitterDeg = 25f,
                grainTexture = GrainTexture.COLD_PRESS_WATERCOLOR, grainDepth = 0.72f,
                grainContrast = 1.3f, wetMix = 0.45f, dilution = 0.65f, glazeMode = true,
            ),
            description = "Translucent cold-press pigment wash with organic edge bleed.",
        ),
        BrushPreset(
            id = "wet_oil_brush",
            name = "Wet Oil Brush",
            category = BrushCategory.AIRBRUSH_PAINT,
            spec = BrushSpec(
                baseWidthWorld = 28f, pressureResponse = 1.3f, minWidthRatio = 0.35f,
                opacity = 0.9f, flow = 0.82f, hardness = 0.76f, roundness = 0.55f,
                followDirection = true, spacingWorld = 3.2f,
                grainTexture = GrainTexture.CANVAS, grainDepth = 0.58f,
                wetMix = 0.62f, paintLoad = 0.85f, dilution = 0.25f,
                hueJitter = 0.02f, brightnessJitter = 0.05f,
            ),
            description = "Rich bristle oil brush with wet pigment pull and canvas tooth.",
        ),
        BrushPreset(
            id = "acrylic_flat",
            name = "Acrylic Flat",
            category = BrushCategory.AIRBRUSH_PAINT,
            spec = BrushSpec(
                baseWidthWorld = 26f, pressureResponse = 1.1f, minWidthRatio = 0.45f,
                opacity = 0.94f, flow = 0.9f, hardness = 0.85f, roundness = 0.36f,
                stampShape = StampShape.CHISEL, followDirection = true, spacingWorld = 3f,
                grainTexture = GrainTexture.CANVAS, grainDepth = 0.45f,
                wetMix = 0.32f, paintLoad = 0.95f,
            ),
            description = "Opaque flat-bristle acrylic brush for bold planes.",
        ),
        BrushPreset(
            id = "gouache",
            name = "Gouache",
            category = BrushCategory.AIRBRUSH_PAINT,
            spec = BrushSpec(
                baseWidthWorld = 24f, pressureResponse = 1.4f, minWidthRatio = 0.3f,
                opacity = 0.88f, flow = 0.85f, hardness = 0.78f, roundness = 0.65f,
                spacingWorld = 3.4f, rotationJitterDeg = 20f,
                grainTexture = GrainTexture.COLD_PRESS_WATERCOLOR, grainDepth = 0.48f,
                wetMix = 0.38f, dilution = 0.2f,
            ),
            description = "Matte velvety gouache with dry-edge paper grain.",
        ),
        BrushPreset(
            id = "palette_knife",
            name = "Palette Knife",
            category = BrushCategory.AIRBRUSH_PAINT,
            spec = BrushSpec(
                baseWidthWorld = 30f, pressureResponse = 0.8f, minWidthRatio = 0.6f,
                opacity = 0.96f, hardness = 0.96f, roundness = 0.18f,
                stampShape = StampShape.CHISEL, followDirection = true, spacingWorld = 2.6f,
                grainTexture = GrainTexture.CANVAS, grainDepth = 0.62f, grainContrast = 1.6f,
                wetMix = 0.72f, paintLoad = 0.75f,
            ),
            description = "Sharp impasto steel blade for scraping & blending thick paint.",
        ),

        // ==================== SMUDGE, BLUR & ERASERS ====================
        BrushPreset(
            id = "smear",
            name = "Smear",
            category = BrushCategory.SMUDGE_ERASE,
            toolMode = PresetToolMode.SMUDGE,
            spec = BrushSpec(
                baseWidthWorld = 36f, opacity = 0.72f, hardness = 0.45f,
                wetMix = 0.82f, spacingWorld = 4f,
            ),
            description = "Finger-style color pull that drags underlying strokes.",
        ),
        BrushPreset(
            id = "blend",
            name = "Blend",
            category = BrushCategory.SMUDGE_ERASE,
            toolMode = PresetToolMode.SMUDGE,
            spec = BrushSpec(
                baseWidthWorld = 46f, opacity = 0.48f, hardness = 0.18f,
                wetMix = 0.55f, spacingWorld = 5f,
            ),
            description = "Soft painterly transition blender for smooth gradients.",
        ),
        BrushPreset(
            id = "blur",
            name = "Blur",
            category = BrushCategory.SMUDGE_ERASE,
            toolMode = PresetToolMode.BLUR,
            spec = BrushSpec(
                baseWidthWorld = 48f, opacity = 0.34f, hardness = 0.12f,
                wetMix = 0.4f, spacingWorld = 6f,
            ),
            description = "Low-strength atmospheric softener for depth-of-field edges.",
        ),
        BrushPreset(
            id = "sharpen",
            name = "Sharpen",
            category = BrushCategory.SMUDGE_ERASE,
            toolMode = PresetToolMode.SHARPEN,
            spec = BrushSpec(
                baseWidthWorld = 26f, opacity = 0.55f, hardness = 0.88f,
                wetMix = 0.35f, spacingWorld = 3f,
            ),
            description = "Crisp edge-pull blender for tightening painted details.",
        ),
        BrushPreset(
            id = "hard_eraser",
            name = "Hard Eraser",
            category = BrushCategory.SMUDGE_ERASE,
            toolMode = PresetToolMode.ERASE,
            spec = BrushSpec(
                baseWidthWorld = 28f, pressureResponse = 0.6f, minWidthRatio = 0.6f,
                opacity = 1f, hardness = 0.96f, erase = true,
            ),
            description = "Clean vinyl eraser that removes crisp regions.",
        ),
        BrushPreset(
            id = "soft_kneaded_eraser",
            name = "Soft Kneaded Eraser",
            category = BrushCategory.SMUDGE_ERASE,
            toolMode = PresetToolMode.ERASE,
            spec = BrushSpec(
                baseWidthWorld = 44f, pressureResponse = 1.0f, minWidthRatio = 0.45f,
                opacity = 0.55f, pressureOpacity = true, minOpacity = 0.15f,
                hardness = 0.18f, spacingWorld = 5f, erase = true,
            ),
            description = "Gentle feathered eraser for lifting graphite highlights.",
        ),
    )

    fun byCategory(category: BrushCategory, customPresets: List<BrushPreset> = emptyList()): List<BrushPreset> =
        if (category == BrushCategory.CUSTOM) {
            customPresets
        } else {
            builtInPresets.filter { it.category == category } +
                customPresets.filter { it.category == category }
        }

    fun byId(id: String, customPresets: List<BrushPreset> = emptyList()): BrushPreset? =
        customPresets.firstOrNull { it.id == id } ?: builtInPresets.firstOrNull { it.id == id }

    fun correspondingEraserFor(preset: BrushPreset?): BrushPreset {
        val soft = preset != null && (preset.spec.hardness < 0.65f || preset.category == BrushCategory.AIRBRUSH_PAINT)
        return byId(if (soft) "soft_kneaded_eraser" else "hard_eraser") ?: builtInPresets.last()
    }
}
