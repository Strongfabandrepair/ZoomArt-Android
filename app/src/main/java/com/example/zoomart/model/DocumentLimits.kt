package com.example.zoomart.model

/**
 * Shared safety ceilings for ZoomArt documents and deep zoom levels.
 * Referenced identically by [DocumentValidation], [Camera], and UI notifications
 * so archive validation, live zooming, and soft warnings stay in exact sync.
 */
object DocumentLimits {
    const val MAX_LEVELS = 4096
    const val MAX_DEPTH = 512
    const val MAX_LAYERS = 512
    const val MAX_OBJECTS = 200_000
    const val MAX_POINTS = 1_000_000
    const val MAX_BOOKMARKS = 10_000
    const val SOFT_WARN_RATIO = 0.85f

    enum class LimitKind {
        DEPTH,
        LEVELS,
        OBJECTS,
        POINTS,
    }

    enum class LimitSeverity {
        WARNING,
        REACHED,
    }

    data class LimitNotice(
        val kind: LimitKind,
        val severity: LimitSeverity,
        val current: Int,
        val limit: Int,
    )

    fun evaluate(doc: DrawingDocument, currentDepth: Int): LimitNotice? {
        if (currentDepth >= MAX_DEPTH) {
            return LimitNotice(LimitKind.DEPTH, LimitSeverity.REACHED, currentDepth, MAX_DEPTH)
        }
        val levelCount = doc.levelTree.levelCount()
        if (levelCount >= MAX_LEVELS) {
            return LimitNotice(LimitKind.LEVELS, LimitSeverity.REACHED, levelCount, MAX_LEVELS)
        }
        var objects = 0
        var points = 0
        for (layer in doc.layers) {
            objects += layer.strokes.size + layer.shapes.size + layer.images.size + layer.smudges.size
            for (s in layer.strokes) points += s.points.size
            for (sm in layer.smudges) points += sm.stamps.size
        }
        if (objects >= MAX_OBJECTS) {
            return LimitNotice(LimitKind.OBJECTS, LimitSeverity.REACHED, objects, MAX_OBJECTS)
        }
        if (points >= MAX_POINTS) {
            return LimitNotice(LimitKind.POINTS, LimitSeverity.REACHED, points, MAX_POINTS)
        }
        if (currentDepth >= (MAX_DEPTH * SOFT_WARN_RATIO).toInt()) {
            return LimitNotice(LimitKind.DEPTH, LimitSeverity.WARNING, currentDepth, MAX_DEPTH)
        }
        if (levelCount >= (MAX_LEVELS * SOFT_WARN_RATIO).toInt()) {
            return LimitNotice(LimitKind.LEVELS, LimitSeverity.WARNING, levelCount, MAX_LEVELS)
        }
        if (objects >= (MAX_OBJECTS * SOFT_WARN_RATIO).toInt()) {
            return LimitNotice(LimitKind.OBJECTS, LimitSeverity.WARNING, objects, MAX_OBJECTS)
        }
        if (points >= (MAX_POINTS * SOFT_WARN_RATIO).toInt()) {
            return LimitNotice(LimitKind.POINTS, LimitSeverity.WARNING, points, MAX_POINTS)
        }
        return null
    }
}
