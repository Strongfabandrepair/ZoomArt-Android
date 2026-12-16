package com.example.zoomart.ui.glass

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import com.example.zoomart.ui.ZoomableCanvasView
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * U1 (UI overhaul): renders the canvas region BEHIND a floating panel
 * into a small bitmap, reusing the canvas's own fast dry tile composite
 * (or drawScene fallback).
 *
 * Performance contract: called ONLY on panel SHOW and drag END, at a
 * reduced scale (~1/8). Per-panel scratch Bitmaps are reused across shows
 * and drags, and identical viewport/scene snapshots skip redraws.
 */
class BackdropSnapshotter(private val canvasView: ZoomableCanvasView) {

    data class SnapshotResult(
        val bitmap: Bitmap,
        val redrawn: Boolean,
    )

    private data class SceneKey(
        val left: Int,
        val top: Int,
        val outW: Int,
        val outH: Int,
        val scale: Float,
        val docRevision: Long,
        val levelId: Long,
        val camScale: Float,
        val camTransX: Float,
        val camTransY: Float,
        val layerVisualHash: Int,
    )

    private class CachedBackdrop {
        var bitmap: Bitmap? = null
        var canvas: Canvas? = null
        var lastKey: SceneKey? = null
    }

    private val cacheByPanel = WeakHashMap<View, CachedBackdrop>()

    internal var cacheHitCountForTest: Int = 0
        private set
    internal var cacheMissCountForTest: Int = 0
        private set
    internal var bitmapAllocCountForTest: Int = 0
        private set

    fun snapshotWithStatus(panel: View, scale: Float = SNAPSHOT_SCALE): SnapshotResult? {
        if (canvasView.width <= 0 || canvasView.height <= 0) return null
        val probeOn = com.example.zoomart.util.LatencyProbes.enabled
        val t0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
        com.example.zoomart.util.LatencyProbes.beginTrace("ZoomArt.backdropSnapshot")
        val left = (panel.left + panel.translationX).roundToInt()
        val top = (panel.top + panel.translationY).roundToInt()
        val l = left.coerceIn(0, canvasView.width - 1)
        val t = top.coerceIn(0, canvasView.height - 1)
        val r = (left + panel.width).coerceIn(l + 1, canvasView.width)
        val b = (top + panel.height).coerceIn(t + 1, canvasView.height)
        val w = max(1, ((r - l) * scale).roundToInt())
        val h = max(1, ((b - t) * scale).roundToInt())
        if (w <= 0 || h <= 0) {
            com.example.zoomart.util.LatencyProbes.endTrace()
            return null
        }

        val key = buildSceneKey(l, t, w, h, scale)
        val entry = cacheByPanel.getOrPut(panel) { CachedBackdrop() }
        val existingBmp = entry.bitmap
        val sameSize = existingBmp != null && !existingBmp.isRecycled &&
            existingBmp.width == w && existingBmp.height == h
        val sceneUnchanged = sameSize && entry.lastKey == key

        if (sceneUnchanged) {
            cacheHitCountForTest++
            com.example.zoomart.util.LatencyProbes.endTrace()
            if (probeOn) {
                com.example.zoomart.util.LatencyProbes.record(
                    com.example.zoomart.util.LatencyProbes.backdropSnapshotNs,
                    SystemClock.elapsedRealtimeNanos() - t0,
                )
            }
            return SnapshotResult(existingBmp!!, redrawn = false)
        }

        cacheMissCountForTest++
        val bmp = if (sameSize) {
            existingBmp!!
        } else {
            bitmapAllocCountForTest++
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { created ->
                entry.bitmap = created
                entry.canvas = Canvas(created)
            }
        }
        val canvas = entry.canvas?.also { it.setBitmap(bmp) } ?: Canvas(bmp).also { entry.canvas = it }
        canvas.drawColor(Color.WHITE)
        canvas.save()
        canvas.scale(scale, scale)
        canvas.translate(-l.toFloat(), -t.toFloat())
        if (!canvasView.drawBackdropSnapshot(canvas)) {
            canvasView.drawScene(canvas, includeInProgress = false)
        }
        canvas.restore()
        entry.lastKey = key

        com.example.zoomart.util.LatencyProbes.endTrace()
        if (probeOn) {
            com.example.zoomart.util.LatencyProbes.record(
                com.example.zoomart.util.LatencyProbes.backdropSnapshotNs,
                SystemClock.elapsedRealtimeNanos() - t0,
            )
        }
        return SnapshotResult(bmp, redrawn = true)
    }

    /**
     * Returns the canvas pixels behind [panel] at [scale] their size, or
     * null when the canvas is not laid out yet (headless tests, first
     * frames) — callers keep scrim-only glass in that case.
     */
    fun snapshot(panel: View, scale: Float = SNAPSHOT_SCALE): Bitmap? =
        snapshotWithStatus(panel, scale)?.bitmap

    private fun buildSceneKey(l: Int, t: Int, w: Int, h: Int, scale: Float): SceneKey {
        val vm = canvasView.viewModel
        val doc = vm.document
        val cam = vm.camera
        var hash = 17
        val layers = doc.layers
        for (i in 0 until layers.size) {
            val layer = layers[i]
            hash = 31 * hash + layer.id.hashCode()
            hash = 31 * hash + layer.contentRevision.hashCode()
            hash = 31 * hash + if (layer.isVisible) 1 else 0
            hash = 31 * hash + (layer.opacity * 1000f).roundToInt()
            hash = 31 * hash + layer.blend.ordinal
            hash = 31 * hash + if (layer.clippingMask) 1 else 0
        }
        return SceneKey(
            left = l,
            top = t,
            outW = w,
            outH = h,
            scale = scale,
            docRevision = doc.contentRevision,
            levelId = cam.level.id,
            camScale = cam.scale,
            camTransX = cam.transX,
            camTransY = cam.transY,
            layerVisualHash = hash,
        )
    }

    companion object {
        /** ~1/8 scale: enough for a blurred backdrop, cheap to render. */
        const val SNAPSHOT_SCALE = 0.125f
    }
}
