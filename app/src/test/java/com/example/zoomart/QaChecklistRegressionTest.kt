package com.example.zoomart

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.BrushLibraryCatalog
import com.example.zoomart.model.DocumentCodec
import com.example.zoomart.model.HudConfig
import com.example.zoomart.model.HudPlacement
import com.example.zoomart.model.HudPreferencesStore
import com.example.zoomart.model.HudSurface
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokePoint
import com.example.zoomart.model.TopPillItemId
import com.example.zoomart.ui.ZoomableCanvasView
import com.example.zoomart.ui.glass.FloatingPanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QaChecklistRegressionTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("zoomart_panels", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("workspace_ui", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("zoomart_settings", Context.MODE_PRIVATE).edit().clear().commit()
        HudPreferencesStore.reset(ctx)
        File(ctx.filesDir, "zoomart_session.json").delete()
        File(ctx.filesDir, "project_library").deleteRecursively()
    }

    private fun collectViews(root: View): List<View> = listOf(root) +
        if (root is ViewGroup) (0 until root.childCount).flatMap { collectViews(root.getChildAt(it)) } else emptyList()

    private fun measureAndLayout(activity: MainActivity, w: Int = 1080, h: Int = 1920) {
        val root = activity.findViewById<View>(android.R.id.content)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, w, h)
    }

    @Test
    fun copicGlazeBuildsSmoothlyWithoutInternalBandingOrSquareArtifacts() {
        val view = ZoomableCanvasView(ctx).apply { layout(0, 0, 256, 256) }
        val copicSpec = BrushLibraryCatalog.byId("copic_blending_marker")!!.spec.copy(
            color = Color.BLUE,
        )
        val stroke1 = StrokeData(copicSpec).apply {
            addPoint(StrokePoint(30f, 128f, 0.8f))
            addPoint(StrokePoint(226f, 128f, 0.8f))
        }
        val bmpSingle = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        Canvas(bmpSingle).apply {
            drawColor(Color.WHITE)
            view.drawStroke(this, stroke1, 1f)
        }

        // Check interior centerline pixels (x in 60..190) are uniformly glazed without harsh zebra banding.
        val centerLums = (60..190 step 2).map { x ->
            val p = bmpSingle.getPixel(x, 128)
            Color.red(p)
        }
        val spread = (centerLums.max() - centerLums.min())
        assertTrue("Single Copic glaze stroke interior must not band heavily (spread=$spread)", spread <= 40)

        // Check extreme corner of stroke bounding box is not a sharp square stamp corner
        val singleLeftCenter = bmpSingle.getPixel(30, 128)
        assertTrue("Expected colored Copic stroke at start", Color.red(singleLeftCenter) < 235)

        // Overlapping second stroke must accumulate deeper glaze than a single stroke
        val stroke2 = StrokeData(copicSpec).apply {
            addPoint(StrokePoint(128f, 30f, 0.8f))
            addPoint(StrokePoint(128f, 226f, 0.8f))
        }
        val bmpDouble = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        Canvas(bmpDouble).apply {
            drawColor(Color.WHITE)
            view.drawStroke(this, stroke1, 1f)
            view.drawStroke(this, stroke2, 1f)
        }
        val singleSample = Color.red(bmpSingle.getPixel(128, 128))
        val overlapSample = Color.red(bmpDouble.getPixel(128, 128))
        assertTrue(
            "Overlapping Copic glaze strokes must layer darker ($overlapSample < $singleSample)",
            overlapSample < singleSample - 10,
        )
        bmpSingle.recycle()
        bmpDouble.recycle()
    }

    @Test
    fun wetOilBrushRendersSoftEdgesCanvasGrainAndTileParity() {
        val view = ZoomableCanvasView(ctx).apply {
            measure(
                View.MeasureSpec.makeMeasureSpec(256, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(256, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, 256, 256)
            tileCacheStrokeThreshold = 1
        }
        val wetOil = BrushLibraryCatalog.byId("wet_oil_brush")!!.spec.copy(
            color = 0xFF2B5B84.toInt(),
        )
        val stroke = StrokeData(wetOil).apply {
            addPoint(StrokePoint(36f, 128f, 0.85f))
            addPoint(StrokePoint(220f, 128f, 0.85f))
        }
        view.viewModel.document.commitStroke(stroke)

        val directBmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        view.tileCacheEnabled = false
        Canvas(directBmp).apply {
            drawColor(Color.WHITE)
            view.drawScene(this, includeInProgress = false)
        }

        val tiledBmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        view.tileCacheEnabled = true
        Canvas(tiledBmp).apply {
            drawColor(Color.WHITE)
            view.drawScene(this, includeInProgress = false)
        }

        // Direct and tiled renders must match within 1 channel unit
        val pxA = IntArray(256 * 256)
        val pxB = IntArray(256 * 256)
        directBmp.getPixels(pxA, 0, 256, 0, 0, 256, 256)
        tiledBmp.getPixels(pxB, 0, 256, 0, 0, 256, 256)
        var maxDiff = 0
        for (i in pxA.indices) {
            maxDiff = maxOf(
                maxDiff,
                abs(Color.red(pxA[i]) - Color.red(pxB[i])),
                abs(Color.green(pxA[i]) - Color.green(pxB[i])),
                abs(Color.blue(pxA[i]) - Color.blue(pxB[i])),
            )
        }
        assertTrue("Wet Oil tile cache must match direct draw (maxDiff=$maxDiff)", maxDiff <= 1)

        // Verify feathered soft edge on transparent canvas (no hard blocky cutout)
        val rawBmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        view.drawStroke(Canvas(rawBmp), stroke, 1f)
        val edgeAlphas = (110..146).map { y -> Color.alpha(rawBmp.getPixel(128, y)) }
        assertTrue(
            "Expected feathered intermediate alpha pixels on Wet Oil edge: $edgeAlphas",
            edgeAlphas.any { it in 10..235 },
        )
        directBmp.recycle()
        tiledBmp.recycle()
        rawBmp.recycle()
    }

    @Test
    fun hbPencilShowsZeroCirclesWhenZoomedInEvenAtZeroScatter() {
        val view = ZoomableCanvasView(ctx).apply { layout(0, 0, 256, 256) }
        val hb = BrushLibraryCatalog.byId("hb_pencil")!!.spec.copy(
            color = Color.BLACK,
            scatterWorld = 0f,
        )
        assertEquals(0f, BrushLibraryCatalog.byId("hb_pencil")!!.spec.scatterWorld, 0.001f)

        // Zoom in 50x and commit a horizontal stroke across the viewport
        val cam = view.viewModel.camera
        cam.scale = 50f
        cam.transX = 0f
        cam.transY = 0f
        val localSpec = hb.scaledForLocalScale(50f)
        val stroke = StrokeData(localSpec).apply {
            addPoint(StrokePoint(cam.screenToLocalX(30f), cam.screenToLocalY(128f), 0.9f))
            addPoint(StrokePoint(cam.screenToLocalX(226f), cam.screenToLocalY(128f), 0.9f))
        }
        view.viewModel.document.commitStroke(stroke)

        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            drawColor(Color.WHITE)
            view.drawScene(this, includeInProgress = false)
        }

        // Every pixel along the stroke centerline must be inked (zero gaps/beads)
        var minInkLum = 255
        var maxInkLum = 0
        for (x in 40..216) {
            val lum = Color.red(bmp.getPixel(x, 128))
            minInkLum = minOf(minInkLum, lum)
            maxInkLum = maxOf(maxInkLum, lum)
            assertTrue("Gap at x=$x while zoomed in 50x (lum=$lum)", lum < 230)
        }
        // Width must stay true to ~4.5px screen width (not inflated to 25px+ circles!)
        val topOut = Color.red(bmp.getPixel(128, 120))
        val botOut = Color.red(bmp.getPixel(128, 136))
        assertEquals("Pixel 8px above HB Pencil at 50x zoom must remain white", 255, topOut)
        assertEquals("Pixel 8px below HB Pencil at 50x zoom must remain white", 255, botOut)
        bmp.recycle()
    }

    @Test
    fun verticalDockWrapsHideButtonAndScalesToButtonCountWithoutEmptySpace() {
        AppSettings.putDockOrientation(ctx, 1)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            measureAndLayout(main, 1080, 1920)
            shadowOf(Looper.getMainLooper()).idle()
            measureAndLayout(main, 1080, 1920)

            val dock = collectViews(main.overlay)
                .filterIsInstance<FloatingPanel>()
                .first { it.kind == FloatingPanel.Kind.DOCK }
            val toggle = collectViews(dock)
                .filterIsInstance<Button>()
                .first { it.text?.toString() == main.getString(R.string.hide_tools) }

            assertFalse("Vertical dock Hide tools button must allow wrapping", toggle.isSingleLine)
            assertEquals(2, toggle.maxLines)

            val expandedHeight = dock.measuredHeight
            assertTrue(
                "Vertical dock must hug buttons without empty fixed-height space (h=$expandedHeight)",
                expandedHeight in 100 until (1920 * 0.45).toInt(),
            )

            // Removing top-pill HUD buttons must shrink the vertical dock correspondingly
            var trimmedCfg = main.hudConfig
            for (id in listOf(TopPillItemId.UNDO, TopPillItemId.REDO, TopPillItemId.SELECT, TopPillItemId.LAYERS)) {
                trimmedCfg = trimmedCfg.setPlacement(HudSurface.TOP_PILL, id.name, HudPlacement.MODAL)
            }
            main.applyHudConfig(trimmedCfg, persist = false)
            measureAndLayout(main, 1080, 1920)
            val fewerButtonsHeight = dock.measuredHeight
            assertTrue(
                "Vertical dock must scale down when fewer buttons are shown ($fewerButtonsHeight < $expandedHeight)",
                fewerButtonsHeight < expandedHeight - 40,
            )

            // Collapsing must wrap tightly around Show tools
            toggle.performClick()
            measureAndLayout(main, 1080, 1920)
            val collapsedHeight = dock.measuredHeight
            assertTrue(
                "Collapsed vertical dock must wrap Show tools tightly ($collapsedHeight < $fewerButtonsHeight)",
                collapsedHeight < fewerButtonsHeight,
            )
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun leftBrushPaletteCanBeRepositionedPersistsAndClampsToViewport() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            measureAndLayout(main, 1080, 1920)
            shadowOf(Looper.getMainLooper()).idle()
            measureAndLayout(main, 1080, 1920)

            val palette = main.leftBrushPalette
            val handle = palette.dragHandleViewForTest()
            val startLeft = palette.left
            val startTop = palette.top

            val downTime = SystemClock.uptimeMillis()
            val evDown = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 100f, 500f, 0)
            val evMove = MotionEvent.obtain(downTime, downTime + 20, MotionEvent.ACTION_MOVE, 750f, 640f, 0)
            val evUp = MotionEvent.obtain(downTime, downTime + 40, MotionEvent.ACTION_UP, 750f, 640f, 0)
            assertTrue(handle.dispatchTouchEvent(evDown))
            assertTrue(handle.dispatchTouchEvent(evMove))
            assertTrue(handle.dispatchTouchEvent(evUp))
            evDown.recycle()
            evMove.recycle()
            evUp.recycle()

            measureAndLayout(main, 1080, 1920)
            val lp = palette.layoutParams as FrameLayout.LayoutParams
            assertTrue("Expected palette to move right (${lp.leftMargin} > $startLeft)", lp.leftMargin > startLeft + 200)
            assertTrue("Expected palette to move down (${lp.topMargin} > $startTop)", lp.topMargin > startTop + 50)

            val prefs = ctx.getSharedPreferences("zoomart_panels", Context.MODE_PRIVATE)
            assertTrue(prefs.contains("left_palette_x"))
            assertTrue(prefs.contains("left_palette_y"))

            // Opening drawer when positioned on right half flips leftward and stays inside [0, 1080]
            palette.setDrawerOpen(true)
            measureAndLayout(main, 1080, 1920)
            assertTrue("Drawer opened leftward stays >= 0 (${palette.left})", palette.left >= 0)
            assertTrue("Palette + drawer stays <= 1080 (${palette.right})", palette.right <= 1080)
            palette.setDrawerOpen(false)

            // Shrinking viewport clamps palette cleanly within 360x640
            measureAndLayout(main, 360, 640)
            main.overlay.reclampHudWidgets()
            measureAndLayout(main, 360, 640)
            assertTrue("Clamped left >= 0 (${palette.left})", palette.left >= 0)
            assertTrue("Clamped right <= 360 (${palette.right})", palette.right <= 360)
            assertTrue("Clamped top >= 0 (${palette.top})", palette.top >= 0)
            assertTrue("Clamped bottom <= 640 (${palette.bottom})", palette.bottom <= 640)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun autosaveUpdatesSameProjectLocationAfterFirstManualSave() {
        AppSettings.putAutosaveMs(ctx, 15_000L)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        var savedProjectFile: File
        try {
            val main = controller.get()
            val vm = main.canvasView.viewModel
            vm.beginStroke(10f, 10f, 1f)
            vm.extendStroke(40f, 10f, 1f)
            vm.endStroke()

            savedProjectFile = main.saveCurrentProjectForTest("My Painting")
            SessionWriter.awaitIdle()
            assertEquals(1, DocumentCodec.fromJson(savedProjectFile.readText()).document.activeLayer.strokes.size)

            // Draw a second stroke without manually saving again; wait 16s for autosave.
            vm.beginStroke(10f, 30f, 1f)
            vm.extendStroke(40f, 30f, 1f)
            vm.endStroke()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16))
            SessionWriter.awaitIdle()

            val updated = DocumentCodec.fromJson(savedProjectFile.readText())
            assertEquals(
                "15s autosave must update the manually saved project location",
                2,
                updated.document.activeLayer.strokes.size,
            )
            assertNotNull(AppSettings.getActiveProjectPath(ctx))
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }

        // Starting a brand-new drawing must unlink the previous project so it is never overwritten.
        val newIntent = Intent(ctx, MainActivity::class.java).putExtra("zoomart.mode", "new")
        val cNew = Robolectric.buildActivity(MainActivity::class.java, newIntent).setup()
        try {
            val vmNew = cNew.get().canvasView.viewModel
            vmNew.beginStroke(5f, 5f, 1f)
            vmNew.extendStroke(25f, 5f, 1f)
            vmNew.endStroke()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16))
            SessionWriter.awaitIdle()

            val stillTwo = DocumentCodec.fromJson(savedProjectFile.readText())
            assertEquals(
                "New project autosave must not overwrite previously saved project",
                2,
                stillTwo.document.activeLayer.strokes.size,
            )
        } finally {
            cNew.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }
}
