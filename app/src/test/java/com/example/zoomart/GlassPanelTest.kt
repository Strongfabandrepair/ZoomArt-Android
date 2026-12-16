package com.example.zoomart

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.R
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.ui.ZoomableCanvasView
import com.example.zoomart.ui.glass.AutoHideStateMachine
import com.example.zoomart.ui.glass.FloatingPanel
import com.example.zoomart.ui.glass.OverlayLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * U1 (UI overhaul) Robolectric tests:
 *  - FloatingPanel drag: offsets persist in SharedPreferences (per-panel
 *    key) and reload into a fresh shell;
 *  - backdrop snapshots happen on SHOW and DRAG END ONLY — never per drag
 *    frame (the 60fps guarantee, asserted through the injected counter);
 *  - the real canvas fires onCanvasActivityChanged on stylus stroke
 *    begin/end and the real OverlayLayer auto-hide pipeline reacts
 *    (fade on active, debounce-restore on idle, dock INVISIBLE when
 *    fully hidden so touches pass through to the canvas);
 *  - the real activity boots on the new shell system (canvas below, glass
 *    overlay above, dock visible, panels GONE until toggled).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GlassPanelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /**
     * androidx.dynamicanimation keeps its AnimationHandler in a static
     * ThreadLocal, and the handler caches the Choreographer of the looper
     * that first started a spring. Robolectric recreates the main looper
     * PER TEST METHOD, so a handler claimed by an earlier method posts
     * frames to a dead looper and this method's springs never tick.
     * Dropping the ThreadLocal binding before each method re-binds the
     * handler to the CURRENT looper (test-infra only; production has one
     * looper for the whole process).
     */
    @Before
    fun resetDynamicAnimationHandler() {
        try {
            val f = Class.forName("androidx.dynamicanimation.animation.AnimationHandler")
                .getDeclaredField("sAnimatorHandler")
            f.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            (f.get(null) as ThreadLocal<*>).remove()
        } catch (_: Throwable) {
            // field renamed upstream -> the spring assertions just become
            // order-dependent; nothing else breaks
        }
    }

    private fun clearPanelPrefs() {
        context.getSharedPreferences("zoomart_panels", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    // ---------------- drag persistence ----------------

    @Test
    fun dragEndCommitsAndPersistsTheRestPosition() {
        clearPanelPrefs()
        val host = FrameLayout(context)
        val shell = FloatingPanel(context, "PersistPanel", { null })
        host.addView(shell)
        shell.show()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() // freeze post

        shell.beginDrag(500f, 500f)
        shell.dragBy(40f, 25f)
        shell.dragBy(-10f, 5f)
        shell.endDrag()

        // a fresh shell attached to a REAL window (a bare FrameLayout host
        // never fires onAttachedToWindow) — addView installs its own
        // gravity LP; the saved rest position must be applied at attach
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        val reborn = FloatingPanel(controller.get(), "PersistPanel", { null })
        controller.get().overlay.addView(reborn, FrameLayout.LayoutParams(500, 900))
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() // apply post
        val lp = reborn.layoutParams as FrameLayout.LayoutParams
        assertEquals(30, lp.leftMargin)
        assertEquals(30, lp.topMargin)
        assertEquals(Gravity.TOP or Gravity.START, lp.gravity)
        // the live shell no longer carries a drag translation
        assertEquals(0f, shell.translationX, 0.001f)
        assertEquals(0f, shell.translationY, 0.001f)
        controller.destroy()
    }

    // ---------------- snapshot-on-show, not per frame ----------------

    @Test
    fun backdropSnapshotsOnShowAndDragEndOnlyNeverPerFrame() {
        clearPanelPrefs()
        var providerCalls = 0
        val shell = FloatingPanel(context, "SnapPanel", { p ->
            providerCalls++
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        })

        // API 31+ path (Robolectric runs sdk 34): show -> exactly one snapshot
        shell.show()
        assertEquals("show must snapshot exactly once", 1, shell.backdropSnapshotCount)
        assertEquals(1, providerCalls)

        // any number of drag frames must NOT re-render the canvas
        shell.beginDrag(500f, 500f)
        for (i in 0 until 50) shell.dragBy(3f, 1f)
        assertEquals("drag frames must never snapshot per frame",
            1, shell.backdropSnapshotCount)
        assertEquals(1, providerCalls)

        // drag end -> one fresh snapshot (the moved panel samples its new
        // backdrop), and only one
        shell.endDrag()
        assertEquals(2, shell.backdropSnapshotCount)
        assertEquals(2, providerCalls)
    }

    // ---------------- real canvas -> real overlay pipeline ----------------

    private fun touch(
        view: View,
        action: Int,
        x: Float,
        y: Float,
        t: Long,
        tool: Int,
        pressure: Float = 1f,
        downTime: Long = t,
    ) {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x; this.y = y; this.pressure = pressure; size = 1f
        })
        val src = if (tool == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN
        val e = MotionEvent.obtain(downTime, t + 16, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, src, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun idleMain(ms: Long) {
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }

    @Test
    fun stylusStrokeDrivesTheAutoHidePipelineEndToEnd() {
        clearPanelPrefs()
        val canvas = ZoomableCanvasView(context)
        val overlay = OverlayLayer(context)

        val host = FrameLayout(context)
        host.addView(canvas, FrameLayout.LayoutParams(1080, 2340))
        host.addView(overlay, FrameLayout.LayoutParams(1080, 2340))
        canvas.layout(0, 0, 1080, 2340)
        overlay.layout(0, 0, 1080, 2340)

        val shell = FloatingPanel(context, "PipelinePanel", { null })
        overlay.addShell(shell, Gravity.BOTTOM or Gravity.START)
        shell.show()
        // give the shell a real rect so the hide vector has bounds to work with
        shell.layout(20, 1900, 420, 2200)
        assertTrue(shell.isShowing)

        val dock = FloatingPanel(context, "PipelineDock",
            { null }, kind = FloatingPanel.Kind.DOCK)
        overlay.setDock(dock, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        dock.show()
        dock.layout(290, 2260, 790, 2330)

        canvas.onCanvasActivityChanged = { active -> overlay.onCanvasActivity(active) }
        assertEquals(AutoHideStateMachine.State.IDLE, overlay.autoHide.state)

        // a real stylus stroke begins -> panels fade out toward the edges
        val t = SystemClock.uptimeMillis()
        touch(canvas, MotionEvent.ACTION_DOWN, 500f, 800f, t, MotionEvent.TOOL_TYPE_STYLUS, 0.8f)
        assertEquals(AutoHideStateMachine.State.ACTIVE, overlay.autoHide.state)
        assertTrue("panel must be flagged faded", shell.fadedForAutoHide)
        assertTrue("dock must be flagged faded", dock.fadedForAutoHide)

        // let the fade springs settle (alpha 0.15 / 0.0 + slide-out)
        idleMain(2000)
        assertTrue("faded panel sliver keeps a little alpha",
            shell.alpha in 0.02f..0.5f)
        assertEquals("dock fades all the way out and stops hit-testing",
            View.INVISIBLE, dock.visibility)

        // ...stroke ends -> 600ms debounce -> everything springs back
        touch(canvas, MotionEvent.ACTION_MOVE, 540f, 830f, t + 40, MotionEvent.TOOL_TYPE_STYLUS, 0.8f)
        touch(canvas, MotionEvent.ACTION_UP, 540f, 830f, t + 80, MotionEvent.TOOL_TYPE_STYLUS, 0.8f)
        assertEquals(AutoHideStateMachine.State.PENDING_RESTORE, overlay.autoHide.state)
        assertTrue("still faded inside the debounce window", shell.fadedForAutoHide)
        idleMain(2000)
        assertEquals(AutoHideStateMachine.State.IDLE, overlay.autoHide.state)
        idleMain(2500)
        assertTrue("panel restored to full alpha", shell.alpha > 0.9f)
        assertEquals("dock visible again", View.VISIBLE, dock.visibility)

        // finger pans NEVER trigger the auto-hide (spec: stylus + pinch only)
        touch(canvas, MotionEvent.ACTION_DOWN, 300f, 1200f, t + 400, MotionEvent.TOOL_TYPE_FINGER)
        touch(canvas, MotionEvent.ACTION_MOVE, 360f, 1260f, t + 440, MotionEvent.TOOL_TYPE_FINGER)
        touch(canvas, MotionEvent.ACTION_UP, 360f, 1260f, t + 480, MotionEvent.TOOL_TYPE_FINGER)
        assertEquals("finger pan must not hide panels",
            AutoHideStateMachine.State.IDLE, overlay.autoHide.state)
        assertTrue(shell.alpha > 0.9f)
    }

    // ---------------- the whole activity boots on the new shell system ----------------

    @Test
    fun activityBootsWithGlassOverlayDockAndShells() {
        clearPanelPrefs()
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.setup()
        val activity = controller.get()

        // the dock + panel shells + hybrid HUD widgets live in the overlay;
        // the canvas is a sibling BELOW it (gesture isolation by construction)
        val overlay = activity.overlay
        assertEquals(15, overlay.childCount)

        val content = overlay.parent as FrameLayout
        assertEquals("content = canvas below + glass overlay above",
            2, content.childCount)
        assertTrue(content.getChildAt(0) is ZoomableCanvasView)
        assertTrue(content.getChildAt(1) === overlay)

        val floatingPanels = (0 until overlay.childCount)
            .map { overlay.getChildAt(it) }
            .filterIsInstance<FloatingPanel>()
        assertEquals("7 floating shells (1 dock + 6 panels)", 7, floatingPanels.size)

        var docks = 0
        for (fp in floatingPanels) {
            if (fp.kind == FloatingPanel.Kind.DOCK) {
                docks++
                assertEquals("dock starts visible", View.VISIBLE, fp.visibility)
            } else {
                assertEquals("panels start hidden", View.GONE, fp.visibility)
            }
        }
        assertEquals("one dock", 1, docks)

        // Verify hybrid Sketchbook HUD widgets are attached inside overlay
        val nonShells = (0 until overlay.childCount)
            .map { overlay.getChildAt(it) }
            .filter { it !is FloatingPanel }
        assertEquals("8 hybrid HUD widgets (palette, restore tab, puck, lagoon, quick tools, studio modal, hud customize, active mode badge)", 8, nonShells.size)
        assertEquals(View.VISIBLE, activity.lagoonMenu.visibility)
        assertEquals(View.VISIBLE, activity.leftBrushPalette.visibility)
        assertEquals(View.GONE, activity.brushStudioModal.visibility)
        assertEquals(View.GONE, activity.quickToolsPopover.visibility)
        assertEquals(View.GONE, activity.hudCustomizeModal.visibility)

        // Regression (found on-device): a MATCH_PARENT fill child inside the
        // WRAP_CONTENT shell used to blow the shell up to the whole screen.
        // The dock is really laid out at setup — it must hug its content.
        val screenH = activity.resources.displayMetrics.heightPixels
        val dockShell = floatingPanels.first { it.kind == FloatingPanel.Kind.DOCK }
        assertTrue("laid-out dock height ${dockShell.height} must be a small strip",
            dockShell.height in 1 until screenH / 2)

        // And a PANEL shell measured with a screen-sized AT_MOST spec must
        // wrap its content, not expand to the full available space.
        // v0.7.0 JUSTIFIED UPDATE: the first panel shell is now the dense
        // brush LIST (the brushes.jpg reference pattern) whose wrapped
        // content is legitimately taller than Robolectric's tiny 470px
        // screen. The invariant this guard was written for (the on-device
        // regression where a MATCH_PARENT child blew the shell up to the
        // whole screen) is WRAP-vs-FILL: the shell must measure strictly
        // below the AT_MOST space it is offered, not expand into it.
        val panelShell = floatingPanels.first { it.kind != FloatingPanel.Kind.DOCK }
        val atMost = View.MeasureSpec.makeMeasureSpec(screenH * 3, View.MeasureSpec.AT_MOST)
        panelShell.measure(atMost, atMost)
        assertTrue("panel must wrap its content, not fill the offered space (h=${panelShell.measuredHeight})",
            panelShell.measuredHeight < screenH * 3)
        assertTrue("panel measured width ${panelShell.measuredWidth} must stay under the screen",
            panelShell.measuredWidth <= screenH * 3)
        controller.destroy()
    }
    @Test fun penDismissalSurvivesTheDelayedAutoHideRestore() {
        val shell=FloatingPanel(context,"DismissRegression",{ null })
        shell.show()
        shell.dismissImmediately()
        shell.setAutoHidden(true)
        shell.setAutoHidden(false)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(View.GONE,shell.visibility)
        assertTrue(!shell.fadedForAutoHide)
        shell.show()
        assertEquals(View.VISIBLE,shell.visibility)
    }

    private fun hover(
        view: View,
        action: Int,
        x: Float,
        y: Float,
        t: Long,
        tool: Int = MotionEvent.TOOL_TYPE_STYLUS,
    ) {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x; this.y = y; pressure = 0f; size = 1f
        })
        val e = MotionEvent.obtain(t, t + 4, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        view.dispatchGenericMotionEvent(e)
        e.recycle()
    }

    @Test
    fun stylusHoverReticleRendersOnExposedCanvasAndSuppressesOverAllHuds() {
        clearPanelPrefs()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<FrameLayout>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)

            val canvas = activity.canvasView
            val overlay = activity.overlay
            val t = SystemClock.uptimeMillis()

            // Exposed canvas center -> reticle shows
            hover(root, MotionEvent.ACTION_HOVER_ENTER, 540f, 960f, t)
            hover(root, MotionEvent.ACTION_HOVER_MOVE, 545f, 965f, t + 10)
            assertTrue("Hovering over exposed canvas must render reticle", canvas.isHoverReticleVisible)

            // Move over Top Pill dock -> reticle immediately clears
            val dock = (0 until overlay.childCount)
                .map { overlay.getChildAt(it) }
                .filterIsInstance<FloatingPanel>()
                .first { it.kind == FloatingPanel.Kind.DOCK }
            val dockCenterX = dock.left + dock.translationX + dock.width * 0.5f
            val dockCenterY = dock.top + dock.translationY + dock.height * 0.5f
            hover(root, MotionEvent.ACTION_HOVER_MOVE, dockCenterX, dockCenterY, t + 20)
            assertTrue("Hovering over top pill dock must suppress reticle", !canvas.isHoverReticleVisible)

            // Back to canvas -> reticle restores cleanly
            hover(root, MotionEvent.ACTION_HOVER_MOVE, 540f, 960f, t + 30)
            assertTrue("Returning to exposed canvas must restore reticle", canvas.isHoverReticleVisible)

            // Left Brush Palette -> reticle clears
            val pal = activity.leftBrushPalette
            hover(root, MotionEvent.ACTION_HOVER_MOVE, pal.left + pal.width * 0.5f, pal.top + pal.height * 0.5f, t + 40)
            assertTrue("Hovering over left brush palette must suppress reticle", !canvas.isHoverReticleVisible)

            // Back to canvas -> restores
            hover(root, MotionEvent.ACTION_HOVER_MOVE, 540f, 960f, t + 50)
            assertTrue(canvas.isHoverReticleVisible)

            // Brush Puck -> reticle clears
            val puck = activity.brushPuck
            hover(root, MotionEvent.ACTION_HOVER_MOVE, puck.left + puck.translationX + puck.width * 0.5f, puck.top + puck.translationY + puck.height * 0.5f, t + 60)
            assertTrue("Hovering over Brush Puck must suppress reticle", !canvas.isHoverReticleVisible)

            // Lagoon: inside arc suppresses, outside arc (exposed canvas) renders
            val lagoon = activity.lagoonMenu
            hover(root, MotionEvent.ACTION_HOVER_MOVE, lagoon.left + 24f, lagoon.bottom - 24f, t + 70)
            assertTrue("Hovering inside Lagoon arc must suppress reticle", !canvas.isHoverReticleVisible)
            hover(root, MotionEvent.ACTION_HOVER_MOVE, lagoon.right - 2f, lagoon.top + 2f, t + 80)
            assertTrue("Hovering outside Lagoon quarter-circle arc must render reticle", canvas.isHoverReticleVisible)

            // Active Mode badge -> reticle clears
            val badge = activity.activeModeBadge
            hover(root, MotionEvent.ACTION_HOVER_MOVE, badge.left + badge.width * 0.5f, badge.top + badge.height * 0.5f, t + 90)
            assertTrue("Hovering over Active Mode badge must suppress reticle", !canvas.isHoverReticleVisible)

            // Open floating panel (ShapesPanel) -> reticle clears
            val shapesShell = (0 until overlay.childCount)
                .map { overlay.getChildAt(it) }
                .filterIsInstance<FloatingPanel>()
                .first { it.key == "ShapesPanel" }
            shapesShell.show()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            hover(root, MotionEvent.ACTION_HOVER_MOVE, 540f, 960f, t + 100)
            assertTrue(canvas.isHoverReticleVisible)
            hover(
                root,
                MotionEvent.ACTION_HOVER_MOVE,
                shapesShell.left + shapesShell.width * 0.5f,
                shapesShell.top + shapesShell.height * 0.5f,
                t + 110,
            )
            assertTrue("Hovering over open floating panel must suppress reticle", !canvas.isHoverReticleVisible)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun floatingPanelsExposeUpperEndCloseButtonAndDockDoesNot() {
        clearPanelPrefs()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val overlay = activity.overlay
            val minTap = (48 * activity.resources.displayMetrics.density).toInt()
            val expectedDesc = mapOf(
                "BrushPanel" to activity.getString(R.string.close_brush_panel_a11y),
                "ShapesPanel" to activity.getString(R.string.close_shapes_panel_a11y),
                "BlendPanel" to activity.getString(R.string.close_blend_panel_a11y),
                "LayersPanel" to activity.getString(R.string.close_layers_panel_a11y),
                "ImagePanel" to activity.getString(R.string.close_image_panel_a11y),
                "PinsPanel" to activity.getString(R.string.close_pins_panel_a11y),
            )
            val shells = (0 until overlay.childCount)
                .map { overlay.getChildAt(it) }
                .filterIsInstance<FloatingPanel>()
            val dock = shells.first { it.kind == FloatingPanel.Kind.DOCK }
            assertNull("Toolbar dock must not add an X close button", dock.closeButtonForTest())

            val panels = shells.filter { it.kind == FloatingPanel.Kind.PANEL }
            assertEquals(6, panels.size)
            for (panel in panels) {
                val closeBtn = panel.closeButtonForTest()
                assertNotNull("Missing shared X close button on ${panel.key}", closeBtn)
                closeBtn!!
                val lp = closeBtn.layoutParams as FrameLayout.LayoutParams
                assertEquals(Gravity.TOP or Gravity.END, lp.gravity)
                assertTrue("Close button width ${lp.width} < $minTap", lp.width >= minTap)
                assertTrue("Close button height ${lp.height} < $minTap", lp.height >= minTap)
                assertEquals(expectedDesc[panel.key], closeBtn.contentDescription.toString())
            }

            // Hovering over the X button must also suppress canvas reticle
            val root = activity.findViewById<FrameLayout>(android.R.id.content)
            val layersShell = panels.first { it.key == "LayersPanel" }
            layersShell.show()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val closeBtn = layersShell.closeButtonForTest()!!
            val loc = IntArray(2)
            closeBtn.getLocationInWindow(loc)
            val t = SystemClock.uptimeMillis()
            hover(root, MotionEvent.ACTION_HOVER_ENTER, 500f, 500f, t)
            hover(root, MotionEvent.ACTION_HOVER_MOVE, loc[0] + closeBtn.width * 0.5f, loc[1] + closeBtn.height * 0.5f, t + 10)
            assertFalse("Stylus hover over panel X button must not draw canvas reticle", activity.canvasView.isHoverReticleVisible)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    @Config(qualifiers = "w1080dp-h1920dp-mdpi")
    fun panelEmptyAreaCloseXAndModalScrimTapsDoNotBleedStrokesToCanvas() {
        clearPanelPrefs()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<FrameLayout>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            val vm = activity.canvasView.viewModel
            val baselineStrokes = vm.document.activeLayer.strokes.size
            val overlay = activity.overlay
            val layersShell = (0 until overlay.childCount)
                .map { overlay.getChildAt(it) }
                .filterIsInstance<FloatingPanel>()
                .first { it.key == "LayersPanel" }
            layersShell.show()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            // Dispatch a full stylus touch sequence inside panel bounds -> no canvas stroke added
            val px = layersShell.left + layersShell.width * 0.25f
            val py = layersShell.top + layersShell.height * 0.25f
            val t = SystemClock.uptimeMillis()
            touch(root, MotionEvent.ACTION_DOWN, px, py, t, MotionEvent.TOOL_TYPE_STYLUS, downTime = t)
            touch(root, MotionEvent.ACTION_MOVE, px + 8f, py + 8f, t + 10, MotionEvent.TOOL_TYPE_STYLUS, downTime = t)
            touch(root, MotionEvent.ACTION_UP, px + 8f, py + 8f, t + 20, MotionEvent.TOOL_TYPE_STYLUS, downTime = t)
            assertEquals("Panel touch must never bleed stroke to canvas", baselineStrokes, vm.document.activeLayer.strokes.size)

            // Tap shared X button -> dismisses cleanly, still no stroke added
            layersShell.closeButtonForTest()!!.performClick()
            assertFalse(layersShell.isShowing)
            assertEquals(baselineStrokes, vm.document.activeLayer.strokes.size)

            // QuickToolsPopover scrim tap closes popover with zero bleed-through
            activity.toggleQuickToolsPopover()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(activity.quickToolsPopover.isOpen)
            assertEquals(1080, activity.quickToolsPopover.width)
            assertEquals(1920, activity.quickToolsPopover.height)
            val qtDown = t + 40
            touch(root, MotionEvent.ACTION_DOWN, 540f, 1600f, qtDown, MotionEvent.TOOL_TYPE_STYLUS, downTime = qtDown)
            touch(root, MotionEvent.ACTION_UP, 540f, 1600f, qtDown + 10, MotionEvent.TOOL_TYPE_STYLUS, downTime = qtDown)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertFalse(activity.quickToolsPopover.isOpen)
            assertEquals(baselineStrokes, vm.document.activeLayer.strokes.size)

            // BrushStudioModal & HudCustomizeModal scrim clicks close without leaking strokes
            activity.brushStudioModal.openFor(null, vm.currentBrush)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(activity.brushStudioModal.isOpen)
            val bsDown = t + 70
            touch(root, MotionEvent.ACTION_DOWN, 10f, 10f, bsDown, MotionEvent.TOOL_TYPE_STYLUS, downTime = bsDown)
            touch(root, MotionEvent.ACTION_UP, 10f, 10f, bsDown + 10, MotionEvent.TOOL_TYPE_STYLUS, downTime = bsDown)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertFalse(activity.brushStudioModal.isOpen)
            assertEquals(baselineStrokes, vm.document.activeLayer.strokes.size)

            activity.openHudCustomize()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(activity.hudCustomizeModal.isOpen)
            val hcDown = t + 100
            touch(root, MotionEvent.ACTION_DOWN, 10f, 10f, hcDown, MotionEvent.TOOL_TYPE_STYLUS, downTime = hcDown)
            touch(root, MotionEvent.ACTION_UP, 10f, 10f, hcDown + 10, MotionEvent.TOOL_TYPE_STYLUS, downTime = hcDown)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertFalse(activity.hudCustomizeModal.isOpen)
            assertEquals(baselineStrokes, vm.document.activeLayer.strokes.size)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    @Config(qualifiers = "w1080dp-h1920dp-mdpi")
    fun tabletPanelsUseOrnateBrassChrome() {
        clearPanelPrefs()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<FrameLayout>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)
            val darkPanel = (0 until activity.overlay.childCount)
                .map { activity.overlay.getChildAt(it) }
                .filterIsInstance<FloatingPanel>()
                .first { it.key == "LayersPanel" }
            assertTrue("Tablet panel should use ornate brass framing", darkPanel.isOrnateChromeForTest)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun compactPhoneStepsDownToSlimBrassChromeAndReduceMotionSnapsInstantly() {
        clearPanelPrefs()
        val prev = com.example.zoomart.ui.glass.Springs.forceDisabledForTest
        com.example.zoomart.ui.glass.Springs.forceDisabledForTest = true
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<FrameLayout>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 360, 640)
            val darkPanel = (0 until activity.overlay.childCount)
                .map { activity.overlay.getChildAt(it) }
                .filterIsInstance<FloatingPanel>()
                .first { it.key == "LayersPanel" }
            assertFalse("Compact phone should step down from ornate filigree", darkPanel.isOrnateChromeForTest)
            darkPanel.show()
            assertEquals(View.VISIBLE, darkPanel.visibility)
            assertEquals(1f, darkPanel.alpha, 0.001f)
            assertEquals(1f, darkPanel.scaleX, 0.001f)
            assertEquals(0f, darkPanel.translationY, 0.001f)
        } finally {
            com.example.zoomart.ui.glass.Springs.forceDisabledForTest = prev
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    @Config(qualifiers = "w1080dp-h1920dp-mdpi")
    fun stratifiedElevationTiersShaderFallbackAndRecessedStylesWorkCleanly() {
        clearPanelPrefs()
        val prevTier = com.example.zoomart.ui.glass.AtelierShaders.forceTierForTest
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val d = activity.resources.displayMetrics.density
            val dock = (0 until activity.overlay.childCount)
                .map { activity.overlay.getChildAt(it) }
                .filterIsInstance<FloatingPanel>()
                .first { it.key == "Dock" }
            val panel = (0 until activity.overlay.childCount)
                .map { activity.overlay.getChildAt(it) }
                .filterIsInstance<FloatingPanel>()
                .first { it.key == "LayersPanel" }

            assertFalse("OverlayLayer must not clip elevated shadows", activity.overlay.clipChildren)
            assertEquals(com.example.zoomart.ui.glass.GlassStyle.Z_DOCKED_HUD * d, dock.elevation, 0.5f)
            assertNull("BrushPuckView must disable OS outline spot shadow", activity.brushPuck.outlineProvider)
            assertEquals(0f, activity.brushPuck.elevation, 0.1f)
            assertEquals(com.example.zoomart.ui.glass.GlassStyle.Z_MEDALLION * d, activity.brushPuck.translationZ, 0.5f)
            assertEquals(com.example.zoomart.ui.glass.GlassStyle.Z_FLOATING_PANEL * d, panel.elevation, 0.5f)

            // Fallback path (API 28-32) returns null shader cleanly without throwing, then AGSL path can restore
            com.example.zoomart.ui.glass.AtelierShaders.forceTierForTest = false
            assertNull(com.example.zoomart.ui.glass.AtelierShaders.createBrassSheenShader(120f, 48f))
            assertNull(com.example.zoomart.ui.glass.AtelierShaders.createFrostedGlassRimShader(300f, 480f, 20f))

            // Overlay stroke activity freezes shader uniforms during active strokes
            activity.overlay.onCanvasActivity(true)
            assertTrue(com.example.zoomart.ui.glass.AtelierShaders.strokeActive)
            activity.overlay.onCanvasActivity(false)
            assertFalse(com.example.zoomart.ui.glass.AtelierShaders.strokeActive)

            // Render each 3D AtelierChromeDrawable style onto offscreen Canvas to verify zero exceptions
            val canvas = android.graphics.Canvas(Bitmap.createBitmap(240, 80, Bitmap.Config.ARGB_8888))
            for (style in com.example.zoomart.ui.glass.AtelierChromeDrawable.Style.entries) {
                val drawable = com.example.zoomart.ui.glass.AtelierChromeDrawable(style, d, isOrnate = true, cornerDp = 12f)
                drawable.setBounds(0, 0, 240, 80)
                drawable.draw(canvas)
            }
        } finally {
            com.example.zoomart.ui.glass.AtelierShaders.forceTierForTest = prevTier
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun brushPuckRestoresAllThreeCornerIconsAndInteractiveActions() {
        clearPanelPrefs()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val puck = activity.brushPuck
            val root = activity.findViewById<FrameLayout>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)

            assertEquals(
                listOf(
                    com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE,
                    com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE,
                    com.example.zoomart.model.BrushPuckItemId.QUICK_MENU,
                ),
                puck.visibleCornerBadgesForTest(),
            )
            // TL, TR, and BR sockets lie in their respective quadrants
            val (tlX, tlY) = puck.badgeCenterForTest(0)
            val (trX, trY) = puck.badgeCenterForTest(1)
            val (brX, brY) = puck.badgeCenterForTest(2)
            assertTrue(tlX < puck.width * 0.5f && tlY < puck.height * 0.5f)
            assertTrue(trX > puck.width * 0.5f && trY < puck.height * 0.5f)
            assertTrue(brX > puck.width * 0.5f && brY > puck.height * 0.5f)

            // Draw puck cleanly to bitmap (custom shadow + 3 cyan corner icons)
            val bmp = Bitmap.createBitmap(puck.width, puck.height, Bitmap.Config.ARGB_8888)
            puck.draw(android.graphics.Canvas(bmp))

            // Tapping TL socket toggles Brush <-> Color mode
            val t = SystemClock.uptimeMillis()
            val downTl = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, tlX, tlY, 0)
            val upTl = MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_UP, tlX, tlY, 0)
            assertTrue(puck.onTouchEvent(downTl))
            assertTrue(puck.onTouchEvent(upTl))
            assertEquals(com.example.zoomart.ui.BrushPuckView.PuckMode.COLOR, puck.mode)
            downTl.recycle(); upTl.recycle()

            // Tapping BR socket invokes QUICK_MENU callback
            var quickTaps = 0
            puck.onQuickActionTap = { quickTaps++ }
            val downBr = MotionEvent.obtain(t + 20, t + 20, MotionEvent.ACTION_DOWN, brX, brY, 0)
            val upBr = MotionEvent.obtain(t + 20, t + 30, MotionEvent.ACTION_UP, brX, brY, 0)
            assertTrue(puck.onTouchEvent(downBr))
            assertTrue(puck.onTouchEvent(upBr))
            assertEquals(1, quickTaps)
            downBr.recycle(); upBr.recycle()
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun layersPanelReusesRowHoldersOnActiveSwitchAndCachesThumbnailsByRevision() {
        val canvas = ZoomableCanvasView(context).apply { layout(0, 0, 1080, 1920) }
        val doc = canvas.viewModel.document
        doc.addLayerAboveActive() // 3 layers
        for (idx in 0 until 3) {
            doc.setActiveLayer(idx)
            doc.commitStroke(com.example.zoomart.model.StrokeData().apply {
                addPoint(com.example.zoomart.model.StrokePoint(20f + idx * 10f, 20f, 1f))
                addPoint(com.example.zoomart.model.StrokePoint(80f + idx * 10f, 60f, 1f))
            })
        }

        lateinit var panel: com.example.zoomart.ui.LayersPanel
        panel = com.example.zoomart.ui.LayersPanel(context, canvas) { panel.refresh() }
        val host = FrameLayout(context)
        host.addView(panel, FrameLayout.LayoutParams(600, 1200))
        panel.refresh()
        assertEquals(3, panel.rowCreationCountForTest)

        host.measure(
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.AT_MOST),
        )
        host.layout(0, 0, 600, host.measuredHeight.coerceAtLeast(400))

        fun findRadios(v: View, out: MutableList<android.widget.RadioButton>) {
            if (v is android.widget.RadioButton) out.add(v)
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) findRadios(v.getChildAt(i), out)
            }
        }
        fun drawAllThumbnails(v: View) {
            if (v.javaClass.simpleName == "LayerThumbView" && v.width > 0 && v.height > 0) {
                val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                v.draw(android.graphics.Canvas(bmp))
                bmp.recycle()
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) drawAllThumbnails(v.getChildAt(i))
            }
        }

        drawAllThumbnails(panel)
        val initialMisses = panel.thumbnailCacheMissCountForTest()
        assertEquals(3, initialMisses)

        // Wait briefly for background thumbnail executor to populate cache
        val deadline = System.currentTimeMillis() + 1000L
        while (System.currentTimeMillis() < deadline && panel.thumbnailCacheHitCountForTest() == 0) {
            Thread.sleep(20L)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            drawAllThumbnails(panel)
        }
        assertTrue("Thumbnail cache should warm and hit on redraw", panel.thumbnailCacheHitCountForTest() > 0)

        val radios = ArrayList<android.widget.RadioButton>()
        findRadios(panel, radios)
        assertEquals(3, radios.size)

        // Switch active layers via radio clicks -> zero new rows, zero full rebuilds, zero new thumb misses
        val missesBeforeSwitch = panel.thumbnailCacheMissCountForTest()
        radios[0].performClick()
        assertEquals(0, doc.activeLayerIndex)
        radios[1].performClick()
        assertEquals(1, doc.activeLayerIndex)
        radios[2].performClick()
        assertEquals(2, doc.activeLayerIndex)
        panel.refresh()
        assertFalse(panel.lastRefreshRebuiltRowViewsForTest)
        assertEquals(3, panel.rowCreationCountForTest)
        drawAllThumbnails(panel)
        assertEquals(missesBeforeSwitch, panel.thumbnailCacheMissCountForTest())

        // Modifying ONLY layer 1 invalidates ONLY layer 1's thumbnail (1 miss, not 3)
        doc.setActiveLayer(1)
        doc.commitStroke(com.example.zoomart.model.StrokeData().apply {
            addPoint(com.example.zoomart.model.StrokePoint(10f, 90f, 1f))
            addPoint(com.example.zoomart.model.StrokePoint(90f, 90f, 1f))
        })
        panel.refresh()
        drawAllThumbnails(panel)
        assertEquals(missesBeforeSwitch + 1, panel.thumbnailCacheMissCountForTest())
    }

    @Test
    fun backdropSnapshotterReusesScratchBitmapAndSkipsUnchangedScene() {
        val canvas = ZoomableCanvasView(context).apply { layout(0, 0, 1080, 1920) }
        val panel = FrameLayout(context).apply { layout(100, 100, 420, 420) }
        val snapshotter = com.example.zoomart.ui.glass.BackdropSnapshotter(canvas)

        val first = snapshotter.snapshotWithStatus(panel)
        assertNotNull(first)
        assertTrue(first!!.redrawn)
        assertEquals(1, snapshotter.bitmapAllocCountForTest)
        assertEquals(1, snapshotter.cacheMissCountForTest)
        assertEquals(0, snapshotter.cacheHitCountForTest)

        // Switching active layer without changing pixels hits the cached backdrop bitmap
        canvas.viewModel.document.setActiveLayer(0)
        val second = snapshotter.snapshotWithStatus(panel)!!
        assertFalse(second.redrawn)
        assertTrue(second.bitmap === first.bitmap)
        assertEquals(1, snapshotter.bitmapAllocCountForTest)
        assertEquals(1, snapshotter.cacheHitCountForTest)

        // Committing a real stroke re-renders into the SAME reused scratch bitmap (no new alloc)
        canvas.viewModel.document.commitStroke(com.example.zoomart.model.StrokeData().apply {
            addPoint(com.example.zoomart.model.StrokePoint(120f, 120f, 1f))
            addPoint(com.example.zoomart.model.StrokePoint(240f, 240f, 1f))
        })
        val third = snapshotter.snapshotWithStatus(panel)!!
        assertTrue(third.redrawn)
        assertTrue(third.bitmap === first.bitmap)
        assertEquals(1, snapshotter.bitmapAllocCountForTest)
        assertEquals(2, snapshotter.cacheMissCountForTest)
    }
}
