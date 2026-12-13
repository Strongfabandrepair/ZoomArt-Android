package com.example.zoomart.model

import android.content.Context
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

enum class HudSurface {
    TOP_PILL,
    LEFT_PALETTE,
    LAGOON,
    BRUSH_PUCK,
}

enum class HudPlacement {
    HUD,
    MODAL,
    HIDDEN,
}

enum class TopPillItemId {
    QUICK_TOOLS,
    UNDO,
    REDO,
    SELECT,
    LAYERS,
    DELETE,
    MORE,
    BRUSH_PANEL,
    BRUSH_STUDIO,
    DRAWING_AIDS,
    PICK,
    SHAPES,
    BLEND,
    LAZY,
    IMAGE,
    PINS,
    IMPORT,
    TEXT,
    CLEAR,
    ZOOM_OUT,
    ZOOM_IN,
    PNG,
    VIDEO,
    DEMO,
    CUSTOMIZE_HUD,
    SETTINGS;

    companion object {
        fun fromId(id: String): TopPillItemId? = entries.firstOrNull { it.name == id }
    }
}

enum class LeftPaletteItemId {
    PENCILS,
    MARKERS,
    AIRBRUSH_PAINT,
    SMUDGE_ERASE,
    CUSTOM,
    COLOR_SWATCH,
    COLORLESS_BLENDER;

    companion object {
        fun fromId(id: String): LeftPaletteItemId? = entries.firstOrNull { it.name == id }
    }
}

enum class LagoonWedgeId {
    FILE_CANVAS,
    EDIT_TRANSFORM,
    BRUSH_COLOR,
    TOOLS_GUIDES,
    VIEW_NAV,
    UI_TOGGLE;

    companion object {
        fun fromId(id: String): LagoonWedgeId? = entries.firstOrNull { it.name == id }
    }
}

enum class BrushPuckItemId {
    MODE_TOGGLE,
    REPOSITION_HANDLE,
    QUICK_MENU;

    companion object {
        fun fromId(id: String): BrushPuckItemId? = entries.firstOrNull { it.name == id }
    }
}

enum class PuckCenterAction {
    TOGGLE_ERASER,
    UNDO,
    REDO,
    QUICK_TOOLS,
    COLOR_PICKER,
    COLORLESS_BLENDER;

    companion object {
        fun fromId(id: String?): PuckCenterAction =
            entries.firstOrNull { it.name == id } ?: TOGGLE_ERASER
    }
}

data class HudItemConfig(
    val id: String,
    val placement: HudPlacement,
)

data class ToolUsageStat(
    val id: String,
    val count: Int = 0,
    val lastUsedMs: Long = 0L,
    val decayedScore: Double = 0.0,
)

data class QuickToolsConfig(
    val recentCount: Int = DEFAULT_RECENT_COUNT,
    val pinnedPresetIds: List<String> = DEFAULT_PINNED_IDS,
    val usageStats: Map<String, ToolUsageStat> = emptyMap(),
) {
    fun normalized(): QuickToolsConfig {
        val clampedCount = recentCount.coerceIn(MIN_RECENT_COUNT, MAX_RECENT_COUNT)
        val dedupPins = ArrayList<String>(pinnedPresetIds.size)
        val seenPins = HashSet<String>()
        for (id in pinnedPresetIds) {
            if (id.isNotBlank() && seenPins.add(id)) dedupPins.add(id)
        }
        val cleanStats = LinkedHashMap<String, ToolUsageStat>(usageStats.size)
        for ((k, v) in usageStats) {
            if (k.isBlank()) continue
            val safeScore = if (v.decayedScore.isFinite() && v.decayedScore >= 0.0) v.decayedScore else 0.0
            cleanStats[k] = v.copy(
                id = k,
                count = v.count.coerceAtLeast(0),
                lastUsedMs = v.lastUsedMs.coerceAtLeast(0L),
                decayedScore = safeScore,
            )
        }
        return QuickToolsConfig(
            recentCount = clampedCount,
            pinnedPresetIds = dedupPins,
            usageStats = cleanStats,
        )
    }

    fun withRecentCount(count: Int): QuickToolsConfig =
        copy(recentCount = count.coerceIn(MIN_RECENT_COUNT, MAX_RECENT_COUNT)).normalized()

    fun isPinned(presetId: String): Boolean = presetId in pinnedPresetIds

    fun togglePin(presetId: String): QuickToolsConfig {
        if (presetId.isBlank()) return this
        val next = pinnedPresetIds.toMutableList()
        if (!next.remove(presetId)) {
            next.add(presetId)
        }
        return copy(pinnedPresetIds = next).normalized()
    }

    fun movePinned(fromIndex: Int, toIndex: Int): QuickToolsConfig {
        if (fromIndex !in pinnedPresetIds.indices || toIndex !in pinnedPresetIds.indices || fromIndex == toIndex) {
            return this
        }
        val next = pinnedPresetIds.toMutableList()
        val item = next.removeAt(fromIndex)
        next.add(toIndex, item)
        return copy(pinnedPresetIds = next).normalized()
    }

    fun recordUsage(presetId: String, nowMs: Long = System.currentTimeMillis()): QuickToolsConfig {
        if (presetId.isBlank()) return this
        val prev = usageStats[presetId]
        val elapsedMs = if (prev != null && nowMs > prev.lastUsedMs && prev.lastUsedMs > 0L) {
            (nowMs - prev.lastUsedMs).toDouble()
        } else 0.0
        val decay = if (elapsedMs > 0.0) 0.5.pow(elapsedMs / HALF_LIFE_MS) else 1.0
        val nextScore = (prev?.decayedScore ?: 0.0) * decay + 1.0
        val updated = ToolUsageStat(
            id = presetId,
            count = (prev?.count ?: 0) + 1,
            lastUsedMs = nowMs.coerceAtLeast(0L),
            decayedScore = nextScore,
        )
        val nextStats = LinkedHashMap(usageStats)
        nextStats[presetId] = updated
        // Cap stored entries to avoid unbounded preference growth.
        if (nextStats.size > MAX_TRACKED_TOOLS) {
            val victim = nextStats.values.minByOrNull { it.decayedScore }?.id
            if (victim != null && victim != presetId) nextStats.remove(victim)
        }
        return copy(usageStats = nextStats).normalized()
    }

    fun liveScore(stat: ToolUsageStat, nowMs: Long = System.currentTimeMillis()): Double {
        val elapsedMs = if (nowMs > stat.lastUsedMs && stat.lastUsedMs > 0L) {
            (nowMs - stat.lastUsedMs).toDouble()
        } else 0.0
        val decay = if (elapsedMs > 0.0) 0.5.pow(elapsedMs / HALF_LIFE_MS) else 1.0
        return stat.decayedScore * decay
    }

    fun rankedRecentAndFrequent(
        availablePresets: List<BrushPreset>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<BrushPreset> {
        if (availablePresets.isEmpty()) return emptyList()
        val byId = availablePresets.associateBy { it.id }
        val limit = recentCount.coerceIn(MIN_RECENT_COUNT, MAX_RECENT_COUNT)
        val ranked = usageStats.values
            .asSequence()
            .filter { byId.containsKey(it.id) }
            .sortedWith(
                compareByDescending<ToolUsageStat> { liveScore(it, nowMs) }
                    .thenByDescending { it.lastUsedMs }
                    .thenByDescending { it.count }
            )
            .mapNotNull { byId[it.id] }
            .toMutableList()
        if (ranked.size < limit) {
            val seen = ranked.mapTo(HashSet()) { it.id }
            for (fallbackId in DEFAULT_RECENT_FALLBACK_IDS) {
                if (ranked.size >= limit) break
                val preset = byId[fallbackId]
                if (preset != null && seen.add(preset.id)) ranked.add(preset)
            }
            for (preset in availablePresets) {
                if (ranked.size >= limit) break
                if (seen.add(preset.id)) ranked.add(preset)
            }
        }
        return ranked.take(limit)
    }

    companion object {
        const val MIN_RECENT_COUNT = 4
        const val MAX_RECENT_COUNT = 8
        const val DEFAULT_RECENT_COUNT = 6
        const val HALF_LIFE_MS = 86_400_000.0 // 24 hours
        private const val MAX_TRACKED_TOOLS = 64
        val DEFAULT_PINNED_IDS = listOf(
            "technical_pencil",
            "copic_blending_marker",
            "hard_eraser",
        )
        val DEFAULT_RECENT_FALLBACK_IDS = listOf(
            "hb_pencil",
            "inking_pen",
            "copic_blending_marker",
            "soft_airbrush",
            "watercolor_wash",
            "smear",
            "hard_eraser",
            "fountain_pen",
        )
    }
}

data class HudConfig(
    val version: Int = CONFIG_VERSION,
    val topPill: List<HudItemConfig> = defaultTopPill(),
    val leftPalette: List<HudItemConfig> = defaultLeftPalette(),
    val leftPaletteVisible: Boolean = true,
    val lagoonWedges: List<HudItemConfig> = defaultLagoonWedges(),
    val brushPuckItems: List<HudItemConfig> = defaultBrushPuckItems(),
    val puckCenterAction: PuckCenterAction = PuckCenterAction.TOGGLE_ERASER,
    val quickTools: QuickToolsConfig = QuickToolsConfig(),
) {
    fun normalized(): HudConfig {
        val normTop = normalizeList(topPill, defaultTopPill()) { item ->
            when (item.id) {
                TopPillItemId.MORE.name -> item.copy(placement = HudPlacement.HUD)
                else -> item
            }
        }
        val normLeft = normalizeList(leftPalette, defaultLeftPalette()) { it }
        val normLagoon = normalizeList(lagoonWedges, defaultLagoonWedges()) { item ->
            if (item.id == LagoonWedgeId.UI_TOGGLE.name && item.placement == HudPlacement.HIDDEN) {
                item.copy(placement = HudPlacement.HUD)
            } else {
                item
            }
        }.let { list ->
            if (list.none { it.placement == HudPlacement.HUD }) {
                list.map {
                    if (it.id == LagoonWedgeId.UI_TOGGLE.name) it.copy(placement = HudPlacement.HUD) else it
                }
            } else list
        }
        val normPuck = normalizeList(brushPuckItems, defaultBrushPuckItems()) { item ->
            if (item.id == BrushPuckItemId.REPOSITION_HANDLE.name && item.placement == HudPlacement.MODAL) {
                item.copy(placement = HudPlacement.HUD)
            } else {
                item
            }
        }
        return HudConfig(
            version = CONFIG_VERSION,
            topPill = normTop,
            leftPalette = normLeft,
            leftPaletteVisible = leftPaletteVisible,
            lagoonWedges = normLagoon,
            brushPuckItems = normPuck,
            puckCenterAction = puckCenterAction,
            quickTools = quickTools.normalized(),
        )
    }

    fun itemsFor(surface: HudSurface): List<HudItemConfig> = when (surface) {
        HudSurface.TOP_PILL -> topPill
        HudSurface.LEFT_PALETTE -> leftPalette
        HudSurface.LAGOON -> lagoonWedges
        HudSurface.BRUSH_PUCK -> brushPuckItems
    }

    fun withItems(surface: HudSurface, items: List<HudItemConfig>): HudConfig = when (surface) {
        HudSurface.TOP_PILL -> copy(topPill = items)
        HudSurface.LEFT_PALETTE -> copy(leftPalette = items)
        HudSurface.LAGOON -> copy(lagoonWedges = items)
        HudSurface.BRUSH_PUCK -> copy(brushPuckItems = items)
    }.normalized()

    fun isPlacementLocked(surface: HudSurface, id: String): Boolean = when (surface) {
        HudSurface.TOP_PILL -> id == TopPillItemId.MORE.name
        HudSurface.LAGOON -> false
        else -> false
    }

    fun allowedPlacements(surface: HudSurface, id: String): List<HudPlacement> = when (surface) {
        HudSurface.TOP_PILL -> when (id) {
            TopPillItemId.MORE.name -> listOf(HudPlacement.HUD)
            TopPillItemId.CUSTOMIZE_HUD.name, TopPillItemId.SETTINGS.name ->
                listOf(HudPlacement.HUD, HudPlacement.MODAL)
            else -> listOf(HudPlacement.HUD, HudPlacement.MODAL, HudPlacement.HIDDEN)
        }
        HudSurface.LAGOON -> when (id) {
            LagoonWedgeId.UI_TOGGLE.name -> listOf(HudPlacement.HUD, HudPlacement.MODAL)
            else -> listOf(HudPlacement.HUD, HudPlacement.MODAL, HudPlacement.HIDDEN)
        }
        HudSurface.LEFT_PALETTE -> listOf(HudPlacement.HUD, HudPlacement.MODAL, HudPlacement.HIDDEN)
        HudSurface.BRUSH_PUCK -> when (id) {
            BrushPuckItemId.REPOSITION_HANDLE.name -> listOf(HudPlacement.HUD, HudPlacement.HIDDEN)
            else -> listOf(HudPlacement.HUD, HudPlacement.MODAL, HudPlacement.HIDDEN)
        }
    }

    fun setPlacement(surface: HudSurface, id: String, desired: HudPlacement): HudConfig {
        val allowed = allowedPlacements(surface, id)
        val safePlacement = if (desired in allowed) desired else allowed.first()
        val updated = itemsFor(surface).map { item ->
            if (item.id == id) item.copy(placement = safePlacement) else item
        }
        return withItems(surface, updated)
    }

    fun cyclePlacement(surface: HudSurface, id: String): HudConfig {
        val allowed = allowedPlacements(surface, id)
        if (allowed.size <= 1) return this
        val current = itemsFor(surface).firstOrNull { it.id == id }?.placement ?: allowed.first()
        val next = allowed[(allowed.indexOf(current) + 1) % allowed.size]
        return setPlacement(surface, id, next)
    }

    fun moveItem(surface: HudSurface, fromIndex: Int, toIndex: Int): HudConfig {
        val cur = itemsFor(surface).toMutableList()
        if (fromIndex !in cur.indices || toIndex !in cur.indices || fromIndex == toIndex) return this
        val item = cur.removeAt(fromIndex)
        cur.add(toIndex, item)
        return withItems(surface, cur)
    }

    fun resetSurface(surface: HudSurface): HudConfig = when (surface) {
        HudSurface.TOP_PILL -> copy(topPill = defaultTopPill())
        HudSurface.LEFT_PALETTE -> copy(leftPalette = defaultLeftPalette(), leftPaletteVisible = true)
        HudSurface.LAGOON -> copy(lagoonWedges = defaultLagoonWedges())
        HudSurface.BRUSH_PUCK -> copy(
            brushPuckItems = defaultBrushPuckItems(),
            puckCenterAction = PuckCenterAction.TOGGLE_ERASER,
        )
    }.normalized()

    fun resetAll(): HudConfig = default()

    companion object {
        const val CONFIG_VERSION = 1

        fun defaultTopPill(): List<HudItemConfig> = listOf(
            HudItemConfig(TopPillItemId.QUICK_TOOLS.name, HudPlacement.HUD),
            HudItemConfig(TopPillItemId.UNDO.name, HudPlacement.HUD),
            HudItemConfig(TopPillItemId.REDO.name, HudPlacement.HUD),
            HudItemConfig(TopPillItemId.SELECT.name, HudPlacement.HUD),
            HudItemConfig(TopPillItemId.LAYERS.name, HudPlacement.HUD),
            HudItemConfig(TopPillItemId.DELETE.name, HudPlacement.HUD),
            HudItemConfig(TopPillItemId.MORE.name, HudPlacement.HUD),
            HudItemConfig(TopPillItemId.BRUSH_PANEL.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.BRUSH_STUDIO.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.DRAWING_AIDS.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.PICK.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.SHAPES.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.BLEND.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.LAZY.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.IMAGE.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.PINS.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.IMPORT.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.TEXT.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.CLEAR.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.ZOOM_OUT.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.ZOOM_IN.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.PNG.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.VIDEO.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.DEMO.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.CUSTOMIZE_HUD.name, HudPlacement.MODAL),
            HudItemConfig(TopPillItemId.SETTINGS.name, HudPlacement.MODAL),
        )

        fun defaultLeftPalette(): List<HudItemConfig> = LeftPaletteItemId.entries.map {
            HudItemConfig(it.name, HudPlacement.HUD)
        }

        fun defaultLagoonWedges(): List<HudItemConfig> = LagoonWedgeId.entries.map {
            HudItemConfig(it.name, HudPlacement.HUD)
        }

        fun defaultBrushPuckItems(): List<HudItemConfig> = BrushPuckItemId.entries.map {
            HudItemConfig(it.name, HudPlacement.HUD)
        }

        fun default(): HudConfig = HudConfig().normalized()

        private fun normalizeList(
            input: List<HudItemConfig>,
            defaults: List<HudItemConfig>,
            transform: (HudItemConfig) -> HudItemConfig,
        ): List<HudItemConfig> {
            val validIds = defaults.mapTo(HashSet()) { it.id }
            val result = ArrayList<HudItemConfig>(defaults.size)
            val seen = HashSet<String>()
            for (item in input) {
                if (item.id in validIds && seen.add(item.id)) {
                    result.add(transform(item))
                }
            }
            for (def in defaults) {
                if (seen.add(def.id)) {
                    result.add(transform(def))
                }
            }
            return result
        }
    }
}

object HudResponsivePolicy {
    fun maxVerticalDockStripHeightPx(
        viewportHeightPx: Int,
        density: Float,
        toggleHeightPx: Int,
    ): Int {
        val marginReserve = (48f * density).roundToInt()
        val available = (viewportHeightPx - toggleHeightPx - marginReserve).coerceAtLeast((96f * density).roundToInt())
        return minOf(available, (viewportHeightPx * 0.72f).roundToInt().coerceAtLeast((96f * density).roundToInt()))
    }

    fun maxDockStripWidthPx(
        viewportWidthPx: Int,
        density: Float,
        toggleWidthPx: Int,
    ): Int {
        val marginReserve = (32f * density).roundToInt()
        val available = (viewportWidthPx - toggleWidthPx - marginReserve).coerceAtLeast((96f * density).roundToInt())
        return available
    }

    fun isCompactWidthDp(viewportWidthPx: Int, density: Float): Boolean {
        val safeDensity = density.coerceAtLeast(0.75f)
        return (viewportWidthPx / safeDensity) < 520f
    }

    const val LEFT_PALETTE_COMPACT_MIN_LABEL_SP = 9
    const val LEFT_PALETTE_COMPACT_MAX_LABEL_SP = 10
    const val LEFT_PALETTE_TABLET_LABEL_SP = 9.5f

    /**
     * Compact form factor covers phones in both portrait (`360dp`/`411dp`) and
     * landscape (`min(wDp, hDp) < 600dp`), while keeping `600x900` tablet split
     * and full tablets in tablet mode.
     */
    fun isCompactFormFactor(viewportWidthPx: Int, viewportHeightPx: Int, density: Float): Boolean {
        val safeDensity = density.coerceAtLeast(0.75f)
        val wDp = viewportWidthPx / safeDensity
        val hDp = viewportHeightPx / safeDensity
        return wDp < 520f || minOf(wDp, hDp) < 600f
    }

    fun computeLeftPaletteSlotWidthPx(
        compact: Boolean,
        density: Float,
        fontScale: Float,
        longestLabelPxAtMinSp: Float = 0f,
    ): Int {
        if (!compact) return (52f * density).roundToInt()
        val baseCompact = (56f * density).roundToInt()
        val fontBump = if (fontScale > 1.25f) (6f * density).roundToInt() else 0
        val minNeeded = (longestLabelPxAtMinSp + 6f * density).roundToInt()
        return maxOf(baseCompact + fontBump, minNeeded).coerceAtMost((72f * density).roundToInt())
    }

    /**
     * Picks a single uniform max `sp` size in `[minSp, maxSp]` so all visible left
     * toolbar labels share consistent visual scale without uneven per-button jitter.
     */
    fun computeSyncedCompactLabelMaxSp(
        labelWidthsAtMaxSp: List<Float>,
        innerWidthPx: Float,
        minSp: Int = LEFT_PALETTE_COMPACT_MIN_LABEL_SP,
        maxSp: Int = LEFT_PALETTE_COMPACT_MAX_LABEL_SP,
    ): Int {
        if (labelWidthsAtMaxSp.isEmpty() || innerWidthPx <= 0f) return maxSp
        val widest = labelWidthsAtMaxSp.maxOrNull() ?: return maxSp
        if (widest <= innerWidthPx) return maxSp
        val scaled = kotlin.math.floor(maxSp * (innerWidthPx / widest)).toInt()
        return scaled.coerceIn(minSp, maxSp)
    }

    fun computeChipWidthPx(density: Float, fontScale: Float): Int {
        val base = (48f * density).roundToInt()
        val extra = if (fontScale > 1.3f) (6f * density).roundToInt() else 0
        return base + extra
    }

    fun computeChipHeightPx(density: Float, fontScale: Float): Int {
        val minTap = (48f * density).roundToInt()
        val labelH = (16f * density * fontScale.coerceIn(0.85f, 2.2f)).roundToInt()
        return max(minTap, (32f * density).roundToInt() + labelH)
    }
}

object HudConfigCodec {

    fun toJson(config: HudConfig): String = buildString {
        val norm = config.normalized()
        append("{\"version\":").append(norm.version)
        append(",\"leftPaletteVisible\":").append(norm.leftPaletteVisible)
        append(",\"puckCenterAction\":\"").append(norm.puckCenterAction.name).append("\"")
        append(",\"topPill\":"); appendItems(this, norm.topPill)
        append(",\"leftPalette\":"); appendItems(this, norm.leftPalette)
        append(",\"lagoonWedges\":"); appendItems(this, norm.lagoonWedges)
        append(",\"brushPuckItems\":"); appendItems(this, norm.brushPuckItems)
        append(",\"quickTools\":{")
        append("\"recentCount\":").append(norm.quickTools.recentCount)
        append(",\"pinnedPresetIds\":[")
        norm.quickTools.pinnedPresetIds.forEachIndexed { idx, id ->
            if (idx > 0) append(',')
            append('"').append(escape(id)).append('"')
        }
        append("],\"usageStats\":[")
        norm.quickTools.usageStats.values.forEachIndexed { idx, stat ->
            if (idx > 0) append(',')
            append("{\"id\":\"").append(escape(stat.id))
            append("\",\"count\":").append(stat.count)
            append(",\"lastUsedMs\":").append(stat.lastUsedMs)
            append(",\"decayedScore\":").append(stat.decayedScore).append("}")
        }
        append("]}}")
    }

    fun fromJson(json: String): HudConfig = runCatching {
        val root = Parser(json).parseValue() as? Map<*, *> ?: return HudConfig.default()
        val topPill = parseItems(root["topPill"] as? List<*>) ?: HudConfig.defaultTopPill()
        val leftPalette = parseItems(root["leftPalette"] as? List<*>) ?: HudConfig.defaultLeftPalette()
        val lagoon = parseItems(root["lagoonWedges"] as? List<*>) ?: HudConfig.defaultLagoonWedges()
        val puckItems = parseItems(root["brushPuckItems"] as? List<*>) ?: HudConfig.defaultBrushPuckItems()
        val leftVisible = root["leftPaletteVisible"] as? Boolean ?: true
        val centerAction = PuckCenterAction.fromId(root["puckCenterAction"] as? String)
        val qtMap = root["quickTools"] as? Map<*, *>
        val quickTools = if (qtMap != null) {
            val recentCount = (qtMap["recentCount"] as? Double)?.toInt() ?: QuickToolsConfig.DEFAULT_RECENT_COUNT
            val pinned = (qtMap["pinnedPresetIds"] as? List<*>)?.mapNotNull { it as? String }
                ?: QuickToolsConfig.DEFAULT_PINNED_IDS
            val stats = LinkedHashMap<String, ToolUsageStat>()
            (qtMap["usageStats"] as? List<*>)?.forEach { entry ->
                val sm = entry as? Map<*, *> ?: return@forEach
                val id = sm["id"] as? String ?: return@forEach
                val count = (sm["count"] as? Double)?.toInt() ?: 0
                val lastMs = (sm["lastUsedMs"] as? Double)?.toLong() ?: 0L
                val score = (sm["decayedScore"] as? Double) ?: 0.0
                stats[id] = ToolUsageStat(id = id, count = count, lastUsedMs = lastMs, decayedScore = score)
            }
            QuickToolsConfig(
                recentCount = recentCount,
                pinnedPresetIds = pinned,
                usageStats = stats,
            )
        } else QuickToolsConfig()

        HudConfig(
            version = (root["version"] as? Double)?.toInt() ?: HudConfig.CONFIG_VERSION,
            topPill = topPill,
            leftPalette = leftPalette,
            leftPaletteVisible = leftVisible,
            lagoonWedges = lagoon,
            brushPuckItems = puckItems,
            puckCenterAction = centerAction,
            quickTools = quickTools,
        ).normalized()
    }.getOrDefault(HudConfig.default())

    private fun parseItems(raw: List<*>?): List<HudItemConfig>? {
        if (raw == null) return null
        val out = ArrayList<HudItemConfig>(raw.size)
        for (entry in raw) {
            val m = entry as? Map<*, *> ?: continue
            val id = m["id"] as? String ?: continue
            val placementName = m["placement"] as? String
            val placement = HudPlacement.entries.firstOrNull { it.name == placementName } ?: HudPlacement.HUD
            out.add(HudItemConfig(id = id, placement = placement))
        }
        return out
    }

    private fun appendItems(sb: StringBuilder, items: List<HudItemConfig>) {
        sb.append("[")
        items.forEachIndexed { idx, item ->
            if (idx > 0) sb.append(',')
            sb.append("{\"id\":\"").append(escape(item.id))
            sb.append("\",\"placement\":\"").append(item.placement.name).append("\"}")
        }
        sb.append("]")
    }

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

    private class Parser(private val s: String) {
        private var i = 0
        private var depth = 0

        fun parseValue(): Any? {
            ws()
            if (i >= s.length || depth > 32) return null
            depth++
            return try {
                when (s[i]) {
                    '{' -> parseObj()
                    '[' -> parseArr()
                    '"' -> parseStr()
                    't' -> { i += 4; true }
                    'f' -> { i += 5; false }
                    'n' -> { i += 4; null }
                    else -> parseNum()
                }
            } finally {
                depth--
            }
        }

        private fun ws() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun parseObj(): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (i < s.length) {
                ws()
                val k = parseStr()
                ws()
                if (i < s.length && s[i] == ':') i++
                out[k] = parseValue()
                ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; break }
                break
            }
            return out
        }

        private fun parseArr(): List<Any?> {
            i++
            val out = ArrayList<Any?>()
            ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (i < s.length) {
                out.add(parseValue())
                ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; break }
                break
            }
            return out
        }

        private fun parseStr(): String {
            if (i >= s.length || s[i] != '"') return ""
            i++
            val sb = StringBuilder()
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
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseNum(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in ".-+eE")) i++
            return s.substring(start, i).toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
        }
    }
}

object HudPreferencesStore {
    private const val PREFS_NAME = "zoomart_hud_config"
    private const val KEY_JSON = "hud_config_json_v1"

    fun load(context: Context): HudConfig {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null)
        return if (raw.isNullOrBlank()) HudConfig.default() else HudConfigCodec.fromJson(raw)
    }

    fun save(context: Context, config: HudConfig) {
        val normalized = config.normalized()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, HudConfigCodec.toJson(normalized))
            .apply()
    }

    fun reset(context: Context): HudConfig {
        val def = HudConfig.default()
        save(context, def)
        return def
    }
}
