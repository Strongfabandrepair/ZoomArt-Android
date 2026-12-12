package com.example.zoomart

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zoomart.model.*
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
}
