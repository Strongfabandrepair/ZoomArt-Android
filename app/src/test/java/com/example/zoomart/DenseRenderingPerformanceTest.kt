package com.example.zoomart

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.BrushLibraryCatalog
import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.GrainTexture
import com.example.zoomart.model.LayerBlend
import com.example.zoomart.model.LayerData
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokeIndex
import com.example.zoomart.model.StrokePoint
import com.example.zoomart.ui.BrushTextureCache
import com.example.zoomart.ui.RetainedTileCache
import com.example.zoomart.ui.ZoomableCanvasView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DenseRenderingPerformanceTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        BrushTextureCache.clearDynamicCaches()
    }

    @Test
    fun grainShaderAndSoftDabCachesAreBoundedAndHitRepeatedKeys() {
        val shaderA = BrushTextureCache.createTintedGrainShader(GrainTexture.CANVAS, 0xFF224466.toInt(), 0.7f, 1.3f)
        val shaderB = BrushTextureCache.createTintedGrainShader(GrainTexture.CANVAS, 0x80224466.toInt(), 0.701f, 1.3f)
        assertNotNull(shaderA)
        assertSame("Equivalent grain parameters should reuse cached BitmapShader", shaderA, shaderB)
        assertTrue("Expected cache hit on second grain lookup", BrushTextureCache.grainShaderHits >= 1L)

        // Drive past the 48-shader LRU capacity and verify bounded eviction
        for (i in 0 until 75) {
            val col = (0xFF000000.toInt()) or ((i * 17) shl 16) or ((i * 31) shl 8) or (i * 7)
            BrushTextureCache.createTintedGrainShader(GrainTexture.ROUGH_TOOTH, col, 0.5f, 1.0f)
        }
        assertTrue("Grain shader LRU size must remain <= 48", BrushTextureCache.grainShaderCacheSize() <= 48)

        val grad1 = BrushTextureCache.getSoftDabGradient(0xFFAA3311.toInt(), 180, 0.42f)
        val grad2 = BrushTextureCache.getSoftDabGradient(0x11AA3311, 180, 0.422f)
        assertSame("Same soft dab parameters should return cached RadialGradient", grad1, grad2)
        assertTrue("Expected soft-dab cache hit", BrushTextureCache.softDabHits >= 1L)

        for (a in 1..200) {
            BrushTextureCache.getSoftDabGradient(0xFF102030.toInt() + a, (a * 3) % 256, 0.35f)
        }
        assertTrue("Soft dab LRU size must remain <= 128", BrushTextureCache.softDabCacheSize() <= 128)
    }

    @Test
    fun queryVisibleLevelSetMatchesQueryVisibleLevelWithoutAllocatingNewLists() {
        val view = ZoomableCanvasView(app)
        val layer = view.viewModel.document.activeLayer
        val levelId = view.viewModel.camera.level.id
        for (i in 0 until 250) {
            val s = StrokeData(BrushSpec(baseWidthWorld = if (i % 50 == 0) 600f else 4f)).apply {
                this.levelId = levelId
            }
            s.addPoint(StrokePoint((i % 25) * 40f, (i / 25) * 40f, 0.7f))
            s.addPoint(StrokePoint((i % 25) * 40f + 25f, (i / 25) * 40f + 15f, 0.8f))
            layer.strokes.add(s)
        }
        view.viewModel.document.reindex()

        val index: StrokeIndex = view.viewModel.document.strokeIndex
        val scratch = HashSet<StrokeData>()
        // Regular span query
        val expected = index.queryVisibleLevel(levelId, 60f, 40f, 380f, 260f).map { it.first }.toSet()
        index.queryVisibleLevelSet(levelId, 60f, 40f, 380f, 260f, scratch)
        assertEquals(expected, scratch)

        // Wide zoom-out span triggering full-scan fallback branch
        val expectedWide = index.queryVisibleLevel(levelId, -50000f, -50000f, 50000f, 50000f).map { it.first }.toSet()
        index.queryVisibleLevelSet(levelId, -50000f, -50000f, 50000f, 50000f, scratch)
        assertEquals(expectedWide, scratch)

        // Non-existent level clears caller set
        index.queryVisibleLevelSet(999999L, 0f, 0f, 100f, 100f, scratch)
        assertTrue(scratch.isEmpty())
    }

    @Test
    fun retainedTileCacheMatchesDirectDrawAcrossMixedGlazeGrainAndBlendLayers() {
        val view = ZoomableCanvasView(app)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(512, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(512, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 512, 512)
        view.tileCacheStrokeThreshold = 1

        val doc = view.viewModel.document
        val baseLayer = doc.activeLayer
        val mix = listOf(
            BrushLibraryCatalog.byId("copic_blending_marker")!!.spec.copy(color = 0xFF3A7CA5.toInt()),
            BrushLibraryCatalog.byId("watercolor_wash")!!.spec.copy(color = 0xFFD96B43.toInt()),
            BrushLibraryCatalog.byId("charcoal")!!.spec.copy(color = 0xFF2B2D42.toInt()),
            BrushLibraryCatalog.byId("soft_airbrush")!!.spec.copy(color = 0xFF6A994E.toInt()),
        )
        for ((idx, spec) in mix.withIndex()) {
            val s = StrokeData(spec)
            for (p in 0..10) {
                s.addPoint(StrokePoint(40f + p * 36f, 60f + idx * 80f + (p % 2) * 18f, 0.3f + (p % 4) * 0.2f))
            }
            baseLayer.strokes.add(s)
        }
        val blendLayer = LayerData(name = "Multiply Glaze", blend = LayerBlend.MULTIPLY, opacity = 0.72f)
        doc.layers.add(blendLayer)
        val glazeStroke = StrokeData(mix[0].copy(color = 0xFFBC4749.toInt()))
        glazeStroke.addPoint(StrokePoint(60f, 50f, 0.7f))
        glazeStroke.addPoint(StrokePoint(380f, 340f, 0.8f))
        blendLayer.strokes.add(glazeStroke)
        doc.reindex()

        val directBmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val cachedBmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)

        view.tileCacheEnabled = false
        Canvas(directBmp).apply {
            drawColor(Color.WHITE)
            view.drawScene(this, includeInProgress = false)
        }

        view.tileCacheEnabled = true
        Canvas(cachedBmp).apply {
            drawColor(Color.WHITE)
            view.drawScene(this, includeInProgress = false)
        }

        val w = 512
        val h = 512
        val pxDirect = IntArray(w * h)
        val pxCached = IntArray(w * h)
        directBmp.getPixels(pxDirect, 0, w, 0, 0, w, h)
        cachedBmp.getPixels(pxCached, 0, w, 0, 0, w, h)
        var maxDiff = 0
        for (i in pxDirect.indices) {
            val a = pxDirect[i]
            val b = pxCached[i]
            if (a != b) {
                maxDiff = maxOf(
                    maxDiff,
                    kotlin.math.abs(Color.red(a) - Color.red(b)),
                    kotlin.math.abs(Color.green(a) - Color.green(b)),
                    kotlin.math.abs(Color.blue(a) - Color.blue(b)),
                )
            }
        }
        assertTrue("Tile cache must produce identical output to direct scene render (maxDiff=$maxDiff)", maxDiff <= 1)
    }

    @Test
    fun tileCacheHitsOnPanInvalidatesOnMutationAndStaysWithinBudgetForTenThousandStrokes() {
        val view = ZoomableCanvasView(app)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1024, 768)

        val doc = view.viewModel.document
        val copic = BrushLibraryCatalog.byId("copic_blending_marker")!!.spec
        val pen = BrushLibraryCatalog.byId("technical_pencil")!!.spec
        repeat(10_000) { idx ->
            val spec = if (idx % 10 == 0) copic else pen
            val s = StrokeData(spec)
            val bx = (idx % 100) * 18f
            val by = (idx / 100) * 14f
            s.addPoint(StrokePoint(bx, by, 0.6f))
            s.addPoint(StrokePoint(bx + 12f, by + 6f, 0.7f))
            doc.activeLayer.strokes.add(s)
        }
        doc.reindex()

        val frameBmp = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBmp)

        view.drawScene(frameCanvas)
        assertTrue("Expected tile misses on cold frame", view.tileCache.misses > 0L)
        assertTrue(
            "Tile cache bytes must stay within budget",
            view.tileCache.currentBytes() <= view.tileCache.hardMaxBytes,
        )

        val hitsBeforePan = view.tileCache.hits
        view.viewModel.camera.panBy(-24f, -16f)
        view.drawScene(frameCanvas)
        assertTrue("Expected tile cache hits while panning within same tile grid", view.tileCache.hits > hitsBeforePan)

        // Mutating scene digest (e.g. changing layer opacity) must invalidate tiles cleanly
        val invBefore = view.tileCache.invalidations
        doc.activeLayer.opacity = 0.65f
        view.drawScene(frameCanvas)
        assertEquals(invBefore + 1L, view.tileCache.invalidations)

        // Alpha-lock live stroke bypasses tile cache so live clip preview stays accurate
        doc.activeLayer.alphaLock = true
        val live = StrokeData(pen).apply { addPoint(StrokePoint(10f, 10f, 0.7f)) }
        view.viewModel.inProgress = live
        val hitsWhileBypassed = view.tileCache.hits
        val missesWhileBypassed = view.tileCache.misses
        view.drawScene(frameCanvas, includeInProgress = true)
        assertEquals(hitsWhileBypassed, view.tileCache.hits)
        assertEquals(missesWhileBypassed, view.tileCache.misses)
        assertTrue("Expected RetainedTileCache tile size == 512", RetainedTileCache.TILE_SIZE == 512)
    }
}
