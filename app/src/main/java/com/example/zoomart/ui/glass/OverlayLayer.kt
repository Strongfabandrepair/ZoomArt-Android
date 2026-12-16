package com.example.zoomart.ui.glass

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout

/**
 * U1 (UI overhaul): the decoupled overlay that hosts every floating panel
 * and the toolbar dock. A plain FrameLayout SIBLING above the canvas inside
 * the activity's content FrameLayout — never a window-level WindowManager
 * layer, so everything stays in-activity (safe, simple, lifecycle-free).
 *
 * GESTURE-ISOLATION GUARANTEE: this layer never sets an OnTouchListener
 * or OnInterceptTouchListener and is not clickable — Android's hit testing
 * skips it everywhere except where a VISIBLE FloatingPanel (or the dock)
 * actually is. Touches landing on a panel are consumed by the panel shell
 * (its handle drags, its controls click); every other touch falls through
 * to the canvas untouched. GONE/INVISIBLE shells are not hit-tested at
 * all, so a hidden dock lets pen strokes pass straight to the canvas.
 *
 * AUTO-HIDE: the canvas reports stylus-stroke/pinch activity through
 * [onCanvasActivity]; the [AutoHideStateMachine] slides visible shells
 * toward the nearest edge and fades them (dock to 0.0 + INVISIBLE,
 * panels to 0.15 — the sliver stays draggable and a touch restores
 * everything), springing back after the ~600 ms idle debounce. The
 * animations touch ONLY the shells' own subtrees — the canvas keeps its
 * frame budget (verified by the gfxinfo pass in docs/UI_OVERHAUL.md).
 */
class OverlayLayer(context: Context) : FrameLayout(context) {

    init {
        clipChildren = false
        clipToPadding = false
    }

    private val shells = ArrayList<FloatingPanel>()
    private var dock: FloatingPanel? = null
    private data class HudEntry(val view: View, val keepVisibleOnUiHide: Boolean)
    private val hudWidgets = ArrayList<HudEntry>()
    private val hudPreHideVis = HashMap<View, Int>()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** True when the user toggled Fullscreen / Hide UI via the Lagoon. */
    var allPalettesHidden: Boolean = false
        private set

    /** Invoked after [reclampHudWidgets] finishes laying out/clamping overlay panels and widgets. */
    var onHudReclamped: (() -> Unit)? = null

    /** Populates [out] with the visible dock shell bounds in overlay coordinates, or returns false. */
    fun dockBounds(out: android.graphics.Rect): Boolean {
        val d = dock ?: return false
        if (d.visibility != VISIBLE || d.width <= 0 || d.height <= 0) return false
        val l = (d.left + d.translationX).toInt()
        val t = (d.top + d.translationY).toInt()
        out.set(l, t, l + d.width, t + d.height)
        return true
    }

    /** The auto-hide pipeline; exposed for the state-machine tests. */
    val autoHide = AutoHideStateMachine(
        scheduler = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
        onHide = { applyAutoHidden(true) },
        onShow = { applyAutoHidden(false) },
    )

    /** Adds a non-FloatingPanel HUD widget (Lagoon, Brush Puck, Left Palette, Studio Modal). */
    fun addHudWidget(view: View, lp: LayoutParams, keepVisibleOnUiHide: Boolean = false) {
        addView(view, lp)
        hudWidgets.add(HudEntry(view, keepVisibleOnUiHide))
    }

    /** Updates a HUD widget's visibility while deferring changes made during fullscreen UI hide. */
    fun setHudWidgetVisibility(view: View, targetVisibility: Int) {
        val entry = hudWidgets.firstOrNull { it.view === view }
        if (allPalettesHidden && entry != null && !entry.keepVisibleOnUiHide) {
            hudPreHideVis[view] = targetVisibility
            view.visibility = GONE
        } else {
            hudPreHideVis.remove(view)
            view.visibility = targetVisibility
        }
    }

    /** One-tap UI visibility toggle (Lagoon wedge #6): hides all floating palettes while keeping Lagoon accessible. */
    fun setAllPalettesHidden(hidden: Boolean) {
        if (allPalettesHidden == hidden) return
        allPalettesHidden = hidden
        if (hidden) {
            dock?.visibility = INVISIBLE
            for (s in shells) {
                if (s.isShowing) s.dismissImmediately()
            }
            for (entry in hudWidgets) {
                if (!entry.keepVisibleOnUiHide) {
                    hudPreHideVis[entry.view] = entry.view.visibility
                    entry.view.visibility = GONE
                }
            }
        } else {
            dock?.visibility = VISIBLE
            for (entry in hudWidgets) {
                if (!entry.keepVisibleOnUiHide) {
                    entry.view.visibility = hudPreHideVis.remove(entry.view) ?: VISIBLE
                }
            }
        }
        onHudReclamped?.invoke()
    }

    fun addShell(
        shell: FloatingPanel,
        gravity: Int,
        marginDp: Int = 12,
        bottomInsetPx: Int = 0,
    ) {
        shell.onPanelTouched = { autoHide.panelTouched() }
        val m = (resources.displayMetrics.density * marginDp).toInt()
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, gravity)
        lp.setMargins(m, m, m, maxOf(m, bottomInsetPx))
        addView(shell, lp)
        shells.add(shell)
    }

    /** The dock joins the auto-hide pipeline (fades to 0.0 + INVISIBLE). */
    fun setDock(shell: FloatingPanel, gravity: Int, marginDp: Int = 10) {
        shell.onPanelTouched = { autoHide.panelTouched() }
        dock = shell
        val m = (resources.displayMetrics.density * marginDp).toInt()
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, gravity)
        lp.setMargins(m, m, m, m)
        addView(shell, lp)
    }

    /** Replaces the dock shell (e.g., when dock orientation changes in Settings) while preserving child count. */
    fun replaceDock(shell: FloatingPanel, gravity: Int, marginDp: Int = 10) {
        val old = dock
        val index = if (old != null) indexOfChild(old) else -1
        if (old != null) {
            removeView(old)
        }
        shell.onPanelTouched = { autoHide.panelTouched() }
        dock = shell
        val m = (resources.displayMetrics.density * marginDp).toInt()
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, gravity)
        lp.setMargins(m, m, m, m)
        if (index >= 0) addView(shell, index, lp) else addView(shell, lp)
    }

    /** Canvas reports stylus-stroke / pinch begin(true)/end(false). */
    fun onCanvasActivity(active: Boolean) {
        AtelierShaders.strokeActive = active
        dock?.setAmbientPaused(active)
        shells.forEach { it.setAmbientPaused(active) }
        autoHide.canvasActivity(active)
    }

    /** True while the pipeline has the shells hidden (test hook). */
    val panelsCurrentlyHidden: Boolean get() = autoHide.panelsHidden

    /** Whether auto-hide is active (user can disable it in Settings). */
    var autoHideEnabled = true
        set(value) {
            if (!value) {
                autoHide.resetToIdle()
                applyAutoHidden(false)
            }
            field = value
        }

    private fun applyAutoHidden(hidden: Boolean) {
        if (!autoHideEnabled || allPalettesHidden) return
        if (hidden) {
            for (s in shells) {
                if (s.isShowing) s.setAutoHidden(true)
            }
            dock?.setAutoHidden(true)
            for (entry in hudWidgets) {
                if (!entry.keepVisibleOnUiHide && entry.view.visibility == VISIBLE) {
                    Springs.springAlpha(entry.view, 0.18f)
                }
            }
        } else {
            // Restore every shell — docks were set to INVISIBLE when hidden,
            // so isShowing() is false for them and they must be restored
            // unconditionally here.
            for (s in shells) s.setAutoHidden(false)
            dock?.setAutoHidden(false)
            for (entry in hudWidgets) {
                if (!entry.keepVisibleOnUiHide && entry.view.visibility == VISIBLE) {
                    Springs.springAlpha(entry.view, 1f)
                }
            }
        }
        onHudReclamped?.invoke()
    }

    /** Instantly brings everything back (used after demo/tour cancels). */
    fun restoreNow() {
        autoHide.panelTouched()
    }

    /**
     * Returns true when `(x, y)` in OverlayLayer coordinates lands on any visible
     * HUD surface (dock, floating panel shell, or HUD widget). Used by the canvas
     * hover guard so stylus hover reticles never appear over HUD elements.
     */
    fun containsHudAt(x: Float, y: Float): Boolean {
        fun inViewRect(v: View): Boolean {
            if (v.visibility != VISIBLE || v.width <= 0 || v.height <= 0) return false
            val l = v.left + v.translationX
            val t = v.top + v.translationY
            val r = l + v.width * v.scaleX
            val b = t + v.height * v.scaleY
            return x >= l && x <= r && y >= t && y <= b
        }
        dock?.let { d ->
            if (!d.fadedForAutoHide && inViewRect(d)) return true
        }
        for (s in shells) {
            if (s.isShowing && inViewRect(s)) return true
        }
        for (entry in hudWidgets) {
            val v = entry.view
            if (!inViewRect(v)) continue
            val localX = x - (v.left + v.translationX)
            val localY = y - (v.top + v.translationY)
            when (v) {
                is com.example.zoomart.ui.LagoonMenuView -> if (v.isPointOnHud(localX, localY)) return true
                is com.example.zoomart.ui.BrushPuckView -> if (v.isPointOnHud(localX, localY)) return true
                is com.example.zoomart.ui.LeftBrushPaletteView -> if (v.isPointOnHud(localX, localY)) return true
                else -> return true
            }
        }
        return false
    }

    /** Clamps floating panels, dock, Brush Puck, Left Brush Palette, Quick Tools, and HUD Customize modal within updated bounds. */
    fun reclampHudWidgets() {
        if (width <= 0 || height <= 0) return
        dock?.reclampToParent()
        shells.forEach { it.reclampToParent() }
        for (entry in hudWidgets) {
            when (val v = entry.view) {
                is com.example.zoomart.ui.BrushPuckView -> v.clampToParent()
                is com.example.zoomart.ui.LeftBrushPaletteView -> v.adaptToViewport(width, height)
                is com.example.zoomart.ui.QuickToolsPopoverView -> v.adaptToViewport(width, height)
                is com.example.zoomart.ui.HudCustomizeModal -> v.adaptToViewport(width, height)
            }
        }
        onHudReclamped?.invoke()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (w != oldw || h != oldh)) {
            reclampHudWidgets()
            post { reclampHudWidgets() }
        }
    }

    // documented no-op: this layer must NEVER consume or intercept touches
    override fun setOnTouchListener(l: View.OnTouchListener?) {
        if (l != null) {
            throw IllegalStateException(
                "OverlayLayer must never consume touches (gesture isolation)")
        }
        super.setOnTouchListener(l)
    }

    override fun setClickable(clickable: Boolean) {
        if (clickable) {
            throw IllegalStateException(
                "OverlayLayer must stay non-clickable (gesture isolation)")
        }
        super.setClickable(clickable)
    }
}
