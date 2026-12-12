package com.example.zoomart.ui

/**
 * Single source of truth for mapping [android.content.ComponentCallbacks2] trim levels onto cache
 * actions, so the tile, shader, outline and image caches behave identically.
 *
 * Android 14+ only delivers the process-lifecycle levels ([UI_HIDDEN], [BACKGROUND], [MODERATE],
 * [COMPLETE]); the foreground `RUNNING_*` levels are deprecated but still delivered on Android 9
 * (API 28) devices. The numeric values are stable platform constants, so they are mirrored here to
 * keep both generations supported without scattering `@Suppress("DEPRECATION")`.
 */
internal object TrimPolicy {
    const val RUNNING_MODERATE = 5
    const val RUNNING_LOW = 10
    const val RUNNING_CRITICAL = 15
    const val UI_HIDDEN = 20
    const val BACKGROUND = 40
    const val MODERATE = 60
    const val COMPLETE = 80

    enum class Action {
        /** No release necessary. */
        NONE,

        /** Halve retained caches and drop stale/fallback data. */
        SOFT,

        /** Evict everything rebuildable and cancel pending background work. */
        HARD,
    }

    fun classify(level: Int): Action = when {
        level >= BACKGROUND || level == RUNNING_CRITICAL -> Action.HARD
        level >= RUNNING_LOW -> Action.SOFT
        else -> Action.NONE
    }
}
