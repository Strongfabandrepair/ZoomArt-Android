package com.example.zoomart.ui

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Build
import com.example.zoomart.model.Camera
import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.LayerBlend
import com.example.zoomart.model.LayerData
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.ZoomLevel
import kotlin.math.floor

/**
 * Per-layer sparse 256x256 tiled viewport cache (eliminates full-viewport
 * GPU bitmap re-uploads on ACTION_UP and makes layer switching O(1) with zero
 * vector re-bake).
 *
 * Each visible [LayerData] owns an independent [LayerTileSet] keyed by [LayerData.id]:
 *   - Only tiles intersecting actual geometry on that layer are allocated
 *     from a pre-warmed, pre-erased [tilePool].
 *   - `ACTION_UP` rasterizes ONLY the finished stroke(s) into the 1–4 intersecting
 *     `256x256` tiles (`lastCommitTouchedTileCount`).
 *   - Active-layer switching, layer visibility, opacity, or blend changes never
 *     touch `LayerData.contentRevision`, so `totalRebakedLayerCount` stays flat
 *     and compositing order updates in O(1).
 *   - Live `DST_OUT` masking strokes clone ONLY the 1–4 tiles under the eraser
 *     tip into [wetEraseTiles] and swap them into the layer on `ACTION_UP`.
 */
class LayerBandCache {

    private class LayerTileSet(
        var bakedRevision: Long = -1L,
        val tiles: HashMap<Long, Bitmap> = HashMap(),
    )

    private val layerCaches = HashMap<Long, LayerTileSet>()
    private val wetEraseTiles = HashMap<Long, Bitmap>()
    private val tilePool = ArrayDeque<Bitmap>()

    private val bandCanvas = Canvas()
    private val compositePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val groupPaint = Paint()
    private val clippingLayerPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    }
    private val drawMatrix = Matrix()
    private val tileMatrix = Matrix()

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
    var bakedAllDescendants: Boolean = false
        private set

    private var cameraDirty = true
    private var wetEraseActive = false
    private var wetEraseLayerId: Long = -1L
    var wetEraseRenderedPoints: Int = 0
        private set

    // Diagnostic counters verified by automated tests
    var lastCommitTouchedTileCount: Int = 0
        private set
    var totalRebakedLayerCount: Long = 0L
        private set
    var totalBakedTileCount: Long = 0L
        private set

    val isBaked: Boolean
        get() = !cameraDirty && bakedWidth > 0 && bakedHeight > 0 && bakedLevel != null

    /**
     * Kept for API compatibility; independent per-layer tiles now support all
     * layer stacks including clipping masks (grouped at composite time).
     */
    fun canBandPartition(doc: DrawingDocument, activeIdx: Int): Boolean =
        activeIdx in 0 until doc.layers.size

    fun matchesScene(
        doc: DrawingDocument,
        activeIdx: Int,
        w: Int,
        h: Int,
        allDescendants: Boolean,
    ): Boolean {
        if (!isBaked || bakedWidth != w || bakedHeight != h || bakedAllDescendants != allDescendants) {
            return false
        }
        if (activeIdx !in 0 until doc.layers.size) return false
        for (i in 0 until doc.layers.size) {
            val l = doc.layers[i]
            if (!l.isVisible || l.opacity <= 0f) continue
            val set = layerCaches[l.id] ?: return false
            if (set.bakedRevision != l.contentRevision) return false
        }
        return true
    }

    /**
     * Computes transform ratio between current camera view and the cached
     * [bakedLevel] frame. Returns ratio (<= 0 when invalid/unreachable).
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
     * Synchronizes cached layer tiles at [camera] & viewport `(w, h)`.
     * Only layers whose `contentRevision` changed (or all visible layers when the
     * camera/viewport invalidated) are re-baked; active-layer switches and
     * visibility/opacity/blend changes perform ZERO layer re-bakes.
     */
    fun syncLayers(
        doc: DrawingDocument,
        camera: Camera,
        w: Int,
        h: Int,
        allDescendants: Boolean,
        forceCameraRebake: Boolean,
        occupiedTilesForLayer: (Int) -> List<Long>,
        renderLayerTile: (Canvas, Int, Int, Int) -> Unit,
    ) {
        if (w <= 0 || h <= 0) return
        wetEraseActive = false
        wetEraseLayerId = -1L
        wetEraseRenderedPoints = 0
        clearWetEraseTiles()

        val geomChanged = forceCameraRebake ||
            cameraDirty ||
            bakedWidth != w ||
            bakedHeight != h ||
            bakedAllDescendants != allDescendants ||
            bakedLevelId != camera.level.id

        if (geomChanged) {
            recycleAllLayerCaches()
            bakedWidth = w
            bakedHeight = h
            bakedLevel = camera.level
            bakedLevelId = camera.level.id
            bakedScale = camera.scale.toDouble()
            bakedTransX = camera.transX.toDouble()
            bakedTransY = camera.transY.toDouble()
            bakedAllDescendants = allDescendants
            cameraDirty = false
        } else {
            // Prune caches belonging to deleted layers so removed sheets never leak tiles.
            val liveIds = HashSet<Long>(doc.layers.size * 2)
            for (i in 0 until doc.layers.size) liveIds.add(doc.layers[i].id)
            val it = layerCaches.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                if (entry.key !in liveIds) {
                    recycleTileMap(entry.value.tiles)
                    it.remove()
                }
            }
        }

        val cols = tileCountForSpan(w)
        val rows = tileCountForSpan(h)
        for (layerIdx in 0 until doc.layers.size) {
            val layer = doc.layers[layerIdx]
            if (!layer.isVisible || layer.opacity <= 0f) continue
            val existing = layerCaches[layer.id]
            if (existing != null && existing.bakedRevision == layer.contentRevision) {
                continue
            }
            val set = existing ?: LayerTileSet().also { layerCaches[layer.id] = it }
            recycleTileMap(set.tiles)
            val hasContent = layer.strokes.isNotEmpty() || layer.shapes.isNotEmpty() ||
                layer.images.isNotEmpty() || layer.smudges.isNotEmpty()
            if (hasContent) {
                val occupiedKeys = occupiedTilesForLayer(layerIdx)
                for (ki in 0 until occupiedKeys.size) {
                    val key = occupiedKeys[ki]
                    val col = tileCol(key)
                    val row = tileRow(key)
                    if (col !in 0 until cols || row !in 0 until rows) continue
                    val bmp = obtainTile()
                    bandCanvas.setBitmap(bmp)
                    bandCanvas.save()
                    bandCanvas.translate((-col * TILE_SIZE).toFloat(), (-row * TILE_SIZE).toFloat())
                    renderLayerTile(bandCanvas, layerIdx, col, row)
                    bandCanvas.restore()
                    bandCanvas.setBitmap(null)
                    set.tiles[key] = bmp
                    totalBakedTileCount++
                }
            }
            set.bakedRevision = layer.contentRevision
            totalRebakedLayerCount++
        }
        prewarmTilePool()
    }

    /**
     * Synchronous O(1) dirty-tile handoff on `ACTION_UP`: draws newly finished
     * stroke(s) ONLY into the `1–4` `512x512` tiles intersecting each stroke's AABB.
     */
    fun commitStrokesIncremental(
        activeLayer: LayerData,
        strokes: List<StrokeData>,
        drawCommittedStroke: (Canvas, StrokeData, Boolean) -> Unit,
    ): Boolean {
        if (!isBaked || strokes.isEmpty()) return false
        val set = layerCaches[activeLayer.id]
            ?: LayerTileSet(bakedRevision = activeLayer.contentRevision).also { layerCaches[activeLayer.id] = it }
        val cols = tileCountForSpan(bakedWidth)
        val rows = tileCountForSpan(bakedHeight)
        val hadPriorContent = activeLayer.strokes.size > strokes.size ||
            activeLayer.shapes.isNotEmpty() || activeLayer.images.isNotEmpty() || activeLayer.smudges.isNotEmpty()
        val applyAlphaLock = activeLayer.alphaLock && hadPriorContent

        val touchedKeys = HashSet<Long>(8)
        for (si in 0 until strokes.size) {
            val s = strokes[si]
            if (s.points.isEmpty()) continue
            val padWorld = s.maxInkPadding()
            val minSx = ((s.minX - padWorld).toDouble() * bakedScale + bakedTransX).toFloat()
            val maxSx = ((s.maxX + padWorld).toDouble() * bakedScale + bakedTransX).toFloat()
            val minSy = ((s.minY - padWorld).toDouble() * bakedScale + bakedTransY).toFloat()
            val maxSy = ((s.maxY + padWorld).toDouble() * bakedScale + bakedTransY).toFloat()
            if (maxSx < 0f || minSx >= bakedWidth || maxSy < 0f || minSy >= bakedHeight) continue
            val col0 = floor(minSx / TILE_SIZE).toInt().coerceIn(0, cols - 1)
            val col1 = floor(maxSx / TILE_SIZE).toInt().coerceIn(0, cols - 1)
            val row0 = floor(minSy / TILE_SIZE).toInt().coerceIn(0, rows - 1)
            val row1 = floor(maxSy / TILE_SIZE).toInt().coerceIn(0, rows - 1)
            if (col1 < col0 || row1 < row0) continue

            for (row in row0..row1) {
                for (col in col0..col1) {
                    val key = tileKey(col, row)
                    var tile = set.tiles[key]
                    if (tile == null || tile.isRecycled) {
                        // Alpha-locked layers cannot paint onto empty transparent regions
                        if (applyAlphaLock && !s.isMaskErase) continue
                        tile = obtainTile().also {
                            set.tiles[key] = it
                        }
                    }
                    touchedKeys.add(key)
                    bandCanvas.setBitmap(tile)
                    bandCanvas.save()
                    bandCanvas.translate((-col * TILE_SIZE).toFloat(), (-row * TILE_SIZE).toFloat())
                    bandCanvas.translate(bakedTransX.toFloat(), bakedTransY.toFloat())
                    bandCanvas.scale(bakedScale.toFloat(), bakedScale.toFloat())
                    drawCommittedStroke(bandCanvas, s, applyAlphaLock && !s.isMaskErase)
                    bandCanvas.restore()
                    bandCanvas.setBitmap(null)
                }
            }
        }
        lastCommitTouchedTileCount = touchedKeys.size
        set.bakedRevision = activeLayer.contentRevision
        return true
    }

    /** Begins an O(1) sparse wet masking-erase session (allocates 0 bitmaps up front). */
    fun beginWetMaskErase(activeLayerId: Long): Boolean {
        if (!isBaked) return false
        clearWetEraseTiles()
        wetEraseActive = true
        wetEraseLayerId = activeLayerId
        wetEraseRenderedPoints = 0
        return true
    }

    /** Stamps newly appended mask-erase points ONLY into the intersecting tiles. */
    fun advanceWetMaskErase(
        activeLayerId: Long,
        screenDirtyRect: RectF,
        drawIncremental: (Canvas) -> Int,
    ) {
        if (!wetEraseActive || wetEraseLayerId != activeLayerId) return
        val drySet = layerCaches[activeLayerId] ?: return
        val cols = tileCountForSpan(bakedWidth)
        val rows = tileCountForSpan(bakedHeight)
        if (screenDirtyRect.right < 0f || screenDirtyRect.left >= bakedWidth ||
            screenDirtyRect.bottom < 0f || screenDirtyRect.top >= bakedHeight
        ) return
        val col0 = floor(screenDirtyRect.left / TILE_SIZE).toInt().coerceIn(0, cols - 1)
        val col1 = floor(screenDirtyRect.right / TILE_SIZE).toInt().coerceIn(0, cols - 1)
        val row0 = floor(screenDirtyRect.top / TILE_SIZE).toInt().coerceIn(0, rows - 1)
        val row1 = floor(screenDirtyRect.bottom / TILE_SIZE).toInt().coerceIn(0, rows - 1)

        var newRenderedPts = wetEraseRenderedPoints
        for (row in row0..row1) {
            for (col in col0..col1) {
                val key = tileKey(col, row)
                var wetTile = wetEraseTiles[key]
                if (wetTile == null || wetTile.isRecycled) {
                    val dryTile = drySet.tiles[key]
                    if (dryTile == null || dryTile.isRecycled) {
                        // Nothing painted on this tile to mask out
                        continue
                    }
                    wetTile = obtainTile()
                    bandCanvas.setBitmap(wetTile)
                    bandCanvas.drawBitmap(dryTile, 0f, 0f, null)
                    bandCanvas.setBitmap(null)
                    wetEraseTiles[key] = wetTile
                }
                bandCanvas.setBitmap(wetTile)
                bandCanvas.save()
                bandCanvas.translate((-col * TILE_SIZE).toFloat(), (-row * TILE_SIZE).toFloat())
                bandCanvas.translate(bakedTransX.toFloat(), bakedTransY.toFloat())
                bandCanvas.scale(bakedScale.toFloat(), bakedScale.toFloat())
                newRenderedPts = drawIncremental(bandCanvas)
                bandCanvas.restore()
                bandCanvas.setBitmap(null)
            }
        }
        wetEraseRenderedPoints = newRenderedPts
    }

    /** Commits only the touched [wetEraseTiles] back into [activeLayer]'s cache in O(1). */
    fun finishWetMaskErase(activeLayer: LayerData): Boolean {
        if (!wetEraseActive) return false
        val targetId = wetEraseLayerId
        wetEraseActive = false
        wetEraseLayerId = -1L
        wetEraseRenderedPoints = 0
        if (targetId != activeLayer.id) {
            clearWetEraseTiles()
            return false
        }
        val set = layerCaches[targetId]
        if (set != null) {
            var swapped = 0
            for ((key, wetTile) in wetEraseTiles) {
                val oldDry = set.tiles.put(key, wetTile)
                if (oldDry != null) recycleTile(oldDry)
                swapped++
            }
            wetEraseTiles.clear()
            lastCommitTouchedTileCount = swapped
            set.bakedRevision = activeLayer.contentRevision
            return true
        }
        clearWetEraseTiles()
        return false
    }

    fun cancelWetMaskErase() {
        wetEraseActive = false
        wetEraseLayerId = -1L
        wetEraseRenderedPoints = 0
        clearWetEraseTiles()
    }

    fun compositeToCanvas(
        canvas: Canvas,
        doc: DrawingDocument,
        camera: Camera,
        applyBlend: (Paint, LayerBlend) -> Unit,
        drawWetInProgress: (Canvas) -> Unit,
    ): Boolean {
        if (!isBaked) return false
        val ratio = computeDriftMatrix(camera, drawMatrix)
        if (ratio <= 0f) return false

        val activeIdx = doc.activeLayerIndex
        var layerIdx = 0
        val layerCount = doc.layers.size
        while (layerIdx < layerCount) {
            val layer = doc.layers[layerIdx]
            // Look ahead for clipping-mask children attached directly above this base layer.
            var clipGroupEnd = layerIdx
            while (clipGroupEnd + 1 < layerCount && doc.layers[clipGroupEnd + 1].clippingMask) {
                clipGroupEnd++
            }
            val hasAttachedClips = clipGroupEnd > layerIdx &&
                (layerIdx + 1..clipGroupEnd).any { ci ->
                    val cl = doc.layers[ci]
                    cl.isVisible && cl.opacity > 0f
                }

            if (hasAttachedClips) {
                if (layer.isVisible && layer.opacity > 0f) {
                    groupPaint.reset()
                    applyBlend(groupPaint, layer.blend)
                    groupPaint.alpha = (layer.opacity * 255f).toInt().coerceIn(0, 255)
                    canvas.saveLayer(null, groupPaint)
                    compositeSingleLayer(canvas, layer, layerIdx == activeIdx, 255, LayerBlend.NORMAL, applyBlend, drawWetInProgress)
                    for (ci in (layerIdx + 1)..clipGroupEnd) {
                        val cl = doc.layers[ci]
                        if (!cl.isVisible || cl.opacity <= 0f) continue
                        clippingLayerPaint.alpha = (cl.opacity * 255f).toInt().coerceIn(0, 255)
                        canvas.saveLayer(null, clippingLayerPaint)
                        compositeSingleLayer(canvas, cl, ci == activeIdx, 255, LayerBlend.NORMAL, applyBlend, drawWetInProgress)
                        canvas.restore()
                    }
                    canvas.restore()
                }
                layerIdx = clipGroupEnd + 1
                continue
            }

            if (layer.isVisible && layer.opacity > 0f) {
                val layerAlpha = (layer.opacity * 255f).toInt().coerceIn(0, 255)
                compositeSingleLayer(canvas, layer, layerIdx == activeIdx, layerAlpha, layer.blend, applyBlend, drawWetInProgress)
            }
            layerIdx++
        }
        return true
    }

    /** Fast dry-only composite into backdrop snapshot canvas. */
    fun compositeDryToCanvas(
        canvas: Canvas,
        doc: DrawingDocument,
        camera: Camera,
        applyBlend: (Paint, LayerBlend) -> Unit,
    ): Boolean = compositeToCanvas(canvas, doc, camera, applyBlend) { }

    private fun compositeSingleLayer(
        canvas: Canvas,
        layer: LayerData,
        isActive: Boolean,
        layerAlpha: Int,
        blend: LayerBlend,
        applyBlend: (Paint, LayerBlend) -> Unit,
        drawWetInProgress: (Canvas) -> Unit,
    ) {
        val set = layerCaches[layer.id]
        val hasWetMask = isActive && wetEraseActive && wetEraseLayerId == layer.id
        val useGroupSaveLayer = blend != LayerBlend.NORMAL || (layerAlpha < 255 && isActive)

        if (useGroupSaveLayer) {
            groupPaint.reset()
            applyBlend(groupPaint, blend)
            groupPaint.alpha = layerAlpha
            canvas.saveLayer(null, groupPaint)
            compositePaint.reset()
            compositePaint.isFilterBitmap = true
            compositePaint.isDither = true
            compositePaint.alpha = 255
        } else {
            compositePaint.reset()
            compositePaint.isFilterBitmap = true
            compositePaint.isDither = true
            compositePaint.alpha = layerAlpha
        }

        if (set != null && set.tiles.isNotEmpty()) {
            for ((key, dryTile) in set.tiles) {
                val tile = if (hasWetMask) wetEraseTiles[key] ?: dryTile else dryTile
                if (tile.isRecycled) continue
                val col = tileCol(key)
                val row = tileRow(key)
                tileMatrix.set(drawMatrix)
                tileMatrix.preTranslate((col * TILE_SIZE).toFloat(), (row * TILE_SIZE).toFloat())
                canvas.drawBitmap(tile, tileMatrix, compositePaint)
            }
        }
        if (isActive && !hasWetMask) {
            drawWetInProgress(canvas)
        }
        if (useGroupSaveLayer) {
            canvas.restore()
        }
    }

    /** Marks camera/geometry stale (retaining layer tile caches until next sync if unchanged). */
    fun invalidate() {
        cameraDirty = true
        cancelWetMaskErase()
    }

    /** Returns live cached tile byte count (diagnostics/tests). */
    fun estimatedTileBytes(): Long {
        var bytes = 0L
        for (set in layerCaches.values) {
            for (t in set.tiles.values) if (!t.isRecycled) bytes += t.allocationByteCount
        }
        for (t in wetEraseTiles.values) if (!t.isRecycled) bytes += t.allocationByteCount
        for (t in tilePool) if (!t.isRecycled) bytes += t.allocationByteCount
        return bytes
    }

    fun trimMemory(level: Int) {
        when (TrimPolicy.classify(level)) {
            TrimPolicy.Action.HARD -> release()
            TrimPolicy.Action.SOFT -> {
                cancelWetMaskErase()
                while (tilePool.isNotEmpty()) {
                    val bmp = tilePool.removeFirst()
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            TrimPolicy.Action.NONE -> Unit
        }
    }

    fun release() {
        cancelWetMaskErase()
        recycleAllLayerCaches()
        while (tilePool.isNotEmpty()) {
            val bmp = tilePool.removeFirst()
            if (!bmp.isRecycled) bmp.recycle()
        }
        bakedWidth = 0
        bakedHeight = 0
        bakedLevel = null
        bakedLevelId = -1L
        cameraDirty = true
    }

    private fun prewarmTilePool() {
        while (tilePool.size < PREWARM_POOL_TILES) {
            tilePool.addLast(Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888))
        }
    }

    private fun obtainTile(): Bitmap {
        while (tilePool.isNotEmpty()) {
            val pooled = tilePool.removeLast()
            if (!pooled.isRecycled && pooled.width == TILE_SIZE && pooled.height == TILE_SIZE) {
                return pooled
            }
        }
        return Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
    }

    private fun recycleTile(bmp: Bitmap) {
        if (bmp.isRecycled) return
        if (tilePool.size < MAX_POOLED_TILES && bmp.width == TILE_SIZE && bmp.height == TILE_SIZE) {
            bmp.eraseColor(Color.TRANSPARENT)
            tilePool.addLast(bmp)
        } else {
            bmp.recycle()
        }
    }

    private fun recycleTileMap(map: HashMap<Long, Bitmap>) {
        if (map.isEmpty()) return
        for (bmp in map.values) recycleTile(bmp)
        map.clear()
    }

    private fun recycleAllLayerCaches() {
        for (set in layerCaches.values) recycleTileMap(set.tiles)
        layerCaches.clear()
    }

    private fun clearWetEraseTiles() {
        if (wetEraseTiles.isEmpty()) return
        for (bmp in wetEraseTiles.values) recycleTile(bmp)
        wetEraseTiles.clear()
    }

    companion object {
        const val TILE_SIZE = 256
        const val MAX_POOLED_TILES = 32
        const val PREWARM_POOL_TILES = 8
        const val CRISP_MAX_RATIO = 1.35f
        const val CRISP_MIN_RATIO = 0.75f
        const val SETTLE_DEBOUNCE_MS = 140L

        fun tileCountForSpan(px: Int): Int = ((px + TILE_SIZE - 1) / TILE_SIZE).coerceAtLeast(1)

        fun tileKey(col: Int, row: Int): Long = (col.toLong() shl 32) or (row.toLong() and 0xFFFFFFFFL)

        fun tileCol(key: Long): Int = (key shr 32).toInt()

        fun tileRow(key: Long): Int = key.toInt()
    }
}
