package com.example.zoomart

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.RadioButton
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zoomart.model.*
import com.example.zoomart.ui.ZoomableCanvasView
import com.example.zoomart.util.LatencyProbes
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Informational frame profile on a real window; functional tests do not assert timing thresholds. */
@RunWith(AndroidJUnit4::class)
class DrawingFrameProfileTest {
    @Test fun hardwareCanvasPanZoomProfile() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val activity=instrumentation.startActivitySync(Intent(instrumentation.targetContext,DrawingProfileActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as DrawingProfileActivity
        val thread=HandlerThread("frame-profile").apply { start() }
        try {
            for(count in listOf(1000,10000)) {
                activity.canvas.tileCache.cancelPending()
                assertTrue(activity.canvas.tileCache.awaitIdle(5000L))
                val statsStart = activity.canvas.tileCache.statsSnapshot()
                val bypassStart = activity.canvas.tileGridBypassCount
                val engagedStart = activity.canvas.tileGridEngagedFrames
                val overlayNanosStart = activity.canvas.tileOverlayNanos
                val fallbackNanosStart = activity.canvas.tileFallbackLookupNanos
                val samples=Collections.synchronizedList(mutableListOf<Double>())
                val dropped=java.util.concurrent.atomic.AtomicInteger()
                val done=CountDownLatch(1)
                val listener=Window.OnFrameMetricsAvailableListener { _,metrics,lost ->
                    samples.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION)/1_000_000.0);dropped.addAndGet(lost)
                }
                instrumentation.runOnMainSync {
                    val view=activity.canvas;val doc=view.viewModel.document
                    doc.layers.forEach { it.strokes.clear() }
                    repeat(count) { n ->
                        val stroke=StrokeData(BrushSpec(baseWidthWorld=2f))
                        repeat(40) { p -> stroke.addPoint(StrokePoint((n%100)*12f+p*0.2f,(n/100)*6f+p*0.12f,0.6f)) }
                        doc.activeLayer.strokes.add(stroke)
                    }
                    doc.reindex()
                    activity.window.addOnFrameMetricsAvailableListener(listener,Handler(thread.looper))
                    ValueAnimator.ofFloat(0f,1f).apply {
                        duration=6000
                        addUpdateListener { animation ->
                            val t=animation.animatedValue as Float
                            view.viewModel.camera.scale=1f+t
                            view.viewModel.camera.transX=-t*300f
                            view.invalidate()
                        }
                        addListener(object : android.animation.AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: android.animation.Animator) { done.countDown() }
                        })
                        start()
                    }
                }
                assertTrue(done.await(30,TimeUnit.SECONDS))
                instrumentation.runOnMainSync { activity.window.removeOnFrameMetricsAvailableListener(listener) }
                val drain=CountDownLatch(1);Handler(thread.looper).post { drain.countDown() };assertTrue(drain.await(5,TimeUnit.SECONDS))
                val sorted=synchronized(samples) { samples.sorted() }
                assertTrue("No frame metrics collected",sorted.isNotEmpty())
                val statsEnd = activity.canvas.tileCache.statsSnapshot()
                val dHits = statsEnd.hits - statsStart.hits
                val dMisses = statsEnd.misses - statsStart.misses
                val dFallback = statsEnd.fallbackHits - statsStart.fallbackHits
                val dWarmup = statsEnd.warmupRenders - statsStart.warmupRenders
                val bypass = activity.canvas.tileGridBypassCount - bypassStart
                val engaged = activity.canvas.tileGridEngagedFrames - engagedStart
                val overlayMsPerFrame = (activity.canvas.tileOverlayNanos - overlayNanosStart) / 1_000_000.0 / engaged.coerceAtLeast(1L)
                val fallbackMsPerFrame = (activity.canvas.tileFallbackLookupNanos - fallbackNanosStart) / 1_000_000.0 / engaged.coerceAtLeast(1L)
                assertEquals("$count strokes: visible tile grid bypassed to direct draw $bypass times (cache budget/eligibility regression)", 0L, bypass)
                assertTrue("$count strokes: RetainedTileCache never engaged (tileHits+tileMisses=0, engagedFrames=$engaged); silent direct-draw fallback", dHits + dMisses > 0L && engaged > 0L)
                val report="$count strokes/${count*40} points: frames=${sorted.size}, p50=${sorted[sorted.size/2]} ms, p95=${sorted[(sorted.size*0.95).toInt().coerceAtMost(sorted.lastIndex)]} ms, over16.7=${sorted.count { it>16.7 }}, tileHits=$dHits, tileMisses=$dMisses, fallbackHits=$dFallback, warmupRenders=$dWarmup, engagedFrames=$engaged, gridBypass=$bypass, uiTileCompositeMsPerFrame=${"%.3f".format(overlayMsPerFrame)}, fallbackLookupMsPerFrame=${"%.3f".format(fallbackMsPerFrame)}, missedMetrics=${dropped.get()}"
                android.util.Log.i("ZoomArtFrames",report)
                java.io.File(instrumentation.targetContext.cacheDir,"frame_profile_$count.txt").writeText(report)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            thread.quitSafely()
        }
    }

    @Test fun mixedDualTextureGlazeProfile() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, DrawingProfileActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as DrawingProfileActivity
        val thread = HandlerThread("glaze-frame-profile").apply { start() }
        val mixIds = listOf(
            "copic_blending_marker",
            "watercolor_wash",
            "charcoal",
            "soft_airbrush",
            "technical_pencil",
        )
        val specs = mixIds.mapNotNull { BrushLibraryCatalog.byId(it)?.spec }
        assertEquals(mixIds.size, specs.size)
        try {
            for (count in listOf(1000, 5000)) {
                activity.canvas.tileCache.cancelPending()
                assertTrue(activity.canvas.tileCache.awaitIdle(5000L))
                val statsStart = activity.canvas.tileCache.statsSnapshot()
                val bypassStart = activity.canvas.tileGridBypassCount
                val engagedStart = activity.canvas.tileGridEngagedFrames
                val overlayNanosStart = activity.canvas.tileOverlayNanos
                val fallbackNanosStart = activity.canvas.tileFallbackLookupNanos
                val samples = Collections.synchronizedList(mutableListOf<Double>())
                val dropped = java.util.concurrent.atomic.AtomicInteger()
                val done = CountDownLatch(1)
                val listener = Window.OnFrameMetricsAvailableListener { _, metrics, lost ->
                    samples.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000.0)
                    dropped.addAndGet(lost)
                }
                instrumentation.runOnMainSync {
                    val view = activity.canvas
                    val doc = view.viewModel.document
                    doc.layers.forEach { it.strokes.clear() }
                    repeat(count) { n ->
                        val spec = specs[n % specs.size].copy(
                            color = when (n % 4) {
                                0 -> 0xFF2B4C7E.toInt()
                                1 -> 0xFFC85A32.toInt()
                                2 -> 0xFF3E7B58.toInt()
                                else -> 0xFF1F242D.toInt()
                            }
                        )
                        val stroke = StrokeData(spec)
                        val bx = (n % 80) * 14f
                        val by = (n / 80) * 10f
                        repeat(18) { p ->
                            stroke.addPoint(StrokePoint(bx + p * 0.9f, by + (p % 3) * 0.6f, 0.35f + (p % 5) * 0.14f))
                        }
                        doc.activeLayer.strokes.add(stroke)
                    }
                    doc.reindex()
                    activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
                    ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 6000
                        addUpdateListener { animation ->
                            val t = animation.animatedValue as Float
                            view.viewModel.camera.scale = 1f + t * 0.8f
                            view.viewModel.camera.transX = -t * 260f
                            view.viewModel.camera.transY = -t * 140f
                            view.invalidate()
                        }
                        addListener(object : android.animation.AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: android.animation.Animator) {
                                done.countDown()
                            }
                        })
                        start()
                    }
                }
                assertTrue(done.await(45, TimeUnit.SECONDS))
                instrumentation.runOnMainSync { activity.window.removeOnFrameMetricsAvailableListener(listener) }
                val drain = CountDownLatch(1)
                Handler(thread.looper).post { drain.countDown() }
                assertTrue(drain.await(5, TimeUnit.SECONDS))
                val sorted = synchronized(samples) { samples.sorted() }
                assertTrue("No frame metrics collected for $count mixed strokes", sorted.isNotEmpty())
                val statsEnd = activity.canvas.tileCache.statsSnapshot()
                val dHits = statsEnd.hits - statsStart.hits
                val dMisses = statsEnd.misses - statsStart.misses
                val dFallback = statsEnd.fallbackHits - statsStart.fallbackHits
                val dWarmup = statsEnd.warmupRenders - statsStart.warmupRenders
                val bypass = activity.canvas.tileGridBypassCount - bypassStart
                val engaged = activity.canvas.tileGridEngagedFrames - engagedStart
                val overlayMsPerFrame = (activity.canvas.tileOverlayNanos - overlayNanosStart) / 1_000_000.0 / engaged.coerceAtLeast(1L)
                val fallbackMsPerFrame = (activity.canvas.tileFallbackLookupNanos - fallbackNanosStart) / 1_000_000.0 / engaged.coerceAtLeast(1L)
                assertEquals("mixed $count strokes: visible tile grid bypassed to direct draw $bypass times (cache budget/eligibility regression)", 0L, bypass)
                assertTrue("mixed $count strokes: RetainedTileCache never engaged (tileHits+tileMisses=0, engagedFrames=$engaged); silent direct-draw fallback", dHits + dMisses > 0L && engaged > 0L)
                val report = "mixed_${count}strokes: frames=${sorted.size}, p50=${sorted[sorted.size / 2]} ms, p95=${sorted[(sorted.size * 0.95).toInt().coerceAtMost(sorted.lastIndex)]} ms, tileHits=$dHits, tileMisses=$dMisses, fallbackHits=$dFallback, warmupRenders=$dWarmup, engagedFrames=$engaged, gridBypass=$bypass, uiTileCompositeMsPerFrame=${"%.3f".format(overlayMsPerFrame)}, fallbackLookupMsPerFrame=${"%.3f".format(fallbackMsPerFrame)}, missedMetrics=${dropped.get()}"
                android.util.Log.i("ZoomArtFrames", report)
                java.io.File(instrumentation.targetContext.cacheDir, "mixed_frame_profile_$count.txt").writeText(report)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            thread.quitSafely()
        }
    }

    @Test fun layeredInteractiveDrawingStressProfile() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, DrawingProfileActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as DrawingProfileActivity
        val thread = HandlerThread("interactive-stress-profile").apply { start() }
        val pencilSpec = BrushLibraryCatalog.byId("technical_pencil")?.spec
            ?: BrushSpec(baseWidthWorld = 5f, color = 0xFF1A1A1A.toInt(), opacity = 0.9f)
        val markerSpec = BrushLibraryCatalog.byId("copic_blending_marker")?.spec
            ?: BrushSpec(baseWidthWorld = 24f, color = 0xFFC85A32.toInt(), opacity = 0.36f, glazeMode = true)
        try {
            instrumentation.waitForIdleSync()
            val samples = Collections.synchronizedList(mutableListOf<Double>())
            val dropped = java.util.concurrent.atomic.AtomicInteger()
            val listener = Window.OnFrameMetricsAvailableListener { _, metrics, lost ->
                samples.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000.0)
                dropped.addAndGet(lost)
            }
            var heapStartMb = 0.0
            var heapPeakMb = 0.0
            instrumentation.runOnMainSync {
                val view = activity.canvas
                val doc = view.viewModel.document
                doc.layers.forEach { it.strokes.clear() }
                // Ensure 3 layers (below, active, above) so layered compositing is exercised.
                while (doc.layers.size < 3) {
                    doc.layers.add(LayerData(name = "Stress ${doc.layers.size + 1}"))
                }
                doc.activeLayerIndex = 1
                // Seed 40 base strokes on bottom layer & 20 overlay strokes on top layer.
                for (i in 0 until 40) {
                    val s = StrokeData(pencilSpec.copy(color = 0xFF2B4C7E.toInt()))
                    val bx = 40f + (i % 10) * 55f
                    val by = 40f + (i / 10) * 65f
                    for (p in 0 until 12) {
                        s.addPoint(StrokePoint(bx + p * 4f, by + (p % 3) * 2f, 0.7f))
                    }
                    doc.layers[0].strokes.add(s)
                }
                for (i in 0 until 20) {
                    val s = StrokeData(markerSpec.copy(opacity = 0.35f))
                    val bx = 60f + (i % 8) * 65f
                    val by = 60f + (i / 8) * 80f
                    for (p in 0 until 10) {
                        s.addPoint(StrokePoint(bx + p * 5f, by + (p % 2) * 3f, 0.6f))
                    }
                    doc.layers[2].strokes.add(s)
                }
                doc.reindex()
                heapStartMb = Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0)
                heapPeakMb = heapStartMb
                activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
            }

            fun dispatchStylusStroke(startX: Float, startY: Float, dx: Float, dy: Float, steps: Int, pressure: Float) {
                instrumentation.runOnMainSync {
                    val view = activity.canvas
                    val t0 = SystemClock.uptimeMillis()
                    fun makeEvent(action: Int, step: Int): MotionEvent {
                        val frac = step.toFloat() / steps.coerceAtLeast(1)
                        val props = arrayOf(MotionEvent.PointerProperties().apply {
                            id = 0
                            toolType = MotionEvent.TOOL_TYPE_STYLUS
                        })
                        val coords = arrayOf(MotionEvent.PointerCoords().apply {
                            x = startX + dx * frac
                            y = startY + dy * frac
                            this.pressure = pressure
                            size = 0.25f
                        })
                        return MotionEvent.obtain(
                            t0, t0 + step * 8L, action, 1, props, coords,
                            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0
                        )
                    }
                    val down = makeEvent(MotionEvent.ACTION_DOWN, 0)
                    view.onTouchEvent(down)
                    down.recycle()
                    for (s in 1..steps) {
                        val move = makeEvent(MotionEvent.ACTION_MOVE, s)
                        view.onTouchEvent(move)
                        move.recycle()
                    }
                    val up = makeEvent(MotionEvent.ACTION_UP, steps)
                    view.onTouchEvent(up)
                    up.recycle()
                    val nowMb = Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0)
                    if (nowMb > heapPeakMb) heapPeakMb = nowMb
                }
            }

            // 320 interactive strokes on the active layer inside one viewport (pencils, markers, and periodic erases).
            val w = activity.canvas.width.coerceAtLeast(600).toFloat()
            val h = activity.canvas.height.coerceAtLeast(600).toFloat()
            for (i in 0 until 320) {
                val mod = i % 10
                instrumentation.runOnMainSync {
                    val canvas = activity.canvas
                    val vm = canvas.viewModel
                    when {
                        mod == 9 -> {
                            canvas.tool = ZoomableCanvasView.Tool.ERASE
                            vm.currentBrush = vm.currentBrush.copy(baseWidthWorld = 18f, erase = true)
                        }
                        mod >= 6 -> {
                            canvas.tool = ZoomableCanvasView.Tool.DRAW
                            vm.currentBrush = markerSpec
                        }
                        else -> {
                            canvas.tool = ZoomableCanvasView.Tool.DRAW
                            vm.currentBrush = pencilSpec
                        }
                    }
                }
                val sx = 48f + (i % 16) * ((w - 140f) / 16f)
                val sy = 72f + ((i / 16) % 20) * ((h - 160f) / 20f)
                dispatchStylusStroke(sx, sy, 68f, if (i % 2 == 0) 22f else -18f, 12, 0.78f)
            }

            val drain = CountDownLatch(1)
            Handler(thread.looper).post { drain.countDown() }
            assertTrue(drain.await(5, TimeUnit.SECONDS))
            var heapEndMb = 0.0
            instrumentation.runOnMainSync {
                activity.window.removeOnFrameMetricsAvailableListener(listener)
                heapEndMb = Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0)
            }
            val sorted = synchronized(samples) { samples.sorted() }
            assertTrue("No frame metrics collected for interactive stress profile", sorted.isNotEmpty())
            val p50 = sorted[sorted.size / 2]
            val p95 = sorted[(sorted.size * 0.95).toInt().coerceAtMost(sorted.lastIndex)]
            val p99 = sorted[(sorted.size * 0.99).toInt().coerceAtMost(sorted.lastIndex)]
            val jankCount = sorted.count { it > 16.67 }
            val jankPct = 100.0 * jankCount / sorted.size
            val report = "interactive_320strokes: frames=${sorted.size}, p50=${"%.2f".format(p50)}ms, p95=${"%.2f".format(p95)}ms, p99=${"%.2f".format(p99)}ms, jankPct=${"%.1f".format(jankPct)}%, nativeHeapStart=${"%.2f".format(heapStartMb)}MB, nativeHeapPeak=${"%.2f".format(heapPeakMb)}MB, nativeHeapEnd=${"%.2f".format(heapEndMb)}MB, missedMetrics=${dropped.get()}"
            android.util.Log.i("ZoomArtFrames", report)
            java.io.File(instrumentation.targetContext.cacheDir, "interactive_stress_profile.txt").writeText(report)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            thread.quitSafely()
        }
    }

    @Test fun interStrokeAndPopoverLatencyProfile() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val pkg = instrumentation.targetContext.packageName
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, DrawingProfileActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as DrawingProfileActivity
        lateinit var harness: DrawingProfileActivity.LatencyHarness
        try {
            instrumentation.waitForIdleSync()
            val pencilSpec = BrushLibraryCatalog.byId("technical_pencil")?.spec
                ?: BrushSpec(baseWidthWorld = 5f, color = 0xFF1A1A1A.toInt(), opacity = 0.9f)
            val markerSpec = BrushLibraryCatalog.byId("copic_blending_marker")?.spec
                ?: BrushSpec(baseWidthWorld = 24f, color = 0xFFC85A32.toInt(), opacity = 0.36f, glazeMode = true)

            instrumentation.runOnMainSync {
                harness = activity.attachPopoverAndLayersHarness()
                val doc = activity.canvas.viewModel.document
                doc.layers.forEach { it.strokes.clear() }
                while (doc.layers.size < 3) {
                    doc.layers.add(LayerData(name = "Layer ${doc.layers.size + 1}"))
                }
                doc.activeLayerIndex = 1
                for (i in 0 until 100) {
                    val s = StrokeData(pencilSpec.copy(color = 0xFF2B4C7E.toInt()))
                    val bx = 40f + (i % 10) * 55f
                    val by = 40f + (i / 10) * 45f
                    for (p in 0 until 10) s.addPoint(StrokePoint(bx + p * 4f, by + (p % 2) * 2f, 0.75f))
                    doc.layers[0].strokes.add(s)
                }
                for (i in 0 until 100) {
                    val s = StrokeData(markerSpec)
                    val bx = 50f + (i % 10) * 55f
                    val by = 120f + (i / 10) * 45f
                    for (p in 0 until 10) s.addPoint(StrokePoint(bx + p * 4f, by, 0.7f))
                    doc.layers[1].strokes.add(s)
                }
                repeat(2) { m ->
                    val mask = StrokeData(BrushSpec(baseWidthWorld = 22f, hardness = 1f, erase = true)).apply {
                        isMaskErase = true
                        addPoint(StrokePoint(120f + m * 160f, 100f, 1f))
                        addPoint(StrokePoint(120f + m * 160f, 450f, 1f))
                    }
                    doc.layers[1].strokes.add(mask)
                }
                for (i in 0 until 50) {
                    val s = StrokeData(pencilSpec)
                    val bx = 70f + (i % 10) * 50f
                    val by = 220f + (i / 10) * 50f
                    for (p in 0 until 8) s.addPoint(StrokePoint(bx + p * 4f, by + (p % 3), 0.8f))
                    doc.layers[2].strokes.add(s)
                }
                doc.reindex()
                activity.canvas.viewModel.currentBrush = pencilSpec
                activity.canvas.invalidate()
            }

            fun runShell(cmd: String): String {
                val pfd = instrumentation.uiAutomation.executeShellCommand(cmd)
                return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
            }

            fun waitFrames(count: Int) {
                repeat(count) {
                    val latch = CountDownLatch(1)
                    instrumentation.runOnMainSync {
                        Choreographer.getInstance().postFrameCallback { latch.countDown() }
                    }
                    assertTrue(latch.await(3, TimeUnit.SECONDS))
                }
            }

            fun parseGfxSummary(raw: String): String {
                val lines = raw.lines().filter { line ->
                    val t = line.trimStart()
                    t.startsWith("Total frames rendered:") ||
                        t.startsWith("Janky frames:") ||
                        t.startsWith("50th percentile:") ||
                        t.startsWith("90th percentile:") ||
                        t.startsWith("95th percentile:") ||
                        t.startsWith("99th percentile:") ||
                        t.startsWith("Number Missed Vsync:") ||
                        t.startsWith("Number High input latency:") ||
                        t.startsWith("Number Slow UI thread:") ||
                        t.startsWith("Number Slow bitmap uploads:") ||
                        t.startsWith("Number Slow issue draw commands:") ||
                        t.startsWith("HISTOGRAM:")
                }
                return lines.joinToString("\n")
            }

            waitFrames(4)

            // Workload A: 40 rapid back-to-back short stylus strokes with 1-frame vsync barrier between strokes
            LatencyProbes.reset()
            LatencyProbes.enabled = true
            runShell("dumpsys gfxinfo $pkg reset")
            val w = activity.canvas.width.coerceAtLeast(600).toFloat()
            val h = activity.canvas.height.coerceAtLeast(600).toFloat()
            for (i in 0 until 40) {
                val sx = 60f + (i % 10) * ((w - 140f) / 10f)
                val sy = 80f + (i / 10) * ((h - 200f) / 6f)
                instrumentation.runOnMainSync {
                    val view = activity.canvas
                    val t0 = SystemClock.uptimeMillis()
                    fun ev(action: Int, step: Int): MotionEvent {
                        val frac = step / 6f
                        val props = arrayOf(MotionEvent.PointerProperties().apply {
                            id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS
                        })
                        val coords = arrayOf(MotionEvent.PointerCoords().apply {
                            x = sx + 64f * frac
                            y = sy + 18f * frac
                            pressure = 0.78f
                            size = 0.25f
                        })
                        return MotionEvent.obtain(
                            t0, t0 + step * 4L, action, 1, props, coords,
                            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0,
                        )
                    }
                    ev(MotionEvent.ACTION_DOWN, 0).also { view.onTouchEvent(it); it.recycle() }
                    for (s in 1..6) ev(MotionEvent.ACTION_MOVE, s).also { view.onTouchEvent(it); it.recycle() }
                    ev(MotionEvent.ACTION_UP, 6).also { view.onTouchEvent(it); it.recycle() }
                }
                waitFrames(1)
            }
            waitFrames(3)
            val gfxA = parseGfxSummary(runShell("dumpsys gfxinfo $pkg framestats"))
            val probesA = LatencyProbes.formatSummary()

            // Workload B: Popover open/close (10x) + rapid LayersPanel active-layer switch (20x)
            LatencyProbes.reset()
            runShell("dumpsys gfxinfo $pkg reset")
            repeat(10) {
                instrumentation.runOnMainSync {
                    harness.layersPanel.refresh()
                    harness.layersShell.show()
                }
                waitFrames(2)
                instrumentation.runOnMainSync { harness.layersShell.dismissImmediately() }
                waitFrames(1)
            }
            instrumentation.runOnMainSync {
                harness.layersPanel.refresh()
                harness.layersShell.show()
            }
            waitFrames(2)

            fun collectRadios(v: View, out: MutableList<RadioButton>) {
                if (v is RadioButton) out.add(v)
                else if (v is ViewGroup) {
                    for (idx in 0 until v.childCount) collectRadios(v.getChildAt(idx), out)
                }
            }
            for (step in 0 until 20) {
                val targetIdx = (step + 1) % 3
                instrumentation.runOnMainSync {
                    val radios = ArrayList<RadioButton>()
                    collectRadios(harness.layersPanel, radios)
                    if (targetIdx < radios.size) {
                        radios[targetIdx].performClick()
                    }
                }
                waitFrames(2)
            }
            waitFrames(3)
            val gfxB = parseGfxSummary(runShell("dumpsys gfxinfo $pkg framestats"))
            val probesB = LatencyProbes.formatSummary()

            LatencyProbes.enabled = false
            SessionJournal.flush(1000L)
            SessionJournal.clear(harness.probeSessionFile)
            harness.probeSessionFile.delete()

            val report = buildString {
                appendLine("=== WORKLOAD A: 40 RAPID INTER-STROKE CYCLES ===")
                appendLine("--- gfxinfo ---")
                appendLine(gfxA)
                appendLine("--- probes ---")
                appendLine(probesA)
                appendLine()
                appendLine("=== WORKLOAD B: 10 POPOVER OPEN/CLOSE + 20 LAYER SWITCHES ===")
                appendLine("--- gfxinfo ---")
                appendLine(gfxB)
                appendLine("--- probes ---")
                appendLine(probesB)
            }
            android.util.Log.i("ZoomArtLatency", "\n$report")
            java.io.File(instrumentation.targetContext.cacheDir, "latency_profile_report.txt").writeText(report)
        } finally {
            LatencyProbes.enabled = false
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
