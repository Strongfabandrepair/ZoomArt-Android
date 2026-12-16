package com.example.zoomart

import android.content.Context
import android.content.SharedPreferences

/**
 * Persisted user preferences for ZoomArt (v0.7.0 title/settings flow).
 * All reads/writes go through a single SharedPreferences file so the title
 * page, settings screen, and canvas activity stay in sync.
 */
object AppSettings {
    private const val PREFS = "zoomart_settings"

    // ----- keys -----
    private const val KEY_BRUSH_PRESET = "brush_preset"          // index into BrushPresets.all
    private const val KEY_AUTO_HIDE = "auto_hide"                // panels auto-hide while drawing
    private const val KEY_FINGER_DRAWING = "finger_drawing"
    private const val KEY_AUTOSAVE_MS = "autosave_ms"            // autosave interval in ms
    private const val KEY_LAST_SESSION_TS = "last_session_ts"    // millis of last save (resume eligibility)

    /** Defaults. */
    private const val DEFAULT_BRUSH_PRESET = 0   // Ballpoint
    private const val DEFAULT_AUTO_HIDE = true
    private const val DEFAULT_AUTOSAVE_MS = 15_000L

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ----- brush default -----
    fun getBrushPresetIndex(context: Context): Int =
        prefs(context).getInt(KEY_BRUSH_PRESET, DEFAULT_BRUSH_PRESET)
            .coerceIn(0, com.example.zoomart.model.BrushPresets.all.lastIndex)

    fun putBrushPresetIndex(context: Context, index: Int) {
        prefs(context).edit().putInt(KEY_BRUSH_PRESET, index).apply()
    }

    // ----- auto-hide -----
    fun getAutoHide(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_HIDE, DEFAULT_AUTO_HIDE)

    fun putAutoHide(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_HIDE, value).apply()
    }

    fun getFingerDrawing(context: Context): Boolean = prefs(context).getBoolean(KEY_FINGER_DRAWING, false)

    fun putFingerDrawing(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_FINGER_DRAWING, value).apply()
    }

    // ----- autosave interval -----
    fun getAutosaveMs(context: Context): Long =
        prefs(context).getLong(KEY_AUTOSAVE_MS, DEFAULT_AUTOSAVE_MS).let {
            if (it == 0L) 0L else it.coerceIn(5_000L, 300_000L)
        }

    fun putAutosaveMs(context: Context, ms: Long) {
        prefs(context).edit().putLong(KEY_AUTOSAVE_MS, ms).apply()
    }

    // ----- dock orientation -----
    private const val KEY_DOCK_ORIENTATION = "dock_orientation" // 0=horizontal, 1=vertical
    private const val DEFAULT_DOCK_ORIENTATION = 0  // preserve the familiar bottom dock
    private const val KEY_ERASER_MODE = "eraser_mode"
    private const val KEY_LEFT_TOOLBAR_HIDDEN = "left_toolbar_hidden"

    fun getEraserMode(context: Context): com.example.zoomart.model.EraserMode {
        val raw = prefs(context).getString(KEY_ERASER_MODE, null)
        return com.example.zoomart.model.EraserMode.entries.firstOrNull { it.name == raw }
            ?: com.example.zoomart.model.EraserMode.MASK
    }

    fun putEraserMode(context: Context, mode: com.example.zoomart.model.EraserMode) {
        prefs(context).edit().putString(KEY_ERASER_MODE, mode.name).apply()
    }

    fun getLeftToolbarHidden(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LEFT_TOOLBAR_HIDDEN, false)

    fun putLeftToolbarHidden(context: Context, hidden: Boolean) {
        prefs(context).edit().putBoolean(KEY_LEFT_TOOLBAR_HIDDEN, hidden).apply()
    }

    fun getDockOrientation(context: Context): Int =
        prefs(context).getInt(KEY_DOCK_ORIENTATION, DEFAULT_DOCK_ORIENTATION)

    fun putDockOrientation(context: Context, orientation: Int) {
        prefs(context).edit().putInt(KEY_DOCK_ORIENTATION, orientation).apply()
    }

    // ----- lagoon corner mirroring (left-handed artists) -----
    private const val KEY_LAGOON_MIRRORED = "lagoon_mirrored"
    private const val KEY_SHOW_BRUSH_PUCK = "show_brush_puck"
    private const val KEY_CUSTOM_PRESETS_JSON = "custom_brush_presets_json"

    fun getLagoonMirrored(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LAGOON_MIRRORED, false)

    fun putLagoonMirrored(context: Context, mirrored: Boolean) {
        prefs(context).edit().putBoolean(KEY_LAGOON_MIRRORED, mirrored).apply()
    }

    fun getShowBrushPuck(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_BRUSH_PUCK, true)

    fun putShowBrushPuck(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_BRUSH_PUCK, show).apply()
    }

    fun getCustomBrushPresetsJson(context: Context): String? =
        prefs(context).getString(KEY_CUSTOM_PRESETS_JSON, null)

    fun putCustomBrushPresetsJson(context: Context, json: String) {
        prefs(context).edit().putString(KEY_CUSTOM_PRESETS_JSON, json).apply()
    }

    // ----- active saved project location (linked autosave) -----
    private const val KEY_ACTIVE_PROJECT_PATH = "active_project_path"

    fun getActiveProjectPath(context: Context): String? =
        prefs(context).getString(KEY_ACTIVE_PROJECT_PATH, null)?.takeIf { it.isNotBlank() }

    fun putActiveProjectPath(context: Context, path: String?) {
        prefs(context).edit().apply {
            if (path.isNullOrBlank()) remove(KEY_ACTIVE_PROJECT_PATH)
            else putString(KEY_ACTIVE_PROJECT_PATH, path)
        }.apply()
    }

    // ----- resume eligibility -----
    /** Called by MainActivity on every successful save (quiet or not). */
    fun noteSessionSaved(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_SESSION_TS, System.currentTimeMillis()).apply()
    }

    /** True when a recoverable session exists (a session file or journal has been written at least once). */
    fun hasResumeableSession(context: Context): Boolean {
        val f = java.io.File(context.filesDir, "zoomart_session.json")
        val legacyCrash = java.io.File(context.filesDir, "zoomart_crash_session.json")
        val backup = java.io.File(context.filesDir, "zoomart_session.json.bak")
        val journal = java.io.File(context.filesDir, "zoomart_session.json.journal")
        return listOf(f, legacyCrash, backup, journal).any { it.exists() && it.length() > 0 }
    }
}
