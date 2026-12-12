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
import com.example.zoomart.ui.TrimPolicy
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

        // Frame 1: hold background worker on a sentinel latch to prove cold draw schedules async work cleanly
        val coldWorkerStarted = CountDownLatch(1)
        val coldWorkerRelease = CountDownLatch(1)
        val sentinelWatchdogExpired = java.util.concurrent.atomic.AtomicBoolean(false)
        view.tileCache.enqueueRender(
            RetainedTileCache.TileKey(-99L, 0, 0, 0),
            RetainedTileCache.PRIORITY_VISIBLE,
        ) { _, _ ->
            coldWorkerStarted.countDown()
            // Held until the test releases it after the cold-frame assertions; the generous bounded watchdog
            // only prevents a hung test and its expiry is reported separately below.
            if (!coldWorkerRelease.await(60, TimeUnit.SECONDS)) sentinelWatchdogExpired.set(true)
        }
        assertTrue(coldWorkerStarted.await(2, TimeUnit.SECONDS))

        val missBefore = view.tileCache.misses
        val pendingBefore = view.tileCache.pendingJobCount()
        view.drawScene(canvas, includeInProgress = false, allowAsyncTiles = true)
        assertTrue("Cold async draw should queue background jobs while worker is occupied", view.tileCache.pendingJobCount() > pendingBefore)
        assertEquals("Cold async draw should not synchronously increment misses", missBefore, view.tileCache.misses)
        coldWorkerRelease.countDown()
        assertFalse("Sentinel watchdog expired before the cold-frame assertions finished", sentinelWatchdogExpired.get())
        assertTrue("Background worker must populate tiles cleanly", view.tileCache.awaitIdle(5000L))
        assertTrue("Background render should populate at least one tile", view.tileCache.misses > missBefore)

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
            "Tile cache total bytes (${view.tileCache.currentBytes()}) exceeded hardMaxBytes (${view.tileCache.hardMaxBytes})",
            view.tileCache.currentBytes() <= view.tileCache.hardMaxBytes,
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

        // Iterative parser enforces depth <= 64 and duplicate-key rejection using otherwise valid inputs
        val tooDeep = "[".repeat(65) + "]".repeat(65)
        try {
            DocumentCodec.fromJson(tooDeep)
            fail("Expected DocumentCodec.JsonError for > 64 array nesting")
        } catch (e: DocumentCodec.JsonError) {
            assertTrue("Unexpected error message: ${e.message}", e.message.orEmpty().contains("Document complexity limit"))
        }
        val baseDocJson = DocumentCodec.toJson(DrawingDocument(), Camera())
        val duplicateKeyDoc = baseDocJson.dropLast(1) + ",\"version\":3}"
        try {
            DocumentCodec.fromJson(duplicateKeyDoc)
            fail("Expected DocumentCodec.JsonError for duplicate key")
        } catch (e: DocumentCodec.JsonError) {
            assertTrue("Unexpected error message: ${e.message}", e.message.orEmpty().contains("Duplicate key"))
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

    @Test
    fun tileCacheSerializesEpochPublicationLatchesCancelAndSupportsShutdownReattach() {
        val cache = RetainedTileCache(maxBytes = 8 * 1024 * 1024)
        val key = RetainedTileCache.TileKey(0L, 0, 0, 0)
        cache.syncDigest(10L)
        cache.updateActiveBucket(0L, 0)

        // 1a. Invalidation between render start and completion prevents publishing obsolete tile
        val started1 = CountDownLatch(1)
        val allowFinish1 = CountDownLatch(1)
        var oldGenCallbacks1 = 0
        assertTrue(
            cache.enqueueRender(key, RetainedTileCache.PRIORITY_VISIBLE, onReady = { oldGenCallbacks1++ }) { _, _ ->
                started1.countDown()
                allowFinish1.await(3, TimeUnit.SECONDS)
            },
        )
        assertTrue(started1.await(2, TimeUnit.SECONDS))
        cache.syncDigest(20L)
        allowFinish1.countDown()
        assertTrue(cache.awaitIdle(5000L))
        assertEquals("Obsolete generation tile must not be published", null, cache.getCached(key))
        assertEquals(0, oldGenCallbacks1)
        val afterCancelStats = cache.statsSnapshot()
        assertEquals(0L, afterCancelStats.misses)
        assertTrue("Expected cancelledJobs >= 1", afterCancelStats.cancelledJobs >= 1L)

        // 1b. Concurrent new-generation enqueue while old generation is blocked renders & publishes cleanly
        cache.syncDigest(30L)
        val oldStarted = CountDownLatch(1)
        val oldFinish = CountDownLatch(1)
        var oldGenCallbacks2 = 0
        assertTrue(
            cache.enqueueRender(key, RetainedTileCache.PRIORITY_VISIBLE, onReady = { oldGenCallbacks2++ }) { _, _ ->
                oldStarted.countDown()
                oldFinish.await(3, TimeUnit.SECONDS)
            },
        )
        assertTrue(oldStarted.await(2, TimeUnit.SECONDS))
        cache.syncDigest(40L)
        var newGenRendered = 0
        var newGenCallbacks = 0
        val missesBefore = cache.statsSnapshot().misses
        assertTrue(
            cache.enqueueRender(key, RetainedTileCache.PRIORITY_VISIBLE, onReady = { newGenCallbacks++ }) { _, _ ->
                newGenRendered++
            },
        )
        // Repeated same-generation request while queued should not duplicate callbacks
        assertFalse(
            cache.enqueueRender(key, RetainedTileCache.PRIORITY_VISIBLE, onReady = { newGenCallbacks++ }) { _, _ ->
                newGenRendered++
            },
        )
        oldFinish.countDown()
        assertTrue(cache.awaitIdle(5000L))
        assertNotNull("Expected current-generation tile to publish cleanly", cache.getCached(key))
        assertEquals(1, newGenRendered)
        assertEquals(1, newGenCallbacks)
        assertEquals(0, oldGenCallbacks2)
        assertEquals(missesBefore + 1L, cache.statsSnapshot().misses)

        // 2. Warmup-to-visible in-flight upgrade attaches callback once and fires on completion
        val warmupKey = RetainedTileCache.TileKey(0L, 1, 3, 3)
        cache.syncDigest(50L)
        cache.updateActiveBucket(0L, 0)
        val wStarted = CountDownLatch(1)
        val wFinish = CountDownLatch(1)
        assertTrue(
            cache.enqueueRender(warmupKey, RetainedTileCache.PRIORITY_WARMUP, onReady = null) { _, _ ->
                wStarted.countDown()
                wFinish.await(3, TimeUnit.SECONDS)
            },
        )
        assertTrue(wStarted.await(2, TimeUnit.SECONDS))
        cache.updateActiveBucket(0L, 1)
        var upgradedCallbacks = 0
        assertFalse(
            cache.enqueueRender(warmupKey, RetainedTileCache.PRIORITY_VISIBLE, onReady = { upgradedCallbacks++ }) { _, _ ->
                fail("Visible upgrade must reuse in-flight warmup job")
            },
        )
        assertFalse(
            cache.enqueueRender(warmupKey, RetainedTileCache.PRIORITY_VISIBLE, onReady = { upgradedCallbacks++ }) { _, _ ->
                fail("Repeated visible frame must deduplicate callback")
            },
        )
        wFinish.countDown()
        assertTrue(cache.awaitIdle(5000L))
        assertNotNull(cache.getCached(warmupKey))
        assertEquals(1, upgradedCallbacks)

        // 3. Latched cancellation survives temporary bucket restoration
        val keyLatch = RetainedTileCache.TileKey(0L, 2, 1, 1)
        val s2 = CountDownLatch(1)
        val bucketShifted = CountDownLatch(1)
        val cancelChecked = CountDownLatch(1)
        val bucketRestored = CountDownLatch(1)
        var renderCancelledObserved = false
        cache.updateActiveBucket(0L, 2)
        cache.enqueueRender(keyLatch, RetainedTileCache.PRIORITY_VISIBLE) { _, isCancelled ->
            s2.countDown()
            bucketShifted.await(2, TimeUnit.SECONDS)
            renderCancelledObserved = isCancelled()
            cancelChecked.countDown()
            bucketRestored.await(2, TimeUnit.SECONDS)
        }
        assertTrue(s2.await(2, TimeUnit.SECONDS))
        cache.updateActiveBucket(0L, 5)
        bucketShifted.countDown()
        assertTrue(cancelChecked.await(2, TimeUnit.SECONDS))
        cache.updateActiveBucket(0L, 2) // revert to original bucket before worker returns
        bucketRestored.countDown()
        assertTrue(cache.awaitIdle(5000L))
        assertTrue(renderCancelledObserved)
        assertEquals("Latched cancellation must block publication even after bucket reverts", null, cache.getCached(keyLatch))

        // 4. Shutdown + reattach recreates worker cleanly
        cache.shutdown()
        cache.updateActiveBucket(0L, 0)
        val reattachedKey = RetainedTileCache.TileKey(0L, 0, 5, 5)
        var reattachedRendered = 0
        var reattachedCallbacks = 0
        assertTrue(
            cache.enqueueRender(reattachedKey, RetainedTileCache.PRIORITY_VISIBLE, onReady = { reattachedCallbacks++ }) { _, _ ->
                reattachedRendered++
            },
        )
        assertTrue(cache.awaitIdle(5000L))
        assertNotNull(cache.getCached(reattachedKey))
        assertEquals(1, reattachedRendered)
        assertEquals(1, reattachedCallbacks)
        cache.shutdown()
    }

    @Test
    fun cameraLimitFocusUnderflowSelectionGuardAndVisibleGridBudgetHold() {
        // 1. Depth-limit transition keeps focal screen coordinate stationary
        val tree = LevelTree()
        var deep = tree.root
        repeat(DocumentLimits.MAX_DEPTH) { deep = tree.childAt(deep, 1f, 1f) }
        val cam = Camera(scale = 200f, transX = 40f, transY = -20f, level = deep)
        val fx = 300f
        val fy = 220f
        val localFocusXBefore = cam.screenToLocalX(fx)
        val localFocusYBefore = cam.screenToLocalY(fy)
        cam.applyLevelTransitions(fx, fy)
        assertEquals(DocumentLimits.LimitKind.DEPTH, cam.lastLimitHit)
        assertEquals(localFocusXBefore, cam.screenToLocalX(fx), 1e-3f)
        assertEquals(localFocusYBefore, cam.screenToLocalY(fy), 1e-3f)

        // 2. Transform underflow keeps finite translation and SelectionModel.bbox() rejects non-finite projections
        val underTree = LevelTree()
        var deepChild = underTree.root
        repeat(180) { deepChild = underTree.childAt(deepChild, 0.5f, 0.25f) }
        val rootCam = Camera(scale = 1f, transX = 10f, transY = 20f, level = underTree.root)
        val tr = rootCam.transformTo(deepChild)
        assertEquals(0f, tr[0], 0f)
        assertTrue(tr[1].isFinite() && tr[2].isFinite())

        val doc = DrawingDocument()
        var docLvl = doc.levelTree.root
        repeat(200) { docLvl = doc.levelTree.childAt(docLvl, 1e10f, 1e10f) }
        val validStroke = StrokeData(BrushSpec()).apply {
            addPoint(StrokePoint(5f, 6f, 0.5f))
            addPoint(StrokePoint(15f, 16f, 0.5f))
        }
        val overflowStroke = StrokeData(BrushSpec()).apply {
            levelId = docLvl.id
            addPoint(StrokePoint(1f, 1f, 0.5f))
            addPoint(StrokePoint(2f, 2f, 0.5f))
        }
        doc.activeLayer.strokes.add(validStroke)
        doc.activeLayer.strokes.add(overflowStroke)
        doc.selection.camera = Camera(scale = 1f, level = doc.levelTree.root)
        doc.selection.selected.add(validStroke)
        doc.selection.selected.add(overflowStroke)
        val bbox = doc.selection.bbox()
        assertNotNull(bbox)
        assertTrue("Selection bbox must never leak NaN: ${bbox!!.contentToString()}", bbox.all { it.isFinite() })

        // 3. resetZoom clears lastLimitHit so stroke checkDocumentLimits still evaluates cleanly
        val view = ZoomableCanvasView(app)
        view.layout(0, 0, 512, 512)
        val notices = ArrayList<DocumentLimits.LimitNotice>()
        view.onDocumentLimitNotice = { notices.add(it) }
        view.viewModel.document.activeLayer.strokes.add(StrokeData(BrushSpec()))
        var d = view.viewModel.document.levelTree.root
        repeat(DocumentLimits.MAX_DEPTH) { d = view.viewModel.document.levelTree.childAt(d, 0f, 0f) }
        view.viewModel.camera.setTo(Camera(200f, 0f, 0f, d))
        view.viewModel.camera.applyLevelTransitions(100f, 100f)
        assertEquals(DocumentLimits.LimitKind.DEPTH, view.viewModel.camera.lastLimitHit)
        view.resetZoom()
        assertEquals(null, view.viewModel.camera.lastLimitHit)
        notices.clear()
        view.checkDocumentLimits()
        assertTrue("Expected zero DEPTH limit notice after resetZoom()", notices.none { it.kind == DocumentLimits.LimitKind.DEPTH })

        // 4. Large visible tile grids (25 tiles = 25 MiB, above the base budget) must GROW the cache and engage
        //    retained tiling instead of silently falling back to direct draw (tile-cache bypass regression).
        val bigView = ZoomableCanvasView(app)
        bigView.tileCacheStrokeThreshold = 1
        bigView.viewModel.document.activeLayer.strokes.add(
            StrokeData(BrushSpec(baseWidthWorld = 6f, color = Color.MAGENTA)).apply {
                addPoint(StrokePoint(50f, 50f, 1f))
                addPoint(StrokePoint(200f, 200f, 1f))
            },
        )
        bigView.viewModel.document.reindex()
        val tabletBmp = Bitmap.createBitmap(2060, 2060, Bitmap.Config.ARGB_8888)
        bigView.drawScene(Canvas(tabletBmp), includeInProgress = false, allowAsyncTiles = true)
        assertTrue(bigView.tileCache.awaitIdle(10000L))
        assertEquals("Visible grid within the hard cap must never bypass tiling", 0L, bigView.tileGridBypassCount)
        assertEquals(1L, bigView.tileGridEngagedFrames)
        assertTrue("Tile cache must engage on a 25-tile grid", bigView.tileCache.misses + bigView.tileCache.hits > 0L)
        assertTrue(
            "Primary budget must have grown to hold the whole visible grid",
            bigView.tileCache.primaryMaxBytes >= 25L * RetainedTileCache.TILE_BYTES,
        )
        tabletBmp.recycle()

        // 4b. Grid beyond MAX_VISIBLE_TILES still draws directly (bounded memory) and is counted, never silent.
        val hugeBmp = Bitmap.createBitmap(4700, 3100, Bitmap.Config.ARGB_8888)
        val bypassBefore = bigView.tileGridBypassCount
        bigView.drawScene(Canvas(hugeBmp), includeInProgress = false, allowAsyncTiles = true)
        assertEquals(bypassBefore + 1L, bigView.tileGridBypassCount)
        hugeBmp.recycle()

        // 5. BrushTextureCache critical trim clears thread caches cleanly across worker generations
        BrushTextureCache.clearDynamicCaches()
        val shader = BrushTextureCache.createTintedGrainShader(
            com.example.zoomart.model.GrainTexture.CANVAS,
            Color.BLACK,
            0.5f,
            1.0f,
        )
        assertNotNull(shader)
        assertTrue(BrushTextureCache.grainShaderCacheSize() > 0)
        BrushTextureCache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(0, BrushTextureCache.grainShaderCacheSize())
    }

    @Test
    fun tileBudgetGrowsToFitVisibleGridAndTrimLevelsShrinkItOnAndroid9And16() {
        val mib = 1024L * 1024L
        val cache = RetainedTileCache(maxBytes = 8 * 1024 * 1024, hardMaxBytes = 48 * 1024 * 1024)
        val base = cache.primaryMaxBytes
        assertEquals(6L * mib, base.toLong())

        // A tablet-sized 24-tile grid used to exceed the base budget and silently bypass tiling.
        assertTrue(cache.ensureVisibleCapacity(24L * mib))
        assertTrue(cache.primaryMaxBytes >= 24L * mib)
        assertTrue(cache.primaryMaxBytes <= 46L * mib)
        assertTrue(cache.ensureVisibleCapacity(46L * mib))
        assertFalse("Beyond hard cap must refuse (direct draw)", cache.ensureVisibleCapacity(47L * mib))

        // Android 14+/16 levels without the deprecated RUNNING_* constants.
        assertEquals(TrimPolicy.Action.SOFT, TrimPolicy.classify(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertEquals(TrimPolicy.Action.HARD, TrimPolicy.classify(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        // Legacy Android 9 levels.
        assertEquals(TrimPolicy.Action.NONE, TrimPolicy.classify(5))
        assertEquals(TrimPolicy.Action.SOFT, TrimPolicy.classify(10))
        assertEquals(TrimPolicy.Action.HARD, TrimPolicy.classify(15))
        assertEquals(TrimPolicy.Action.HARD, TrimPolicy.classify(60))
        assertEquals(TrimPolicy.Action.HARD, TrimPolicy.classify(80))

        cache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals("UI_HIDDEN must release grown capacity", base, cache.primaryMaxBytes)
        assertFalse("Growth is blocked briefly after trim to avoid thrash under pressure", cache.ensureVisibleCapacity(24L * mib))
        cache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertEquals(base, cache.primaryMaxBytes)
        assertEquals(0, cache.size())
        cache.shutdown()
    }

    @Test
    fun batchedFallbackLookupMatchesPerTileLookupAndCountsHitsOncePerResolvedTile() {
        val cache = RetainedTileCache()
        fun put(bucket: Int, x: Int, y: Int, level: Long = 0L) =
            cache.getOrRender(RetainedTileCache.TileKey(level, bucket, x, y)) { }
        put(0, 0, 0); put(0, 1, 0)
        put(2, 0, 0); put(2, 1, 0); put(2, 5, 5)
        put(7, 0, 0) // beyond MAX_FALLBACK_BUCKET_DISTANCE of bucket 1
        val targets = listOf(
            RetainedTileCache.TileKey(0L, 1, 0, 0),
            RetainedTileCache.TileKey(0L, 1, 1, 0),
            RetainedTileCache.TileKey(0L, 3, 0, 0),
            RetainedTileCache.TileKey(0L, 1, 40, 40), // nothing overlaps
            RetainedTileCache.TileKey(99L, 1, 0, 0), // other level
        )
        val single = targets.map { t -> cache.findFallbackPatches(t).map { it.key } }
        val before = cache.fallbackHits
        val batched = cache.findFallbackPatchesFor(targets).map { list -> list.map { it.key } }
        assertEquals(single, batched)
        assertEquals(targets.size, batched.size)
        assertTrue("Nearest-bucket tie must prefer the lower bucket", batched[0].all { it.scaleBucket == 0 })
        assertTrue(batched[3].isEmpty())
        assertTrue(batched[4].isEmpty())
        assertEquals(batched.count { it.isNotEmpty() }.toLong(), cache.fallbackHits - before)
        assertTrue(cache.findFallbackPatchesFor(emptyList()).isEmpty())
        cache.shutdown()
    }

    @Test
    fun queuedWarmupPromotedToVisibleIsReorderedAheadOfOtherVisibleTiles() {
        val cache = RetainedTileCache()
        cache.syncDigest(1L)
        cache.updateActiveBucket(0L, 0)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val order = java.util.Collections.synchronizedList(mutableListOf<Int>())
        assertTrue(
            cache.enqueueRender(RetainedTileCache.TileKey(0L, 0, 9, 9), RetainedTileCache.PRIORITY_VISIBLE) { _, _ ->
                started.countDown()
                release.await(30, TimeUnit.SECONDS)
            },
        )
        assertTrue(started.await(5, TimeUnit.SECONDS))
        val warm = RetainedTileCache.TileKey(0L, 0, 0, 0)
        assertTrue(cache.enqueueRender(warm, RetainedTileCache.PRIORITY_WARMUP, distanceScore = 100) { _, _ -> order.add(0) })
        assertTrue(
            cache.enqueueRender(RetainedTileCache.TileKey(0L, 0, 1, 0), RetainedTileCache.PRIORITY_VISIBLE, distanceScore = 50) { _, _ -> order.add(1) },
        )
        // The warmup tile becomes visible at the center: it must now outrank the queued peripheral tile.
        assertFalse(cache.enqueueRender(warm, RetainedTileCache.PRIORITY_VISIBLE, distanceScore = 0) { _, _ -> order.add(-1) })
        release.countDown()
        assertTrue(cache.awaitIdle(10000L))
        assertEquals(listOf(0, 1), order.toList())
        cache.shutdown()
    }

    @Test
    fun latchedCancelledJobDoesNotAbsorbBucketAToBToARequest() {
        val cache = RetainedTileCache()
        cache.syncDigest(1L)
        cache.updateActiveBucket(0L, 0)
        val key = RetainedTileCache.TileKey(0L, 0, 0, 0)
        val started = CountDownLatch(1)
        val proceedToCheck = CountDownLatch(1)
        val observed = CountDownLatch(1)
        val finish = CountDownLatch(1)
        assertTrue(
            cache.enqueueRender(key, RetainedTileCache.PRIORITY_VISIBLE) { _, isCancelled ->
                started.countDown()
                proceedToCheck.await(30, TimeUnit.SECONDS)
                if (isCancelled()) observed.countDown()
                finish.await(30, TimeUnit.SECONDS)
            },
        )
        assertTrue(started.await(5, TimeUnit.SECONDS))
        cache.updateActiveBucket(0L, 1) // B
        proceedToCheck.countDown()
        assertTrue("First job must latch cancellation under bucket B", observed.await(5, TimeUnit.SECONDS))
        cache.updateActiveBucket(0L, 0) // back to A
        var repaints = 0
        assertTrue(
            "A request after A->B->A must schedule a fresh job instead of joining the latched-cancelled one",
            cache.enqueueRender(key, RetainedTileCache.PRIORITY_VISIBLE, onReady = { repaints++ }) { _, _ -> },
        )
        finish.countDown()
        assertTrue(cache.awaitIdle(10000L))
        assertNotNull("Tile must be published for the replacement job", cache.getCached(key))
        assertEquals(1, repaints)
        cache.shutdown()
    }
}
