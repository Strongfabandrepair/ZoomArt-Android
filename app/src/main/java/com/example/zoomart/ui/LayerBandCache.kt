package com.example.zoomart.ui

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.os.Build
import com.example.zoomart.model.Camera
import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.LayerBlend
import com.example.zoomart.model.LayerData
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.ZoomLevel

/**
 * 3-band viewport layer cache for zero-lag interactive drawing and smooth
 * GPU-transformed pan/zoom with debounced crispness re-bakes.
 *
 * Splits the document stack cleanly around the active layer:
 *   - [belowBmp] : layers [0 .. activeLayerIndex - 1] pre-composited
 *   - [activeBmp]: active layer strokes/shapes/images at full alpha (opacity &
 *                  layer blend are applied at composite time so incremental
 *                  commits on ACTION_UP stay O(1) without full-layer replay)
 *   - [aboveBmp] : layers [activeLayerIndex + 1 .. N - 1] pre-composited
 *
 * When a layer-scoped DST_OUT masking erase stroke starts, [activeBmp] is
 * cloned once into [wetEraseBmp], incremental move segments erase ONLY on
 * [wetEraseBmp], and ACTION_UP swaps [wetEraseBmp] into [activeBmp] in O(1).
 */
class LayerBandCache {

    private var belowBmp: Bitmap? = null
    private var activeBmp: Bitmap? = null
    private var aboveBmp: Bitmap? = null
    private var wetEraseBmp: Bitmap? = null

    private var hasBelowContent = false
    private var hasAboveContent = false

    private val bandCanvas = Canvas()
    private val compositePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val drawMatrix = Matrix()

    var bakedWidth: Int = 0
        private set
    var bakedHeight: Int = 0
        private set
    var bakedLevelId: Long = -1L
        private set
    var bakedLevel: ZoomLevel? = null
        private set
    var bakedScale: Double = 0.0
        private set
    var bakedTransX: Double = 0.0
        private set
    var bakedTransY: Double = 0.0
        private set
    var bakedActiveLayerIndex: Int = -1
        private set
    var bakedDigest: Long = 0L
        private set
    var bakedAllDescendants: Boolean = false
        private set

    private var wetEraseActive = false
    var wetEraseRenderedPoints: Int = 0
        private set

    val isBaked: Boolean
        get() = activeBmp != null && bakedWidth > 0 && bakedHeight > 0 && bakedLevel != null

    /**
     * Returns true when the layer stack can be partitioned cleanly at [activeIdx]
     * without breaking clipping-mask parent coupling across band boundaries.
     */
    fun canBandPartition(doc: DrawingDocument, activeIdx: Int): Boolean {
        if (activeIdx !in 0 until doc.layers.size) return false
        val active = doc.layers[activeIdx]
        if (active.clippingMask) return false
        if (activeIdx + 1 < doc.layers.size && doc.layers[activeIdx + 1].clippingMask) return false
        return true
    }

    fun matchesScene(doc: DrawingDocument, activeIdx: Int, digest: Long, w: Int, h: Int, allDescendants: Boolean): Boolean =
        isBaked &&
            bakedWidth == w &&
            bakedHeight == h &&
            bakedActiveLayerIndex == activeIdx &&
            bakedDigest == digest &&
            bakedAllDescendants == allDescendants &&
            doc.layers.indices.contains(activeIdx)

    /**
     * Computes transform ratio between current camera view and the cached band's
     * [bakedLevel] frame. Returns [ratio] (<= 0 when invalid/unreachable).
     */
    fun computeDriftMatrix(camera: Camera, outMatrix: Matrix = drawMatrix): Float {
        val level = bakedLevel ?: return -1f
        if (!isBaked || bakedScale <= 0.0) return -1f
        val cur = camera.transformToDouble(level)
        val curK = cur[0]
        val curTx = cur[1]
        val curTy = cur[2]
        if (!curK.isFinite() || curK <= 0.0 || !curTx.isFinite() || !curTy.isFinite()) return -1f
        val ratio = (curK / bakedScale).toFloat()
        if (!ratio.isFinite() || ratio <= 0f) return -1f
        outMatrix.reset()
        outMatrix.setTranslate((-bakedTransX).toFloat(), (-bakedTransY).toFloat())
        outMatrix.postScale(ratio, ratio)
        outMatrix.postTranslate(curTx.toFloat(), curTy.toFloat())
        return ratio
    }

    fun needsSettleRebake(camera: Camera): Boolean {
        val level = bakedLevel ?: return false
        if (!isBaked) return false
        val cur = camera.transformToDouble(level)
        val curK = cur[0]
        val curTx = cur[1]
        val curTy = cur[2]
        if (!curK.isFinite() || curK <= 0.0 || !curTx.isFinite() || !curTy.isFinite()) return true
        val ratio = curK / bakedScale
        if (kotlin.math.abs(ratio - 1.0) > 0.002) return true
        if (kotlin.math.abs(curTx - bakedTransX) > 0.5) return true
        if (kotlin.math.abs(curTy - bakedTransY) > 0.5) return true
        return false
    }

    fun isScaleDivergedBeyondCrispness(ratio: Float): Boolean =
        ratio <= 0f || ratio > CRISP_MAX_RATIO || ratio < CRISP_MIN_RATIO

    /**
     * Re-bakes only the needed bands (`0 until activeIdx`, `activeIdx`, `activeIdx + 1 until N`)
     * at the current camera & viewport size.
     */
    fun bakeBands(
        doc: DrawingDocument,
        camera: Camera,
        activeIdx: Int,
        digest: Long,
        w: Int,
        h: Int,
        allDescendants: Boolean,
        renderLayerRange: (Canvas, IntRange) -> Unit,
    ) {
        if (w <= 0 || h <= 0 || activeIdx !in 0 until doc.layers.size) return
        wetEraseActive = false
        wetEraseRenderedPoints = 0

        val belowExists = hasVisibleContent(doc, 0 until activeIdx)
        val aboveExists = hasVisibleContent(doc, (activeIdx + 1) until doc.layers.size)

        hasBelowContent = belowExists
        if (belowExists) {
            val bmp = ensureBitmap(belowBmp, w, h).also { belowBmp = it }
            bmp.eraseColor(Color.TRANSPARENT)
            bandCanvas.setBitmap(bmp)
            renderLayerRange(bandCanvas, 0 until activeIdx)
            bandCanvas.setBitmap(null)
        } else {
            belowBmp?.eraseColor(Color.TRANSPARENT)
        }

        val activeBmpOut = ensureBitmap(activeBmp, w, h).also { activeBmp = it }
        activeBmpOut.eraseColor(Color.TRANSPARENT)
        bandCanvas.setBitmap(activeBmpOut)
        renderLayerRange(bandCanvas, activeIdx..activeIdx)
        bandCanvas.setBitmap(null)

        hasAboveContent = aboveExists
        if (aboveExists) {
            val bmp = ensureBitmap(aboveBmp, w, h).also { aboveBmp = it }
            bmp.eraseColor(Color.TRANSPARENT)
            bandCanvas.setBitmap(bmp)
            renderLayerRange(bandCanvas, (activeIdx + 1) until doc.layers.size)
            bandCanvas.setBitmap(null)
        } else {
            aboveBmp?.eraseColor(Color.TRANSPARENT)
        }

        bakedWidth = w
        bakedHeight = h
        bakedLevel = camera.level
        bakedLevelId = camera.level.id
        bakedScale = camera.scale.toDouble()
        bakedTransX = camera.transX.toDouble()
        bakedTransY = camera.transY.toDouble()
        bakedActiveLayerIndex = activeIdx
        bakedDigest = digest
        bakedAllDescendants = allDescendants
    }

    /**
     * Synchronous O(1) wet-to-dry handoff: draws newly finished stroke(s) straight
     * onto [activeBmp] in baked camera space before clearing the wet stroke.
     */
    fun commitStrokesIncremental(
        newDigest: Long,
        activeLayer: LayerData,
        strokes: List<StrokeData>,
        drawCommittedStroke: (Canvas, StrokeData, Boolean) -> Unit,
    ): Boolean {
        val target = activeBmp ?: return false
        if (!isBaked) return false
        val hadPriorContent = activeLayer.strokes.size > strokes.size ||
            activeLayer.shapes.isNotEmpty() || activeLayer.images.isNotEmpty() || activeLayer.smudges.isNotEmpty()
        bandCanvas.setBitmap(target)
        bandCanvas.save()
        bandCanvas.translate(bakedTransX.toFloat(), bakedTransY.toFloat())
        bandCanvas.scale(bakedScale.toFloat(), bakedScale.toFloat())
        val applyAlphaLock = activeLayer.alphaLock && hadPriorContent
        for (i in 0 until strokes.size) {
            val s = strokes[i]
            drawCommittedStroke(bandCanvas, s, applyAlphaLock && !s.isMaskErase)
        }
        bandCanvas.restore()
        bandCanvas.setBitmap(null)
        bakedDigest = newDigest
        return true
    }

    /** Begins an isolated live masking-erase preview against a single copy of [activeBmp]. */
    fun beginWetMaskErase(): Boolean {
        val src = activeBmp ?: return false
        if (!isBaked) return false
        val wet = ensureBitmap(wetEraseBmp, src.width, src.height).also { wetEraseBmp = it }
        wet.eraseColor(Color.TRANSPARENT)
        bandCanvas.setBitmap(wet)
        bandCanvas.drawBitmap(src, 0f, 0f, null)
        bandCanvas.setBitmap(null)
        wetEraseActive = true
        wetEraseRenderedPoints = 0
        return true
    }

    /** Stamps newly appended segment of live mask-erase stroke onto [wetEraseBmp]. */
    fun advanceWetMaskErase(drawIncremental: (Canvas) -> Int) {
        if (!wetEraseActive) return
        val wet = wetEraseBmp ?: return
        bandCanvas.setBitmap(wet)
        bandCanvas.save()
        bandCanvas.translate(bakedTransX.toFloat(), bakedTransY.toFloat())
        bandCanvas.scale(bakedScale.toFloat(), bakedScale.toFloat())
        wetEraseRenderedPoints = drawIncremental(bandCanvas)
        bandCanvas.restore()
        bandCanvas.setBitmap(null)
    }

    /** Commits the live mask-erase preview into [activeBmp] in O(1) via buffer swap. */
    fun finishWetMaskErase(newDigest: Long): Boolean {
        if (!wetEraseActive) return false
        val wet = wetEraseBmp
        wetEraseActive = false
        wetEraseRenderedPoints = 0
        if (wet != null && !wet.isRecycled) {
            val oldActive = activeBmp
            activeBmp = wet
            wetEraseBmp = oldActive
            bakedDigest = newDigest
            return true
        }
        return false
    }

    fun cancelWetMaskErase() {
        wetEraseActive = false
        wetEraseRenderedPoints = 0
    }

    fun compositeToCanvas(
        canvas: Canvas,
        camera: Camera,
        activeLayer: LayerData,
        applyBlend: (Paint, LayerBlend) -> Unit,
        drawWetInProgress: (Canvas) -> Unit,
    ): Boolean {
        if (!isBaked) return false
        val ratio = computeDriftMatrix(camera, drawMatrix)
        if (ratio <= 0f) return false

        compositePaint.reset()
        compositePaint.isFilterBitmap = true
        compositePaint.isDither = true

        if (hasBelowContent) {
            val b = belowBmp
            if (b != null && !b.isRecycled) {
                canvas.drawBitmap(b, drawMatrix, compositePaint)
            }
        }

        if (activeLayer.isVisible && activeLayer.opacity > 0f) {
            val layerAlpha = (activeLayer.opacity * 255f).toInt().coerceIn(0, 255)
            applyBlend(compositePaint, activeLayer.blend)
            compositePaint.alpha = layerAlpha
            val displayedActive = if (wetEraseActive && wetEraseBmp != null) wetEraseBmp else activeBmp
            if (displayedActive != null && !displayedActive.isRecycled) {
                canvas.drawBitmap(displayedActive, drawMatrix, compositePaint)
            }
            compositePaint.alpha = 255
            compositePaint.xfermode = null
            if (Build.VERSION.SDK_INT >= 29) compositePaint.blendMode = BlendMode.SRC_OVER

            if (!wetEraseActive) {
                drawWetInProgress(canvas)
            }
        }

        if (hasAboveContent) {
            val a = aboveBmp
            if (a != null && !a.isRecycled) {
                compositePaint.xfermode = null
                if (Build.VERSION.SDK_INT >= 29) compositePaint.blendMode = BlendMode.SRC_OVER
                compositePaint.alpha = 255
                canvas.drawBitmap(a, drawMatrix, compositePaint)
            }
        }
        return true
    }

    fun invalidate() {
        bakedDigest = -1L
        bakedActiveLayerIndex = -1
        cancelWetMaskErase()
    }

    fun trimMemory(level: Int) {
        when (TrimPolicy.classify(level)) {
            TrimPolicy.Action.HARD -> release()
            TrimPolicy.Action.SOFT -> {
                wetEraseActive = false
                wetEraseRenderedPoints = 0
                wetEraseBmp?.let { if (!it.isRecycled) it.recycle() }
                wetEraseBmp = null
                if (!hasBelowContent) {
                    belowBmp?.let { if (!it.isRecycled) it.recycle() }
                    belowBmp = null
                }
                if (!hasAboveContent) {
                    aboveBmp?.let { if (!it.isRecycled) it.recycle() }
                    aboveBmp = null
                }
            }
            TrimPolicy.Action.NONE -> Unit
        }
    }

    fun release() {
        wetEraseActive = false
        wetEraseRenderedPoints = 0
        belowBmp?.let { if (!it.isRecycled) it.recycle() }
        activeBmp?.let { if (!it.isRecycled) it.recycle() }
        aboveBmp?.let { if (!it.isRecycled) it.recycle() }
        wetEraseBmp?.let { if (!it.isRecycled) it.recycle() }
        belowBmp = null
        activeBmp = null
        aboveBmp = null
        wetEraseBmp = null
        bakedWidth = 0
        bakedHeight = 0
        bakedLevel = null
        bakedLevelId = -1L
        bakedActiveLayerIndex = -1
        bakedDigest = 0L
    }

    private fun hasVisibleContent(doc: DrawingDocument, range: IntRange): Boolean {
        for (i in range) {
            val l = doc.layers[i]
            if (l.isVisible && l.opacity > 0f &&
                (l.strokes.isNotEmpty() || l.shapes.isNotEmpty() || l.images.isNotEmpty() || l.smudges.isNotEmpty())
            ) {
                return true
            }
        }
        return false
    }

    private fun ensureBitmap(existing: Bitmap?, w: Int, h: Int): Bitmap {
        if (existing != null && !existing.isRecycled && existing.width == w && existing.height == h) {
            return existing
        }
        existing?.let { if (!it.isRecycled) it.recycle() }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }

    companion object {
        const val CRISP_MAX_RATIO = 1.35f
        const val CRISP_MIN_RATIO = 0.75f
        const val SETTLE_DEBOUNCE_MS = 140L
    }
}
