package com.example.zoomart

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.zoomart.model.BrushCategory
import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.SessionJournal
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokePoint
import com.example.zoomart.ui.BrushPuckView
import com.example.zoomart.ui.BrushStudioModal
import com.example.zoomart.ui.ZoomableCanvasView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiWindowPhoneMatrixTest {

    private fun assertViewportLayoutAndBounds(w: Int, h: Int, expectRtl: Boolean = false) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            val root = main.findViewById<View>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, w, h)
            assertEquals(11, main.overlay.childCount)
            assertTrue(main.canvasView.width == w && main.canvasView.height == h)
            if (expectRtl) {
                assertEquals(View.LAYOUT_DIRECTION_RTL, root.layoutDirection)
            }

            // Open BrushStudioModal and verify it fits completely inside the viewport
            main.brushStudioModal.openFor(null, BrushSpec())
            root.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, w, h)
            assertTrue(main.brushStudioModal.isOpen)
            assertTrue(main.brushStudioModal.width <= w)
            assertTrue(main.brushStudioModal.height <= h)

            // Verify Lagoon, BrushPuck, and LeftBrushPalette remain clamped within parent bounds
            main.overlay.reclampHudWidgets()
            for (hud in listOf(main.lagoonMenu, main.brushPuck, main.leftBrushPalette)) {
                val left = hud.left + hud.translationX
                val top = hud.top + hud.translationY
                assertTrue("${hud.javaClass.simpleName} left=$left < 0 in ${w}x$h", left >= -1f)
                assertTrue("${hud.javaClass.simpleName} top=$top < 0 in ${w}x$h", top >= -1f)
                assertTrue("${hud.javaClass.simpleName} right=${left + hud.width} > $w", left + hud.width <= w + 1f)
                assertTrue("${hud.javaClass.simpleName} bottom=${top + hud.height} > $h", top + hud.height <= h + 1f)
            }
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun phonePortraitMatrix() = assertViewportLayoutAndBounds(360, 640)

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    fun phoneLandscapeMatrix() = assertViewportLayoutAndBounds(640, 360)

    @Test
    @Config(qualifiers = "w320dp-h480dp-mdpi")
    fun compactSplitScreenMatrix() = assertViewportLayoutAndBounds(320, 480)

    @Test
    @Config(qualifiers = "w320dp-h320dp-mdpi")
    fun tightSquareSplitMatrix() = assertViewportLayoutAndBounds(320, 320)

    @Test
    @Config(qualifiers = "w600dp-h900dp-mdpi")
    fun tabletSplitMatrix() = assertViewportLayoutAndBounds(600, 900)

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w360dp-h640dp-mdpi")
    fun rtlPhoneMatrix() = assertViewportLayoutAndBounds(360, 640, expectRtl = true)

    @Test
    fun recreationPreservesToolBrushStudioAndHudState() {
        val saved = Bundle()
        val c1 = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val m1 = c1.get()
            val root = m1.findViewById<View>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)

            m1.canvasView.tool = ZoomableCanvasView.Tool.SHAPE
            m1.canvasView.canvasRotationDegrees = 25f
            m1.canvasView.viewModel.currentBrush = m1.canvasView.viewModel.currentBrush.copy(
                baseWidthWorld = 48f,
                glazeMode = true,
                color = Color.MAGENTA,
            )
            m1.leftBrushPalette.activeCategory = BrushCategory.AIRBRUSH_PAINT
            m1.leftBrushPalette.setDrawerOpen(true)
            m1.brushPuck.restorePuckState(BrushPuckView.PuckMode.COLOR, 80f, -60f)
            m1.brushStudioModal.openFor(null, m1.canvasView.viewModel.currentBrush.copy(baseWidthWorld = 64f))
            m1.brushStudioModal.restoreState(
                m1.canvasView.viewModel.currentBrush.copy(baseWidthWorld = 64f),
                null,
                BrushStudioModal.Tab.WET_MIX,
            )

            c1.saveInstanceState(saved)
        } finally {
            c1.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }

        val c2 = Robolectric.buildActivity(MainActivity::class.java, Intent()).create(saved).start().resume().visible()
        try {
            val m2 = c2.get()
            assertEquals(11, m2.overlay.childCount)
            assertEquals(ZoomableCanvasView.Tool.SHAPE, m2.canvasView.tool)
            assertEquals(25f, m2.canvasView.canvasRotationDegrees, 0.01f)
            assertEquals(48f, m2.canvasView.viewModel.currentBrush.baseWidthWorld, 0.01f)
            assertTrue(m2.canvasView.viewModel.currentBrush.glazeMode)
            assertEquals(Color.MAGENTA, m2.canvasView.viewModel.currentBrush.color)
            assertTrue(m2.leftBrushPalette.drawerOpen)
            assertEquals(BrushCategory.AIRBRUSH_PAINT, m2.leftBrushPalette.activeCategory)
            assertEquals(BrushPuckView.PuckMode.COLOR, m2.brushPuck.mode)
            assertTrue(m2.brushStudioModal.isOpen)
            assertEquals(BrushStudioModal.Tab.WET_MIX, m2.brushStudioModal.currentTab)
            assertEquals(64f, m2.brushStudioModal.currentWorkingSpec.baseWidthWorld, 0.01f)
        } finally {
            c2.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun multiWindowModeChangeCancelsStrokeAndReclampsOffscreenHud() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            val root = main.findViewById<View>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1080, 1920)

            // Begin active stroke without lifting stylus
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 400f, 400f, 0)
            val props = arrayOf(MotionEvent.PointerProperties().apply {
                id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS
            })
            val coords = arrayOf(MotionEvent.PointerCoords().apply { x = 400f; y = 400f; pressure = 1f })
            val stylusDown = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            main.canvasView.dispatchTouchEvent(stylusDown)
            down.recycle()
            stylusDown.recycle()

            // Move puck far off-screen and shrink viewport to split-screen size
            main.brushPuck.translationX = 2000f
            main.brushPuck.translationY = 2000f
            root.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 320, 480)

            main.onMultiWindowModeChanged(true, Configuration(main.resources.configuration))

            assertNull(main.canvasView.viewModel.inProgress)
            assertEquals(11, main.overlay.childCount)
            assertTrue(main.brushPuck.left + main.brushPuck.translationX + main.brushPuck.width <= 321f)
            assertTrue(main.brushPuck.top + main.brushPuck.translationY + main.brushPuck.height <= 481f)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun imeInsetsApplyWithoutAccumulatingAndClearOnDismiss() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            val contentParent = main.findViewById<ViewGroup>(android.R.id.content)
            val rootContent = contentParent.getChildAt(0)
            val imeInsets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 260))
                .build()
            ViewCompat.dispatchApplyWindowInsets(rootContent, imeInsets)
            assertEquals(260, rootContent.paddingBottom)

            // Repeated dispatch must not double padding
            ViewCompat.dispatchApplyWindowInsets(rootContent, imeInsets)
            assertEquals(260, rootContent.paddingBottom)

            val cleared = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.NONE)
                .build()
            ViewCompat.dispatchApplyWindowInsets(rootContent, cleared)
            assertEquals(0, rootContent.paddingBottom)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun safPauseInterruptionFlushesCommittedStrokesAndCancelsLiveStroke() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val main = controller.get()
        val sessionFile = File(main.filesDir, "zoomart_session.json")
        try {
            val committed = StrokeData(BrushSpec(baseWidthWorld = 20f, color = Color.RED)).apply {
                addPoint(StrokePoint(10f, 10f, 1f))
                addPoint(StrokePoint(80f, 90f, 1f))
            }
            main.canvasView.viewModel.document.commitStroke(committed)
            main.canvasView.viewModel.beginStrokeAtScreen(120f, 120f, 1f)
            assertFalse(main.canvasView.viewModel.inProgress == null)

            controller.pause()
            SessionJournal.flush(500L)
            SessionWriter.awaitIdle()

            assertNull(main.canvasView.viewModel.inProgress)
            val latest = SessionWriter.latest(sessionFile)
                ?: SessionJournal.recover(sessionFile, null).session
            assertEquals(1, latest!!.document.activeLayer.strokes.size)
        } finally {
            controller.stop().destroy()
            SessionWriter.awaitIdle()
        }
    }
}
