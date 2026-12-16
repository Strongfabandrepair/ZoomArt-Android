package com.example.zoomart

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.*
import com.example.zoomart.ui.ZoomableCanvasView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderingRegressionTest {
    private fun view() = ZoomableCanvasView(ApplicationProvider.getApplicationContext()).apply { layout(0, 0, 128, 128) }
    private fun line(color: Int) = StrokeData(BrushSpec(baseWidthWorld = 30f, color = color)).apply {
        addPoint(StrokePoint(20f, 64f, 1f)); addPoint(StrokePoint(108f, 64f, 1f))
    }
    private fun pixel(v: ZoomableCanvasView, live: Boolean = false): Int {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp); canvas.drawColor(Color.WHITE); v.drawScene(canvas, includeInProgress = live)
        val result = bmp.getPixel(64, 64); bmp.recycle(); return result
    }
    @Test fun upperLayerStrokeCoversLowerLayerShape() {
        val v = view(); val vm = v.viewModel
        vm.document.setActiveLayer(0)
        vm.beginShapeGesture(20f, 20f); vm.extendShapeGesture(108f, 108f)
        val shape = vm.endShapeGesture()!!
        shape.fillOn = true
        shape.fillColor = Color.RED
        vm.document.setActiveLayer(1); vm.document.commitStroke(line(Color.BLUE))
        assertEquals(Color.BLUE, pixel(v))
    }
    @Test fun layerOpacityCompositesOverlappingMarksOnce() {
        val v = view(); val doc = v.viewModel.document
        doc.activeLayer.opacity = 0.5f
        doc.commitStroke(line(Color.BLACK)); doc.commitStroke(line(Color.BLACK))
        val value = Color.red(pixel(v))
        assertTrue("Expected half-opacity gray, got $value", value in 126..129)
    }
    @Test fun liveStrokeRemainsBelowUpperLayer() {
        val v = view(); val vm = v.viewModel
        vm.document.commitStroke(line(Color.BLUE))
        vm.document.setActiveLayer(0)
        vm.inProgress = line(Color.RED)
        assertEquals(Color.BLUE, pixel(v, true))
    }

    @Test fun cachedOutlineTracksTransformAndUndo() {
        val v = view(); val doc = v.viewModel.document
        val stroke = line(Color.BLUE)
        doc.commitStroke(stroke)
        assertEquals(Color.BLUE, pixel(v)) // warms outline cache
        doc.selection.selected.add(stroke)
        doc.selection.beginTransform(); doc.selection.translateBy(0f, 60f); doc.selection.endTransform()
        assertEquals(Color.WHITE, pixel(v))
        doc.undo()
        assertEquals(Color.BLUE, pixel(v))
    }

    @Test fun wholeDrawingExportFitsDeepContentWithoutRootPrecisionLoss() {
        val v = view()
        repeat(180) { v.zoomBy(100f) }
        val stroke = line(Color.BLUE).apply { levelId = v.viewModel.camera.level.id }
        v.viewModel.document.commitStroke(stroke)
        val bitmap = com.example.zoomart.export.PngExporter.renderBitmap(v, 256)
        assertEquals(Color.BLUE, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
        bitmap.recycle()
    }

    @Test fun stampSpacingDoesNotDependOnInputSamplingDensity() {
        val v = view()
        fun render(step: Int): Bitmap {
            val stroke = StrokeData(BrushSpec(baseWidthWorld = 6f, spacingWorld = 8f))
            for (x in 8..120 step step) stroke.addPoint(StrokePoint(x.toFloat(),64f,1f))
            return Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888).also {
                v.drawStroke(Canvas(it),stroke,1f)
            }
        }
        val sparse=render(8); val dense=render(1)
        assertTrue(sparse.sameAs(dense))
        sparse.recycle(); dense.recycle()
    }

    @Test fun translucentStrokeCapsDoNotDarkenAtTheirOverlap() {
        val v=view()
        val stroke=StrokeData(BrushSpec(baseWidthWorld=20f,opacity=0.5f)).apply {
            addPoint(StrokePoint(24f,64f,1f)); addPoint(StrokePoint(104f,64f,1f))
        }
        val bitmap=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap); canvas.drawColor(Color.WHITE)
        v.drawStroke(canvas,stroke,1f)
        assertEquals(bitmap.getPixel(64,64),bitmap.getPixel(26,64))
        bitmap.recycle()
    }
    @Test fun calligraphyEndsDoNotHaveRoundBulbs() {
        val v=view()
        val stroke=StrokeData(BrushSpec(baseWidthWorld=20f,angleDeg=45f)).apply {
            addPoint(StrokePoint(24f,64f,1f)); addPoint(StrokePoint(104f,64f,1f))
        }
        val bitmap=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888)
        v.drawStroke(Canvas(bitmap),stroke,1f)
        assertEquals(0, Color.alpha(bitmap.getPixel(15,64)))
        assertEquals(0, Color.alpha(bitmap.getPixel(113,64)))
        assertTrue(Color.alpha(bitmap.getPixel(64,64)) > 0)
        bitmap.recycle()
    }
    @Test fun specialtyStampsKeepTheirShapeThroughSaveAndReopen() {
        val renderedShapes=mutableSetOf<Int>()
        for (shape in StampShape.values()) {
            val v=view()
            val stroke=StrokeData(BrushSpec(baseWidthWorld=24f,spacingWorld=28f,stampShape=shape)).apply {
                addPoint(StrokePoint(24f,64f,1f)); addPoint(StrokePoint(104f,64f,1f))
            }
            v.viewModel.document.commitStroke(stroke)
            val restored=DocumentCodec.fromJson(DocumentCodec.toJson(v.viewModel.document,v.viewModel.camera))
            val copy=restored.document.activeLayer.strokes.single()
            assertEquals(shape,copy.brush.stampShape)
            val a=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888)
            val b=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888)
            v.drawStroke(Canvas(a),stroke,1f); v.drawStroke(Canvas(b),copy,1f)
            assertTrue(a.sameAs(b))
            val pixels=IntArray(128*128); a.getPixels(pixels,0,128,0,0,128,128)
            assertTrue("Each stamp needs a distinct silhouette",renderedShapes.add(pixels.contentHashCode()))
            assertTrue(Color.alpha(a.getPixel(24,64))>0)
            a.recycle(); b.recycle()
        }
    }

    @Test fun maskEraseCutsOnlyActiveLayerWithoutDarkeningLowerLayerOrBackground() {
        val v = view()
        val doc = v.viewModel.document
        // Lower layer 0: solid blue line at y=64
        doc.activeLayerIndex = 0
        doc.commitStroke(line(Color.BLUE))
        // Upper layer 1: solid red line at y=64, masked across middle x=64
        doc.addLayerAboveActive()
        doc.commitStroke(line(Color.RED))
        val mask = StrokeData(BrushSpec(baseWidthWorld = 24f, hardness = 1f, erase = true)).apply {
            isMaskErase = true
            addPoint(StrokePoint(64f, 40f, 1f))
            addPoint(StrokePoint(64f, 88f, 1f))
        }
        doc.commitStroke(mask)

        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        v.drawScene(c, includeInProgress = false)

        // At masked center (64,64), upper red layer is punched out revealing lower blue layer
        val centerPx = bmp.getPixel(64, 64)
        assertTrue("Center masked hole should show blue from layer 0, got=${Integer.toHexString(centerPx)}", Color.blue(centerPx) > 200 && Color.red(centerPx) < 40)
        // Above stroke in erased channel (64, 48), canvas background must stay pure WHITE, never black
        assertEquals(Color.WHITE, bmp.getPixel(64, 48))
        // Unmasked left wing (28,64) keeps red ink
        val wingPx = bmp.getPixel(28, 64)
        assertTrue("Left unmasked segment should remain red", Color.red(wingPx) > 200 && Color.blue(wingPx) < 40)
        bmp.recycle()
    }

    @Test fun longChiselMarkerStrokeHasZeroDashedGapsBeyond2048DabCap() {
        val v = view()
        val copic = BrushLibraryCatalog.byId("copic_blending_marker")!!.spec.copy(
            color = 0xFFD9381E.toInt(),
            baseWidthWorld = 20f,
            spacingWorld = 1.2f,
        )
        val longStroke = StrokeData(copic).apply {
            // Length > 8000 world units inside one 128x128 viewport via serpentine pass!
            var y = 30f
            for (pass in 0 until 80) {
                val x = if (pass % 2 == 0) 10f else 118f
                addPoint(StrokePoint(x, y, 0.85f))
                y = (y + 0.8f).coerceAtMost(98f)
            }
        }
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        v.drawStroke(c, longStroke, 1f, passScale = 1f)
        // Sample last horizontal segment near center x=64, y=97..98: must be continuous ink (not white gap)
        var nonWhiteSamples = 0
        for (x in 24..104 step 4) {
            if (bmp.getPixel(x, 97) != Color.WHITE || bmp.getPixel(x, 98) != Color.WHITE) {
                nonWhiteSamples++
            }
        }
        assertTrue("Long serpentine marker tail must stay solid, nonWhite=$nonWhiteSamples", nonWhiteSamples >= 18)
        bmp.recycle()
    }

    @Test fun technicalPencilRemainsRichDarkEvenWithLightTouchAndLiftTails() {
        val v = view()
        val pencil = BrushLibraryCatalog.byId("technical_pencil")!!.spec.copy(color = Color.BLACK, baseWidthWorld = 10f)
        val stroke = StrokeData(pencil).apply {
            addPoint(StrokePoint(12f, 64f, 0.05f))
            addPoint(StrokePoint(36f, 64f, 0.92f))
            addPoint(StrokePoint(64f, 64f, 0.95f))
            addPoint(StrokePoint(92f, 64f, 0.92f))
            addPoint(StrokePoint(116f, 64f, 0.04f))
        }
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        v.drawStroke(c, stroke, 1f, passScale = 1f)
        val px = bmp.getPixel(64, 64)
        val luma = (Color.red(px) + Color.green(px) + Color.blue(px)) / 3
        assertTrue("Black pencil core luma=$luma should stay rich dark (< 110), not washed-out gray", luma < 110)
        bmp.recycle()
    }

    @Test fun stylusInputSanitizerFiltersLiftOffJumpAndMicroPressureTail() {
        val sanitizer = StylusInputSanitizer()
        sanitizer.recordDown(StylusInputSanitizer.Sample(100f, 100f, 0.65f, eventTimeMs = 10L))
        assertNotNull(sanitizer.filterMove(StylusInputSanitizer.Sample(108f, 100f, 0.72f, eventTimeMs = 18L)))
        assertNotNull(sanitizer.filterMove(StylusInputSanitizer.Sample(116f, 100f, 0.70f, eventTimeMs = 26L)))

        // Spurious coordinate teleport at lift-off with sharp pressure drop must be rejected
        assertNull(sanitizer.filterUp(StylusInputSanitizer.Sample(290f, 180f, 0.25f, eventTimeMs = 34L)))

        // Micro-pressure noise (< 0.015) after normal peak pressure must be rejected
        sanitizer.reset()
        sanitizer.recordDown(StylusInputSanitizer.Sample(50f, 50f, 0.55f, eventTimeMs = 10L))
        assertNotNull(sanitizer.filterMove(StylusInputSanitizer.Sample(56f, 50f, 0.50f, eventTimeMs = 18L)))
        assertNull(sanitizer.filterUp(StylusInputSanitizer.Sample(58f, 50f, 0.004f, eventTimeMs = 24L)))

        // Normal gentle lift-off without teleport must be accepted
        sanitizer.reset()
        sanitizer.recordDown(StylusInputSanitizer.Sample(50f, 50f, 0.55f, eventTimeMs = 10L))
        assertNotNull(sanitizer.filterMove(StylusInputSanitizer.Sample(60f, 50f, 0.55f, eventTimeMs = 18L)))
        assertNotNull(sanitizer.filterUp(StylusInputSanitizer.Sample(66f, 50f, 0.45f, eventTimeMs = 26L)))
    }

    @Test fun tiledIncrementalCommitTouchesOnlyIntersectingTilesAndNeverRebakesOtherLayers() {
        val v = ZoomableCanvasView(ApplicationProvider.getApplicationContext()).apply {
            layout(0, 0, 1080, 1920)
            tileCacheEnabled = false
        }
        val doc = v.viewModel.document
        doc.setActiveLayer(0)
        doc.commitStroke(StrokeData(BrushSpec(baseWidthWorld = 10f, color = Color.RED)).apply {
            addPoint(StrokePoint(40f, 40f, 1f))
            addPoint(StrokePoint(120f, 40f, 1f))
        })
        doc.setActiveLayer(1)
        doc.commitStroke(StrokeData(BrushSpec(baseWidthWorld = 10f, color = Color.BLUE)).apply {
            addPoint(StrokePoint(600f, 700f, 1f))
            addPoint(StrokePoint(700f, 700f, 1f))
        })

        // Warm per-layer tile cache
        val frameBmp = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        v.drawScene(Canvas(frameBmp), allowAsyncTiles = true)
        val rebakesBeforeStroke = v.layerBandCache.totalRebakedLayerCount
        assertTrue(rebakesBeforeStroke >= 2L)

        // Dispatch a short stylus stroke strictly inside tile (0, 0) (0..512px)
        val t0 = android.os.SystemClock.uptimeMillis()
        fun stylus(action: Int, x: Float, y: Float, dt: Long) {
            val props = arrayOf(android.view.MotionEvent.PointerProperties().apply {
                id = 0; toolType = android.view.MotionEvent.TOOL_TYPE_STYLUS
            })
            val coords = arrayOf(android.view.MotionEvent.PointerCoords().apply {
                this.x = x; this.y = y; pressure = 0.8f; size = 1f
            })
            val ev = android.view.MotionEvent.obtain(
                t0, t0 + dt, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0,
                android.view.InputDevice.SOURCE_STYLUS, 0,
            )
            v.onTouchEvent(ev)
            ev.recycle()
        }
        stylus(android.view.MotionEvent.ACTION_DOWN, 100f, 100f, 0L)
        stylus(android.view.MotionEvent.ACTION_MOVE, 140f, 100f, 16L)
        stylus(android.view.MotionEvent.ACTION_UP, 180f, 100f, 32L)

        assertTrue(
            "Incremental ACTION_UP should only touch 1..4 tiles, touched=${v.layerBandCache.lastCommitTouchedTileCount}",
            v.layerBandCache.lastCommitTouchedTileCount in 1..4,
        )
        v.drawScene(Canvas(frameBmp), allowAsyncTiles = true)
        assertEquals(
            "Incremental ACTION_UP must not trigger any full-layer re-bake",
            rebakesBeforeStroke,
            v.layerBandCache.totalRebakedLayerCount,
        )
        frameBmp.recycle()
    }

    @Test fun activeLayerSwitchOpacityAndVisibilityPerformZeroTileRebakes() {
        val v = view().apply { tileCacheEnabled = false }
        val doc = v.viewModel.document
        doc.addLayerAboveActive() // layers: 0, 1, 2
        doc.setActiveLayer(0); doc.commitStroke(line(Color.RED))
        doc.setActiveLayer(1); doc.commitStroke(line(Color.GREEN))
        doc.setActiveLayer(2); doc.commitStroke(line(Color.BLUE))

        fun renderTiledAndSample(): Int {
            val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(Color.WHITE)
            v.drawScene(c, allowAsyncTiles = true)
            val px = bmp.getPixel(64, 64)
            bmp.recycle()
            return px
        }

        assertEquals(Color.BLUE, renderTiledAndSample())
        val rebakesAfterWarm = v.layerBandCache.totalRebakedLayerCount
        assertTrue(rebakesAfterWarm >= 3L)

        // Switching active layer performs 0 re-bakes
        doc.setActiveLayer(0)
        assertEquals(Color.BLUE, renderTiledAndSample())
        assertEquals(rebakesAfterWarm, v.layerBandCache.totalRebakedLayerCount)
        doc.setActiveLayer(1)
        assertEquals(Color.BLUE, renderTiledAndSample())
        assertEquals(rebakesAfterWarm, v.layerBandCache.totalRebakedLayerCount)

        // Hiding top layer reveals layer 1 with 0 re-bakes
        doc.layers[2].isVisible = false
        assertEquals(Color.GREEN, renderTiledAndSample())
        assertEquals(rebakesAfterWarm, v.layerBandCache.totalRebakedLayerCount)

        // Adjusting opacity composites cached tiles cleanly with 0 re-bakes
        doc.layers[1].opacity = 0.5f
        val blended = renderTiledAndSample()
        assertEquals(rebakesAfterWarm, v.layerBandCache.totalRebakedLayerCount)
        assertTrue("Expected green+red mix, got ${Integer.toHexString(blended)}",
            Color.green(blended) in 120..135 && Color.red(blended) in 120..135)
    }
}
