package com.example.zoomart.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.LruCache

/**
 * Memory-bounded LRU cache of 512x512 ARGB_8888 retained scene tiles.
 *
 * Dense scenes (hundreds or thousands of committed strokes) rasterize once per
 * quantized zoom bucket and pan across cached tiles without replaying the vector
 * stroke pipeline on every frame.
 */
class RetainedTileCache(
    val maxBytes: Int = defaultMaxBytes(),
) {

    data class TileKey(
        val levelId: Long,
        val scaleBucket: Int,
        val tileX: Int,
        val tileY: Int,
    )

    var hits: Long = 0L
        private set

    var misses: Long = 0L
        private set

    var invalidations: Long = 0L
        private set

    var evictions: Long = 0L
        private set

    var sceneDigest: Long = Long.MIN_VALUE
        private set

    private val lock = Any()

    private val cache = object : LruCache<TileKey, Bitmap>(maxBytes.coerceAtLeast(1)) {
        override fun sizeOf(key: TileKey, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)

        override fun entryRemoved(
            evicted: Boolean,
            key: TileKey,
            oldValue: Bitmap,
            newValue: Bitmap?,
        ) {
            if (evicted) evictions++
            // Do not recycle here: Canvas draw calls on the UI thread may still hold a frame reference.
        }
    }

    fun currentBytes(): Int = synchronized(lock) { cache.size() }

    fun size(): Int = synchronized(lock) { cache.snapshot().size }

    /** Invalidates cached tiles if [digest] changed since the last frame. */
    fun syncDigest(digest: Long) {
        synchronized(lock) {
            if (sceneDigest != digest) {
                if (cache.snapshot().isNotEmpty()) {
                    cache.evictAll()
                    invalidations++
                }
                sceneDigest = digest
            }
        }
    }

    /**
     * Fetches a tile for [key] or renders it into a fresh 512x512 white-backed
     * bitmap via [render].
     */
    fun getOrRender(key: TileKey, render: (Canvas) -> Unit): Bitmap {
        synchronized(lock) {
            cache.get(key)?.let { cached ->
                hits++
                return cached
            }
        }
        val bmp = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val tileCanvas = Canvas(bmp)
        tileCanvas.drawColor(Color.WHITE)
        render(tileCanvas)
        synchronized(lock) {
            cache.get(key)?.let { existing ->
                hits++
                return existing
            }
            misses++
            cache.put(key, bmp)
        }
        return bmp
    }

    fun clear() {
        synchronized(lock) {
            cache.evictAll()
            sceneDigest = Long.MIN_VALUE
        }
    }

    fun resetStats() {
        synchronized(lock) {
            hits = 0L
            misses = 0L
            invalidations = 0L
            evictions = 0L
        }
    }

    companion object {
        const val TILE_SIZE = 512

        fun defaultMaxBytes(): Int {
            val maxMem = Runtime.getRuntime().maxMemory()
            val budget = if (maxMem > 0L) (maxMem / 12L) else 16L * 1024L * 1024L
            return budget.coerceIn(8L * 1024L * 1024L, 24L * 1024L * 1024L).toInt()
        }
    }
}
