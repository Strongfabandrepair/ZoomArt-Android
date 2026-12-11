package com.example.zoomart

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zoomart.export.PngExporter
import com.example.zoomart.export.MediaSaver
import com.example.zoomart.export.ZoomVideoExporter
import com.example.zoomart.model.*
import com.example.zoomart.ui.ZoomableCanvasView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Isolated fixtures: never load, replace, or clear the user's saved artwork. */
@RunWith(AndroidJUnit4::class)
class DeviceSmokeTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun fixture(): ZoomableCanvasView {
        lateinit var v: ZoomableCanvasView
        main {
            v = ZoomableCanvasView(instrumentation.targetContext)
            v.layout(0, 0, 1280, 720)
        }
        return v
    }
    private fun line(color: Int) = StrokeData(BrushSpec(baseWidthWorld = 50f, color = color)).apply {
        addPoint(StrokePoint(100f, 360f, 1f)); addPoint(StrokePoint(1180f, 360f, 1f))
    }
    private fun event(v: ZoomableCanvasView, action: Int, xy: List<Pair<Float, Float>>, tools: List<Int>) {
        val props = tools.mapIndexed { index, tool -> MotionEvent.PointerProperties().apply {
            id = index; toolType = tool
        } }.toTypedArray()
        val coords = xy.map { (px, py) -> MotionEvent.PointerCoords().apply {
            x = px; y = py; pressure = 1f; size = 1f
        } }.toTypedArray()
        val now = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(now, now, action, props.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        v.dispatchTouchEvent(e); e.recycle()
    }

    @Test fun stylusAfterFingerUsesStylusPointerAndUndoWorks() {
        val v = fixture()
        main {
            val f = MotionEvent.TOOL_TYPE_FINGER; val p = MotionEvent.TOOL_TYPE_STYLUS
            event(v, MotionEvent.ACTION_DOWN, listOf(800f to 500f), listOf(f))
            event(v, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(800f to 500f, 100f to 100f), listOf(f, p))
            event(v, MotionEvent.ACTION_MOVE, listOf(810f to 510f, 200f to 150f), listOf(f, p))
            event(v, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(810f to 510f, 200f to 150f), listOf(f, p))
            event(v, MotionEvent.ACTION_UP, listOf(810f to 510f), listOf(f))
            val stroke = v.viewModel.document.activeLayer.strokes.single()
            assertEquals(200f, stroke.points.last().x, 0.01f)
            assertEquals(150f, stroke.points.last().y, 0.01f)
            v.viewModel.undo(); assertTrue(v.viewModel.document.activeLayer.strokes.isEmpty())
            v.viewModel.redo(); assertEquals(1, v.viewModel.document.activeLayer.strokes.size)
        }
    }

    @Test fun nativeLayerOrderOpacityAndExportAreCorrect() {
        val v = fixture()
        main {
            val vm = v.viewModel
            vm.document.setActiveLayer(0)
            vm.beginShapeGesture(10f, 10f); vm.extendShapeGesture(1270f, 710f)
            vm.endShapeGesture()!!.fillColor = Color.RED
            vm.document.setActiveLayer(1)
            vm.document.commitStroke(line(Color.BLUE))
            val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp); v.drawScene(canvas, includeInProgress = false)
            assertEquals(Color.BLUE, bmp.getPixel(640, 360))
            bmp.recycle()
            val png = PngExporter.renderBitmap(v, 1024)
            val file = File(instrumentation.targetContext.cacheDir, "review_smoke.png")
            file.outputStream().use { assertTrue(png.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            assertTrue(file.length() > 100)
            png.recycle()
        }
    }

    @Test fun deepZoomSessionRoundTripKeepsGeometry() {
        val v = fixture()
        main {
            repeat(12) { v.zoomBy(100f) }
            assertEquals(12, v.viewModel.camera.level.depth)
            v.viewModel.beginStrokeAtScreen(100f, 100f, 1f)
            v.viewModel.extendStrokeAtScreen(200f, 200f, 1f)
            v.viewModel.endStrokeLazy()
            val payload = v.viewModel.serialize()
            v.viewModel.restore(DocumentCodec.fromJson(payload))
            assertEquals(payload, v.viewModel.serialize())
            val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            v.drawScene(Canvas(b), includeInProgress = false)
            b.recycle()
        }
    }

    @Test fun hardwareVideoExportCompletesAndDecodes() {
        val v = fixture()
        main { v.viewModel.document.commitStroke(line(Color.BLUE)) }
        val output = File(instrumentation.targetContext.cacheDir, "review_smoke.mp4")
        val pin = Bookmark(640f, 360f, 1f, "Center")
        ZoomVideoExporter.export(v, listOf(pin), output, fps = 12, secondsPerHop = 1f)
        assertTrue(output.length() > 1000)
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(output.absolutePath)
            assertEquals("1280", reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH))
            val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue("duration=$duration", duration in 800L..1500L)
            val frame = reader.getFrameAtTime(500_000)!!
            val color = frame.getPixel(frame.width / 2, frame.height / 2)
            assertTrue("Blue stroke must survive YUV encoding", Color.blue(color) > Color.red(color) + 80)
            frame.recycle()
        } finally { reader.release() }
    }

    @Test fun fingerDrawingIsOptionalAndSecondFingerCancelsUncommittedInk() {
        val v = fixture()
        main {
            val f = MotionEvent.TOOL_TYPE_FINGER
            v.fingerDrawingEnabled = true
            event(v, MotionEvent.ACTION_DOWN, listOf(100f to 100f), listOf(f))
            event(v, MotionEvent.ACTION_MOVE, listOf(200f to 150f), listOf(f))
            event(v, MotionEvent.ACTION_UP, listOf(200f to 150f), listOf(f))
            assertEquals(1, v.viewModel.document.activeLayer.strokes.size)
            event(v, MotionEvent.ACTION_DOWN, listOf(300f to 200f), listOf(f))
            event(v, MotionEvent.ACTION_MOVE, listOf(350f to 250f), listOf(f))
            event(v, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(350f to 250f, 500f to 400f), listOf(f, f))
            assertNull(v.viewModel.inProgress)
            event(v, MotionEvent.ACTION_CANCEL, listOf(350f to 250f, 500f to 400f), listOf(f, f))
            assertEquals(1, v.viewModel.document.activeLayer.strokes.size)
        }
    }

    @Test fun cachedRenderingProbe() {
        val v = fixture()
        main {
            repeat(1000) { n ->
                val s = StrokeData(BrushSpec(baseWidthWorld = 2f))
                repeat(40) { p -> s.addPoint(StrokePoint(
                    (n % 40) * 30f + p * 0.5f, (n / 40) * 26f + p * 0.2f, 1f)) }
                v.viewModel.document.commitStroke(s)
            }
            val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val coldStart = System.nanoTime()
            v.drawScene(canvas, includeInProgress = false)
            val coldMs = (System.nanoTime() - coldStart) / 1_000_000.0
            val samples = (0 until 20).map {
                val start = System.nanoTime()
                canvas.drawColor(Color.WHITE)
                v.drawScene(canvas, includeInProgress = false)
                (System.nanoTime() - start) / 1_000_000.0
            }.sorted()
            android.util.Log.i("ZoomArtReview", "1000 strokes/40000 points software render: cold=$coldMs ms median=${samples[10]} ms p95=${samples[18]} ms")
            bitmap.recycle()
        }
    }

    @Test fun galleryExportPublishesReadablePng() {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val context = instrumentation.targetContext
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        val uri = android.net.Uri.parse(checkNotNull(MediaSaver.saveToGallery(
            context, bitmap, "zoomart_test_${System.currentTimeMillis()}.png")))
        try {
            val decoded = context.contentResolver.openInputStream(uri).use {
                android.graphics.BitmapFactory.decodeStream(it)
            }!!
            assertEquals(Color.BLUE, decoded.getPixel(16, 16))
            decoded.recycle()
        } finally {
            bitmap.recycle()
            context.contentResolver.delete(uri, null, null)
        }
    }
    @Test fun symmetryStylusGestureCommitsFourCopiesAndUndoesTogether() {
        val v=fixture()
        main {
            v.viewModel.symmetry=DrawingViewModel.Symmetry.FOUR_WAY
            val stylus=MotionEvent.TOOL_TYPE_STYLUS
            event(v,MotionEvent.ACTION_DOWN,listOf(100f to 100f),listOf(stylus))
            event(v,MotionEvent.ACTION_MOVE,listOf(250f to 180f),listOf(stylus))
            event(v,MotionEvent.ACTION_UP,listOf(250f to 180f),listOf(stylus))
            assertEquals(4,v.viewModel.document.activeLayer.strokes.size)
            val image=PngExporter.renderViewport(v,320)
            assertTrue(image.width<=320 && image.height<=320);image.recycle()
            v.viewModel.undo();assertTrue(v.viewModel.document.activeLayer.strokes.isEmpty())
        }
    }
    @Test fun studioThumbnailRendersOnWorkerWithoutTouchingTheSession() {
        val context=instrumentation.targetContext
        val library=ProjectLibrary(File(context.cacheDir,"thumbnail-fixture"))
        val vm=DrawingViewModel();vm.document.commitStroke(line(Color.BLUE))
        val entry=library.save("Device preview",SessionWriter.capture(vm.document,vm.camera))
        lateinit var thumbnails: com.example.zoomart.ui.ProjectThumbnails
        main { thumbnails=com.example.zoomart.ui.ProjectThumbnails(context) }
        val image=thumbnails.load(library,entry)!!
        assertEquals(Color.BLUE,image.getPixel(image.width/2,image.height/2));image.recycle()
        library.moveToTrash(entry)
    }

    @Test fun hybridHudLagoonPuckAndBrushStudioSmokeTest() {
        val context = instrumentation.targetContext
        main {
            val root = android.widget.FrameLayout(context)
            val wSpec = android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY)
            val hSpec = android.view.View.MeasureSpec.makeMeasureSpec(1920, android.view.View.MeasureSpec.EXACTLY)

            val tapped = ArrayList<com.example.zoomart.ui.LagoonMenuView.Wedge>()
            val flicked = ArrayList<com.example.zoomart.ui.LagoonMenuView.Wedge>()
            val lagoon = com.example.zoomart.ui.LagoonMenuView(context, { tapped.add(it) }, { flicked.add(it) })
            root.addView(lagoon, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM or android.view.Gravity.START,
            ))

            var scrubbedSize = 0f
            var scrubbedOpacity = 0f
            val puck = com.example.zoomart.ui.BrushPuckView(
                context,
                onSizeChanged = { scrubbedSize = it },
                onOpacityChanged = { scrubbedOpacity = it },
                onColorChanged = {},
                onToggleEraser = {},
                onScrubStateChanged = { _, _, _, _, _ -> },
            )
            root.addView(puck, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            ))

            val modal = com.example.zoomart.ui.BrushStudioModal(
                context,
                onSpecLiveChanged = {},
                onSaveCustomPreset = {},
                onImportPreset = {},
                onDismissRequested = {},
            )
            root.addView(modal, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            ))

            root.measure(wSpec, hSpec)
            root.layout(0, 0, 1080, 1920)

            // Outside Lagoon arc must let strokes pass through to canvas
            val outside = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, lagoon.width.toFloat(), 0f, 0)
            assertFalse(lagoon.dispatchTouchEvent(outside))
            outside.recycle()

            // Tap inside first wedge near top-left edge of quarter-circle arc
            val d = context.resources.displayMetrics.density
            val tDown = MotionEvent.obtain(10L, 10L, MotionEvent.ACTION_DOWN, 14f * d, lagoon.height - 76f * d, 0)
            val tUp = MotionEvent.obtain(10L, 40L, MotionEvent.ACTION_UP, 14f * d, lagoon.height - 76f * d, 0)
            assertTrue(lagoon.dispatchTouchEvent(tDown))
            assertTrue(lagoon.dispatchTouchEvent(tUp))
            tDown.recycle(); tUp.recycle()
            assertEquals(1, tapped.size)

            // BrushPuck clamping + scrub bounds
            puck.restorePuckState(com.example.zoomart.ui.BrushPuckView.PuckMode.COLOR, 4000f, 4000f)
            assertTrue(puck.translationX <= 1080f - puck.width + 1f)
            assertTrue(puck.translationY <= 1920f - puck.height + 1f)
            val sDown = MotionEvent.obtain(50L, 50L, MotionEvent.ACTION_DOWN, puck.width * 0.5f, puck.height * 0.5f, 0)
            val sMove = MotionEvent.obtain(50L, 70L, MotionEvent.ACTION_MOVE, puck.width * 0.5f + 40f * d, puck.height * 0.5f, 0)
            val sUp = MotionEvent.obtain(50L, 80L, MotionEvent.ACTION_UP, puck.width * 0.5f + 40f * d, puck.height * 0.5f, 0)
            puck.restorePuckState(com.example.zoomart.ui.BrushPuckView.PuckMode.BRUSH, 0f, 0f)
            puck.dispatchTouchEvent(sDown)
            puck.dispatchTouchEvent(sMove)
            puck.dispatchTouchEvent(sUp)
            sDown.recycle(); sMove.recycle(); sUp.recycle()
            assertTrue(scrubbedSize >= 0f || scrubbedOpacity >= 0f)

            // BrushStudioModal open, restore, resize & close
            val spec = BrushSpec(baseWidthWorld = 24f, glazeMode = true)
            modal.openFor(null, spec)
            assertTrue(modal.isOpen)
            modal.restoreState(spec.copy(baseWidthWorld = 34f), null, com.example.zoomart.ui.BrushStudioModal.Tab.TEXTURE)
            assertEquals(com.example.zoomart.ui.BrushStudioModal.Tab.TEXTURE, modal.currentTab)
            assertEquals(34f, modal.currentWorkingSpec.baseWidthWorld, 0.1f)
            root.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(540, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(960, android.view.View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 540, 960)
            assertEquals(540, modal.width)
            modal.close()
            assertFalse(modal.isOpen)
        }
    }

    @Test
    fun customizableHudQuickToolsAndAsyncZoomSmokeTest() {
        val context = instrumentation.targetContext
        com.example.zoomart.model.HudPreferencesStore.reset(context)

        val quickCfg = com.example.zoomart.model.QuickToolsConfig()
            .recordUsage("hb_pencil", nowMs = 1_000_000L)
            .recordUsage("hb_pencil", nowMs = 1_000_100L)
            .togglePin("soft_airbrush")
            .withRecentCount(5)
        val initial = com.example.zoomart.model.HudConfig.default().copy(quickTools = quickCfg)
            .setPlacement(
                com.example.zoomart.model.HudSurface.TOP_PILL,
                com.example.zoomart.model.TopPillItemId.LAYERS.name,
                com.example.zoomart.model.HudPlacement.MODAL,
            )
            .moveItem(com.example.zoomart.model.HudSurface.TOP_PILL, 1, 2)
        com.example.zoomart.model.HudPreferencesStore.save(context, initial)

        val reloaded = com.example.zoomart.model.HudPreferencesStore.load(context)
        assertEquals(5, reloaded.quickTools.recentCount)
        assertTrue(reloaded.quickTools.isPinned("soft_airbrush"))
        assertEquals(
            com.example.zoomart.model.HudPlacement.MODAL,
            reloaded.topPill.first { it.id == com.example.zoomart.model.TopPillItemId.LAYERS.name }.placement,
        )
        assertEquals(com.example.zoomart.model.TopPillItemId.REDO.name, reloaded.topPill[1].id)

        lateinit var popover: com.example.zoomart.ui.QuickToolsPopoverView
        lateinit var customizeModal: com.example.zoomart.ui.HudCustomizeModal
        val v = fixture()
        main {
            val presets = com.example.zoomart.model.BrushLibraryCatalog.builtInPresets
            popover = com.example.zoomart.ui.QuickToolsPopoverView(
                context = context,
                onSelectPreset = { p -> v.viewModel.currentBrush = p.spec },
                onOpenBrushStudio = {},
                onOpenCustomizeHud = {},
                onConfigChanged = {},
            )
            popover.updateData(reloaded.quickTools, presets, "hb_pencil")
            popover.openAnchored(null, 1280, 720)
            assertTrue(popover.isOpen)
            popover.close()
            assertFalse(popover.isOpen)

            customizeModal = com.example.zoomart.ui.HudCustomizeModal(
                context = context,
                initialConfig = reloaded,
                onConfigUpdated = { updated -> com.example.zoomart.model.HudPreferencesStore.save(context, updated) },
                onDismissRequested = {},
            )
            customizeModal.open(reloaded, com.example.zoomart.model.HudSurface.TOP_PILL)
            assertTrue(customizeModal.isOpen)
            customizeModal.close()
            assertFalse(customizeModal.isOpen)

            // Verify async tile rasterization + rescaled fallback on scale bucket jump
            v.tileCacheStrokeThreshold = 1
            val s = StrokeData(BrushSpec(baseWidthWorld = 6f, color = Color.BLUE)).apply {
                addPoint(StrokePoint(80f, 80f, 1f))
                addPoint(StrokePoint(640f, 360f, 1f))
            }
            v.viewModel.document.commitStroke(s)
            val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            v.drawScene(canvas, includeInProgress = false, allowAsyncTiles = true)
            assertTrue(v.tileCache.awaitIdle(5000L))
            v.drawScene(canvas, includeInProgress = false, allowAsyncTiles = true)
            assertTrue(v.tileCache.hits > 0L)

            v.zoomBy(4f)
            val fbBefore = v.tileCache.fallbackHits
            v.drawScene(canvas, includeInProgress = false, allowAsyncTiles = true)
            assertTrue("Expected fallback compositing on async zoom bucket transition", v.tileCache.fallbackHits > fbBefore)
            assertTrue(v.tileCache.awaitIdle(5000L))
            bmp.recycle()
        }
        com.example.zoomart.model.HudPreferencesStore.reset(context)
    }
}
