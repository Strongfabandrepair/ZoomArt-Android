package com.example.zoomart

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.BrushCategory
import com.example.zoomart.model.BrushLibraryCatalog
import com.example.zoomart.model.BrushPreset
import com.example.zoomart.model.BrushPresetCodec
import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.DocumentCodec
import com.example.zoomart.model.DrawingGuideState
import com.example.zoomart.model.DrawingViewModel
import com.example.zoomart.model.DynamicsCurve
import com.example.zoomart.model.GrainTexture
import com.example.zoomart.model.GuideMode
import com.example.zoomart.model.LayerBlend
import com.example.zoomart.model.PredictiveStrokeEngine
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.model.StrokePoint
import com.example.zoomart.ui.BrushPuckView
import com.example.zoomart.ui.LagoonMenuView
import com.example.zoomart.ui.ZoomableCanvasView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Unit & Robolectric integration tests for the Sketchbook Tablet + Sketchbook Pro
 * hybrid UI and Custom Brush Studio engine.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HybridStudioTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    // ---------------- BrushPreset catalog & JSON serialization ----------------

    @Test
    fun brushLibraryCoversAllSketchbookCategoriesAndCopicGlazeMode() {
        val all = BrushLibraryCatalog.builtInPresets
        assertTrue("at least 24 built-in presets", all.size >= 24)

        val pencils = BrushLibraryCatalog.byCategory(BrushCategory.PENCILS)
        val markers = BrushLibraryCatalog.byCategory(BrushCategory.MARKERS)
        val paint = BrushLibraryCatalog.byCategory(BrushCategory.AIRBRUSH_PAINT)
        val smudge = BrushLibraryCatalog.byCategory(BrushCategory.SMUDGE_ERASE)
        assertTrue(pencils.size >= 8)
        assertTrue(markers.size >= 4)
        assertTrue(paint.size >= 7)
        assertTrue(smudge.size >= 6)

        val copic = markers.firstOrNull { it.id == "copic_blending_marker" }
        assertNotNull("Copic blending marker preset exists", copic)
        assertTrue("Copic blending marker uses glaze mode", copic!!.spec.glazeMode)
        assertEquals(GrainTexture.MARKER_BLEED, copic.spec.grainTexture)
    }

    @Test
    fun brushPresetJsonRoundTripPreservesAllStudioParameters() {
        val original = BrushPreset(
            id = "custom_cosmos_wash",
            name = "Cosmos Wash",
            category = BrushCategory.CUSTOM,
            description = "Textured wet brush",
            builtIn = false,
            spec = BrushSpec(
                color = 0xFF88DFD0.toInt(),
                baseWidthWorld = 24f,
                opacity = 0.72f,
                flow = 0.65f,
                hardness = 0.4f,
                roundness = 0.78f,
                spacingWorld = 3.5f,
                scatterWorld = 4.2f,
                rotationJitterDeg = 35f,
                followDirection = true,
                streamline = 0.5f,
                grainTexture = GrainTexture.COLD_PRESS_WATERCOLOR,
                grainScale = 1.6f,
                grainDepth = 0.75f,
                grainContrast = 1.3f,
                grainWorldSpace = false,
                taperStart = 0.25f,
                taperEnd = 0.35f,
                tipSharpness = 0.85f,
                wetMix = 0.6f,
                paintLoad = 0.55f,
                dilution = 0.45f,
                hueJitter = 0.12f,
                saturationJitter = 0.15f,
                brightnessJitter = 0.1f,
                glazeMode = true,
                sizeCurve = DynamicsCurve.SOFT_TOUCH,
                opacityCurve = DynamicsCurve.FIRM_PRESS,
                tiltToSize = 0.5f,
                tiltToOpacity = 0.25f,
                velocityToSize = -0.3f,
                velocityToScatter = 0.2f,
            ),
        )

        val json = BrushPresetCodec.toJson(original)
        val parsed = BrushPresetCodec.fromJson(json)
        assertNotNull(parsed)
        assertEquals(original.id, parsed!!.id)
        assertEquals(original.name, parsed.name)
        assertEquals(original.category, parsed.category)
        assertFalse(parsed.builtIn)
        assertEquals(original.spec.baseWidthWorld, parsed.spec.baseWidthWorld, 0.01f)
        assertEquals(original.spec.opacity, parsed.spec.opacity, 0.01f)
        assertEquals(original.spec.flow, parsed.spec.flow, 0.01f)
        assertEquals(original.spec.spacingWorld, parsed.spec.spacingWorld, 0.01f)
        assertEquals(original.spec.scatterWorld, parsed.spec.scatterWorld, 0.01f)
        assertEquals(original.spec.grainTexture, parsed.spec.grainTexture)
        assertEquals(original.spec.grainWorldSpace, parsed.spec.grainWorldSpace)
        assertEquals(original.spec.taperStart, parsed.spec.taperStart, 0.01f)
        assertEquals(original.spec.taperEnd, parsed.spec.taperEnd, 0.01f)
        assertEquals(original.spec.wetMix, parsed.spec.wetMix, 0.01f)
        assertEquals(original.spec.hueJitter, parsed.spec.hueJitter, 0.01f)
        assertEquals(original.spec.glazeMode, parsed.spec.glazeMode)
        assertEquals(original.spec.sizeCurve, parsed.spec.sizeCurve)
        assertEquals(original.spec.opacityCurve, parsed.spec.opacityCurve)
        assertEquals(original.spec.tiltToSize, parsed.spec.tiltToSize, 0.01f)
        assertEquals(original.spec.velocityToSize, parsed.spec.velocityToSize, 0.01f)

        val listJson = BrushPresetCodec.listToJson(listOf(original))
        val parsedList = BrushPresetCodec.listFromJson(listJson)
        assertEquals(1, parsedList.size)
        assertEquals(original.id, parsedList[0].id)
    }

    // ---------------- DynamicsCurve Bezier evaluation ----------------

    @Test
    fun dynamicsCurvesMatchEndpointsAndResponseShapes() {
        assertEquals(0f, DynamicsCurve.LINEAR.evaluate(0f), 0.001f)
        assertEquals(0.5f, DynamicsCurve.LINEAR.evaluate(0.5f), 0.02f)
        assertEquals(1f, DynamicsCurve.LINEAR.evaluate(1f), 0.001f)

        val softMid = DynamicsCurve.SOFT_TOUCH.evaluate(0.5f)
        val firmMid = DynamicsCurve.FIRM_PRESS.evaluate(0.5f)
        assertTrue("soft touch bows above linear ($softMid)", softMid > 0.6f)
        assertTrue("firm press bows below linear ($firmMid)", firmMid < 0.4f)

        var prev = 0f
        for (i in 1..20) {
            val v = DynamicsCurve.S_CURVE.evaluate(i / 20f)
            assertTrue("S-curve monotonic at step $i ($v >= $prev)", v >= prev - 1e-4f)
            prev = v
        }
    }

    // ---------------- Predictive Stroke Engine ----------------

    @Test
    fun predictiveStrokeRecognizesStraightLinesAndCircles() {
        val wobblyLine = (0..20).map { i ->
            val x = i * 10f
            val y = 50f + if (i % 2 == 0) 2.5f else -2.5f
            StrokePoint(x, y, pressure01 = 0.8f)
        }
        val finalizedLine = PredictiveStrokeEngine.finalizeStroke(wobblyLine, level = 3)
        assertEquals(PredictiveStrokeEngine.RecognizedShape.LINE, finalizedLine.recognized)
        assertTrue(finalizedLine.points.size >= 4)
        for (pt in finalizedLine.points) {
            assertTrue("point snapped close to y=50 (${pt.y})", abs(pt.y - 50f) < 5f)
        }

        val roughCircle = (0..36).map { i ->
            val a = (2.0 * PI * i / 36.0).toFloat()
            val r = 80f + if (i % 3 == 0) 3f else -2f
            StrokePoint(100f + cos(a) * r, 100f + sin(a) * r, pressure01 = 0.7f)
        }
        val finalizedCircle = PredictiveStrokeEngine.finalizeStroke(roughCircle, level = 4)
        assertEquals(PredictiveStrokeEngine.RecognizedShape.CIRCLE, finalizedCircle.recognized)
        assertTrue(finalizedCircle.points.size >= 36)
        val radii = finalizedCircle.points.map { hypot(it.x - 100f, it.y - 100f) }
        val spread = radii.max() - radii.min()
        assertTrue("recognized circle has uniform radius (spread=$spread)", spread < 8f)
    }

    // ---------------- Drawing Guides & Assists ----------------

    @Test
    fun drawingGuidesConstrainPointsToGeometry() {
        val ruler = DrawingGuideState().apply {
            mode = GuideMode.STRAIGHT_RULER
            centerX = 200f
            centerY = 300f
            angleDeg = 0f
        }
        val (rx, ry) = ruler.constrainScreenPoint(265f, 345f, 200f, 300f, false)
        assertEquals(265f, rx, 0.5f)
        assertEquals(300f, ry, 0.5f)

        val ellipse = DrawingGuideState().apply {
            mode = GuideMode.ELLIPSE_GUIDE
            centerX = 200f
            centerY = 200f
            radiusX = 120f
            radiusY = 60f
        }
        val (ex, ey) = ellipse.constrainScreenPoint(400f, 200f, 400f, 200f, false)
        assertEquals(320f, ex, 0.5f)
        assertEquals(200f, ey, 0.5f)

        val curve = DrawingGuideState().apply {
            mode = GuideMode.FRENCH_CURVE
            centerX = 200f
            centerY = 200f
            radiusX = 150f
            radiusY = 100f
        }
        val (cx, cy) = curve.constrainScreenPoint(220f, 210f, 220f, 210f, false)
        assertTrue(cx.isFinite() && cy.isFinite())

        val persp = DrawingGuideState().apply {
            mode = GuideMode.PERSPECTIVE_GRID
            centerX = 500f
            centerY = 400f
            perspectiveHorizonY = 400f
            perspectiveSpreadX = 400f
        }
        persp.constrainScreenPoint(500f, 500f, 500f, 500f, true)
        val (px, py) = persp.constrainScreenPoint(505f, 560f, 500f, 500f, false)
        assertEquals(500f, px, 2.0f)
        assertTrue(py.isFinite())
    }

    // ---------------- Radial Symmetry & Extended Layers ----------------

    @Test
    fun radialSymmetryGeneratesUpTo16AxesWithSingleUndo() {
        val vm = DrawingViewModel()
        vm.symmetry = DrawingViewModel.Symmetry.RADIAL
        vm.radialSymmetryAxes = 16
        vm.beginStroke(10f, 0f, 0.8f)
        vm.extendStroke(30f, 12f, 0.8f)
        vm.endStroke()

        assertEquals("16 radial axes emit 16 strokes", 16, vm.document.activeLayer.strokes.size)
        assertTrue(vm.document.undo())
        assertEquals("single undo reverts all 16 radial strokes", 0, vm.document.activeLayer.strokes.size)
    }

    @Test
    fun allElevenBlendModesAndLayerLocksRoundTripInDocumentCodec() {
        assertEquals(11, LayerBlend.entries.size)
        val vm = DrawingViewModel()
        // DrawingDocument starts with Background (0) + Layer 1 (1)
        vm.document.setLayerBlend(1, LayerBlend.COLOR_DODGE)
        vm.document.setLayerAlphaLock(1, true)
        vm.document.setLayerClippingMask(1, true)

        assertTrue(vm.document.layers[1].alphaLock)
        assertTrue(vm.document.layers[1].clippingMask)
        assertEquals(LayerBlend.COLOR_DODGE, vm.document.layers[1].blend)

        val json = DocumentCodec.toJson(vm.document, vm.camera)
        val restored = DocumentCodec.fromJson(json)
        assertEquals(2, restored.document.layers.size)
        assertEquals(LayerBlend.COLOR_DODGE, restored.document.layers[1].blend)
        assertTrue(restored.document.layers[1].alphaLock)
        assertTrue(restored.document.layers[1].clippingMask)

        // Undo clipping mask & alpha lock cleanly
        assertTrue(vm.document.undo())
        assertFalse(vm.document.layers[1].clippingMask)
        assertTrue(vm.document.undo())
        assertFalse(vm.document.layers[1].alphaLock)
    }

    // ---------------- Lagoon & Brush Puck touch geometry ----------------

    @Test
    fun lagoonResolvesAllSixWedgesInNormalAndMirroredModesAndPassesThroughOutsideTouches() {
        var lastFlicked: LagoonMenuView.Wedge? = null
        val lagoon = LagoonMenuView(context, onWedgeTap = { }, onWedgeFlick = { lastFlicked = it })
        val size = 500
        lagoon.measure(
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
        )
        lagoon.layout(0, 0, size, size)

        // Touch in far top-right (outside bottom-left quarter circle) must pass through
        val t = SystemClock.uptimeMillis()
        val outside = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 480f, 20f, 0)
        assertFalse("outside-arc touch passes through to canvas", lagoon.onTouchEvent(outside))
        outside.recycle()

        // Hit-test mid-ring across all 6 wedges in bottom-left orientation
        val density = context.resources.displayMetrics.density
        val r = 80f * density
        val seenNormal = mutableSetOf<LagoonMenuView.Wedge>()
        for (idx in 0 until 6) {
            val deg = idx * 15.0 + 7.5
            val rad = Math.toRadians(deg)
            val x = (cos(rad) * r).toFloat()
            val y = size - (sin(rad) * r).toFloat()
            lagoon.wedgeForPoint(x, y)?.let { seenNormal.add(it) }
        }
        assertEquals(6, seenNormal.size)

        // Mirror to bottom-right and verify all 6 wedges still resolve
        lagoon.mirrored = true
        val seenMirrored = mutableSetOf<LagoonMenuView.Wedge>()
        for (idx in 0 until 6) {
            val deg = idx * 15.0 + 7.5
            val rad = Math.toRadians(deg)
            val x = size - (cos(rad) * r).toFloat()
            val y = size - (sin(rad) * r).toFloat()
            lagoon.wedgeForPoint(x, y)?.let { seenMirrored.add(it) }
        }
        assertEquals(6, seenMirrored.size)
        assertEquals(null, lastFlicked)
    }

    @Test
    fun brushPuckScrubsSizeOpacityAndTogglesEraser() {
        var latestSize = 10f
        var latestOpacity = 0.5f
        var previewVisible = false
        var toggledEraser = 0
        var latestColor = Color.RED

        val puck = BrushPuckView(
            context = context,
            onSizeChanged = { latestSize = it },
            onOpacityChanged = { latestOpacity = it },
            onColorChanged = { latestColor = it },
            onToggleEraser = { toggledEraser++ },
            onScrubStateChanged = { active, _, _, _, _ -> previewVisible = active },
        )
        puck.brushSizePx = 10f
        puck.brushOpacity = 0.5f
        val size = (114 * context.resources.displayMetrics.density).toInt()
        puck.measure(
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
        )
        puck.layout(0, 0, size, size)

        val cx = size * 0.5f
        val cy = size * 0.5f
        val t = SystemClock.uptimeMillis()

        // Horizontal drag -> size increase + live preview
        val d1 = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cx, cy, 0)
        val m1 = MotionEvent.obtain(t, t + 16, MotionEvent.ACTION_MOVE, cx + 60f, cy, 0)
        val u1 = MotionEvent.obtain(t, t + 32, MotionEvent.ACTION_UP, cx + 60f, cy, 0)
        assertTrue(puck.onTouchEvent(d1))
        assertTrue(puck.onTouchEvent(m1))
        assertTrue("preview active while scrubbing", previewVisible)
        assertTrue("horizontal drag increased size ($latestSize)", latestSize > 10f)
        puck.onTouchEvent(u1)
        assertFalse("preview clears on release", previewVisible)
        d1.recycle(); m1.recycle(); u1.recycle()

        // Vertical upward drag -> opacity increase
        val d2 = MotionEvent.obtain(t + 50, t + 50, MotionEvent.ACTION_DOWN, cx, cy, 0)
        val m2 = MotionEvent.obtain(t + 50, t + 66, MotionEvent.ACTION_MOVE, cx, cy - 60f, 0)
        val u2 = MotionEvent.obtain(t + 50, t + 82, MotionEvent.ACTION_UP, cx, cy - 60f, 0)
        puck.onTouchEvent(d2); puck.onTouchEvent(m2); puck.onTouchEvent(u2)
        assertTrue("upward drag increased opacity ($latestOpacity)", latestOpacity > 0.5f)
        d2.recycle(); m2.recycle(); u2.recycle()

        // Short center tap -> toggle eraser
        val d3 = MotionEvent.obtain(t + 100, t + 100, MotionEvent.ACTION_DOWN, cx, cy, 0)
        val u3 = MotionEvent.obtain(t + 100, t + 110, MotionEvent.ACTION_UP, cx, cy, 0)
        puck.onTouchEvent(d3); puck.onTouchEvent(u3)
        assertEquals(1, toggledEraser)
        d3.recycle(); u3.recycle()

        // Color Puck mode: inner drag left reduces saturation & outer ring drag rotates hue
        puck.mode = BrushPuckView.PuckMode.COLOR
        puck.activeColor = Color.RED
        val d4 = MotionEvent.obtain(t + 150, t + 150, MotionEvent.ACTION_DOWN, cx, cy, 0)
        val m4 = MotionEvent.obtain(t + 150, t + 170, MotionEvent.ACTION_MOVE, cx - 80f, cy + 40f, 0)
        val u4 = MotionEvent.obtain(t + 150, t + 190, MotionEvent.ACTION_UP, cx - 80f, cy + 40f, 0)
        puck.onTouchEvent(d4); puck.onTouchEvent(m4); puck.onTouchEvent(u4)
        assertTrue("color puck inner drag shifts saturation/luminance", latestColor != Color.RED)
        d4.recycle(); m4.recycle(); u4.recycle()

        // Outer ring drag changes Hue
        val beforeHueColor = latestColor
        val ringR = 40f * context.resources.displayMetrics.density
        val d5 = MotionEvent.obtain(t + 210, t + 210, MotionEvent.ACTION_DOWN, cx + ringR, cy, 0)
        val m5 = MotionEvent.obtain(t + 210, t + 230, MotionEvent.ACTION_MOVE, cx, cy + ringR, 0)
        val u5 = MotionEvent.obtain(t + 210, t + 250, MotionEvent.ACTION_UP, cx, cy + ringR, 0)
        puck.onTouchEvent(d5); puck.onTouchEvent(m5); puck.onTouchEvent(u5)
        assertTrue("color puck outer ring shifts hue", latestColor != beforeHueColor)
        d5.recycle(); m5.recycle(); u5.recycle()
    }

    // ---------------- End-to-end Activity & Infinite Zoom Regression ----------------

    @Test
    fun fullscreenToggleKeepsLagoonAccessibleAndInfiniteZoomTransformsStayIntact() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertEquals(View.VISIBLE, activity.lagoonMenu.visibility)
            assertEquals(View.VISIBLE, activity.leftBrushPalette.visibility)

            // Hide all floating palettes (Lagoon wedge 6) -> Lagoon stays visible!
            activity.toggleAllUiPalettes()
            assertEquals("Lagoon anchor remains visible in fullscreen UI mode", View.VISIBLE, activity.lagoonMenu.visibility)
            assertEquals("Left palette hidden in fullscreen UI mode", View.GONE, activity.leftBrushPalette.visibility)
            assertEquals("Brush puck hidden in fullscreen UI mode", View.GONE, activity.brushPuck.visibility)

            // Toggle back -> restored
            activity.toggleAllUiPalettes()
            assertEquals(View.VISIBLE, activity.leftBrushPalette.visibility)

            // Infinite zoom level promotion + round-trip coordinate precision check
            val canvas: ZoomableCanvasView = activity.canvasView
            val cam = canvas.viewModel.camera
            cam.zoomAt(300f, 400f, 150f)
            assertTrue("zooming past threshold promotes to child zoom level", cam.applyLevelTransitions(300f, 400f))
            assertTrue("camera moved into deeper zoom level", cam.level.depth >= 1)

            val lx = cam.screenToLocalX(300f)
            val ly = cam.screenToLocalY(400f)
            assertEquals(300f, cam.localToScreenX(lx), 0.25f)
            assertEquals(400f, cam.localToScreenY(ly), 0.25f)

            canvas.resetZoom()
            assertTrue("resetZoom returns to root level", cam.level.isRoot)
            assertEquals(1f, cam.scale, 0.001f)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }
}
