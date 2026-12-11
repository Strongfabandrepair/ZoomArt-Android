package com.example.zoomart

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.Camera
import com.example.zoomart.model.DocumentCodec
import com.example.zoomart.model.DocumentLimits
import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.LevelTree
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokePoint
import com.example.zoomart.model.StrokeTransforms
import com.example.zoomart.ui.BrushTextureCache
import com.example.zoomart.ui.RetainedTileCache
import com.example.zoomart.ui.ZoomableCanvasView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZoomPipelineHardeningTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        BrushTextureCache.clearDynamicCaches()
    }

    @Test
    fun asyncTilePipelineCompositesFallbackWarmsAdjacentBucketAndCancelsStaleJobs() {
        val view = ZoomableCanvasView(app)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(512, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(512, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 512, 512)
        view.tileCacheStrokeThreshold = 1

        val doc = view.viewModel.document
        repeat(10) { idx ->
            val s = StrokeData(BrushSpec(baseWidthWorld = 6f, color = Color.BLUE))
            s.addPoint(StrokePoint(40f + idx * 35f, 60f + idx * 30f, 0.8f))
            s.addPoint(StrokePoint(120f + idx * 35f, 140f + idx * 30f, 0.9f))
            doc.activeLayer.strokes.add(s)
        }
        doc.reindex()

        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // Frame 1: async miss schedules background rasterization without blocking UI
        val missBefore = view.tileCache.misses
        view.drawScene(canvas, includeInProgress = false, allowAsyncTiles = true)
        assertEquals("Cold async draw should not synchronously increment misses", missBefore, view.tileCache.misses)
        assertTrue("Background worker must populate tiles cleanly", view.tileCache.awaitIdle(5000L))
        assertTrue("Background render should populate at least one tile", view.tileCache.misses > 0L)

        // Frame 2: cache hits cleanly and triggers adjacent zoom-bucket warmup
        val hitsBefore = view.tileCache.hits
        view.drawScene(canvas, includeInProgress = false, allowAsyncTiles = true)
        assertTrue("Second async draw at same bucket must hit", view.tileCache.hits > hitsBefore)
        assertTrue(view.tileCache.awaitIdle(5000L))
        assertTrue("Idle pass should warm up adjacent zoom buckets", view.tileCache.warmupRenders > 0L)

        // Jump to another non-warmed scale bucket -> immediate fallback patch composited
        view.viewModel.camera.zoomAt(256f, 256f, 2.8284f) // scaleBucket = +3
        val fbBefore = view.tileCache.fallbackHits
        view.drawScene(canvas, includeInProgress = false, allowAsyncTiles = true)
        assertTrue("Jumping scale buckets must composite cached fallback patches immediately", view.tileCache.fallbackHits > fbBefore)
        assertTrue(view.tileCache.awaitIdle(5000L))

        // Verify strict byte budget invariant (primary + previousDigestFallback <= maxBytes)
        doc.activeLayer.opacity = 0.5f
        view.drawScene(canvas, includeInProgress = false, allowAsyncTiles = true)
        assertTrue(view.tileCache.awaitIdle(5000L))
        assertTrue(
            "Tile cache total bytes (${view.tileCache.currentBytes()}) exceeded maxBytes (${view.tileCache.maxBytes})",
            view.tileCache.currentBytes() <= view.tileCache.maxBytes,
        )

        // Verify stale epoch cancellation when pending job is preempted
        val blocker = CountDownLatch(1)
        val started = CountDownLatch(1)
        val key1 = RetainedTileCache.TileKey(0L, 10, 0, 0)
        val key2 = RetainedTileCache.TileKey(0L, 10, 1, 0)
        view.tileCache.updateActiveBucket(0L, 10)
        view.tileCache.enqueueRender(key1, RetainedTileCache.PRIORITY_VISIBLE) { _, _ ->
            started.countDown()
            blocker.await(2, TimeUnit.SECONDS)
        }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        view.tileCache.enqueueRender(key2, RetainedTileCache.PRIORITY_VISIBLE) { _, _ -> }
        view.tileCache.updateActiveBucket(0L, 12)
        view.tileCache.cancelPending()
        blocker.countDown()
        assertTrue(view.tileCache.awaitIdle(5000L))
        assertTrue("Expected stale jobs to be cancelled", view.tileCache.cancelledJobs > 0L)
    }

    @Test
    fun trimMemoryReleasesTileAndShaderCachesUnderPressure() {
        val view = ZoomableCanvasView(app)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(512, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(512, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 512, 512)
        view.tileCacheStrokeThreshold = 1
        val doc = view.viewModel.document
        doc.activeLayer.strokes.add(
            StrokeData(BrushSpec(baseWidthWorld = 4f)).apply {
                addPoint(StrokePoint(10f, 10f, 1f))
                addPoint(StrokePoint(200f, 200f, 1f))
            },
        )
        doc.reindex()

        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        view.drawScene(Canvas(bmp), includeInProgress = false)
        BrushTextureCache.getSoftDabGradient(Color.RED, 200, 0.5f)
        assertTrue(view.tileCache.size() > 0)
        assertTrue(BrushTextureCache.softDabCacheSize() > 0)

        view.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        BrushTextureCache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(0, view.tileCache.size())
        assertEquals(0, BrushTextureCache.softDabCacheSize())
    }

    @Test
    fun iterativeDepthTraversalDeepJsonRejectionAndCameraSnapAtDepth200() {
        val tree = LevelTree()
        var cur = tree.root
        repeat(DocumentLimits.MAX_DEPTH) { idx ->
            cur = tree.childAt(cur, idx * 0.25f, idx * 0.1f)
        }
        assertEquals(DocumentLimits.MAX_DEPTH, cur.depth)

        // Snap from depth 200 -> child depth 201 and parent depth 199 keeps precision & finiteness
        val deepTree = LevelTree()
        var lvl200 = deepTree.root
        repeat(200) {
            lvl200 = deepTree.childAt(lvl200, 12.5f, -8.25f)
        }
        val child201 = deepTree.childAt(lvl200, 25f, 10f)
        val cam = Camera(15f, -120f, 80f, lvl200)
        val screenFocusX = 320f
        val screenFocusY = 240f
        val localFocusXBefore = cam.screenToLocalX(screenFocusX)
        val localFocusYBefore = cam.screenToLocalY(screenFocusY)
        val expectedChildX = child201.fromParentX(localFocusXBefore)
        val expectedChildY = child201.fromParentY(localFocusYBefore)

        cam.snapToLevel(child201, screenFocusX, screenFocusY)
        assertEquals(child201, cam.level)
        assertTrue(cam.scale.isFinite() && cam.scale > 0f)
        assertTrue(cam.transX.isFinite() && cam.transY.isFinite())
        assertEquals(expectedChildX, cam.screenToLocalX(screenFocusX), 1e-3f)
        assertEquals(expectedChildY, cam.screenToLocalY(screenFocusY), 1e-3f)

        // Scientific zoom readout at depth 200 must never output "Infinity"
        val canvas = ZoomableCanvasView(app)
        canvas.viewModel.camera.setTo(cam)
        val readout = canvas.cameraReadout()
        assertFalse("Zoom readout must use finite sci formatting at depth 200+: $readout", readout.contains("Infinity"))
        assertTrue("Expected exponent notation in $readout", readout.contains("e+"))

        // Iterative parser enforces depth <= 64 and duplicate-key rejection without recursion overflow
        val tooDeep = "[".repeat(65) + "]".repeat(65)
        try {
            DocumentCodec.fromJson(tooDeep)
            fail("Expected DocumentCodec.JsonError for > 64 array nesting")
        } catch (_: DocumentCodec.JsonError) {
            // expected
        }
        try {
            DocumentCodec.fromJson("{\"a\":1,\"a\":2}")
            fail("Expected DocumentCodec.JsonError for duplicate key")
        } catch (_: DocumentCodec.JsonError) {
            // expected
        }
    }

    @Test
    fun documentLimitsWarnAt85PercentAndBlockNewLevelsPastMaxDepth() {
        val doc = DrawingDocument()
        var cur = doc.levelTree.root
        repeat((DocumentLimits.MAX_DEPTH * DocumentLimits.SOFT_WARN_RATIO).toInt()) {
            cur = doc.levelTree.childAt(cur, 0f, 0f)
        }
        val warning = DocumentLimits.evaluate(doc, cur.depth)
        assertNotNull(warning)
        assertEquals(DocumentLimits.LimitKind.DEPTH, warning!!.kind)
        assertEquals(DocumentLimits.LimitSeverity.WARNING, warning.severity)

        while (cur.depth < DocumentLimits.MAX_DEPTH) {
            cur = doc.levelTree.childAt(cur, 0f, 0f)
        }
        val cam = Camera(scale = 200f, level = cur)
        cam.applyLevelTransitions(100f, 100f)
        assertEquals(DocumentLimits.MAX_DEPTH, cam.level.depth)
        assertEquals(DocumentLimits.LimitKind.DEPTH, cam.lastLimitHit)

        // Hover reticle toggles on stylus hover events and clears on touch down
        val view = ZoomableCanvasView(app)
        view.layout(0, 0, 800, 600)
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { x = 220f; y = 180f })
        val hoverEnter = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_ENTER, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        assertTrue(view.onHoverEvent(hoverEnter))
        assertTrue(view.isHoverReticleVisible)
        hoverEnter.recycle()

        val down = MotionEvent.obtain(now + 10, now + 10, MotionEvent.ACTION_DOWN, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.onTouchEvent(down)
        assertFalse(view.isHoverReticleVisible)
        down.recycle()

        // StrokeTransforms preserve stylus dynamics metadata
        val pts = listOf(StrokePoint(10f, 20f, 0.7f, tiltRad = 0.45f, azimuthRad = 1.2f, velocityPxPerSec = 950f))
        val moved = StrokeTransforms.translate(pts, 15f, -5f).single()
        val rotated = StrokeTransforms.rotateAbout(listOf(moved), 0f, 0f, 30f).single()
        assertEquals(0.45f, rotated.tiltRad, 1e-4f)
        assertEquals(1.2f, rotated.azimuthRad, 1e-4f)
        assertEquals(950f, rotated.velocityPxPerSec, 1e-4f)
    }
}
