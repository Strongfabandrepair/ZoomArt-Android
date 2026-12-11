package com.example.zoomart.ui

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.LruCache
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.pow

/**
 * Memory-bounded LRU cache of 512x512 ARGB_8888 retained scene tiles.
 *
 * Dense scenes rasterize once per quantized zoom bucket and pan across cached
 * tiles. Interactive frames composite stale / adjacent-bucket fallback tiles
 * immediately while fresh tiles rasterize asynchronously off the UI thread.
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

    data class FallbackPatch(
        val key: TileKey,
        val bitmap: Bitmap,
    )

    var hits: Long = 0L
        private set

    var misses: Long = 0L
        private set

    var invalidations: Long = 0L
        private set

    var evictions: Long = 0L
        private set

    var fallbackHits: Long = 0L
        private set

    var warmupRenders: Long = 0L
        private set

    var cancelledJobs: Long = 0L
        private set

    var sceneDigest: Long = Long.MIN_VALUE
        private set

    private val lock = Any()
    private val idleMonitor = Object()
    private val digestEpoch = AtomicLong(0L)
    private val pendingJobs = AtomicInteger(0)
    private val seqGen = AtomicLong(0L)
    private val inFlightKeys = HashSet<TileKey>()

    @Volatile
    private var activeLevelId: Long = Long.MIN_VALUE

    @Volatile
    private var activeScaleBucket: Int = Int.MIN_VALUE

    private val fallbackMaxBytes = minOf(maxBytes / 4, 4 * 1024 * 1024).coerceAtLeast(1)
    private val primaryMaxBytes = (maxBytes - fallbackMaxBytes).coerceAtLeast(1)

    private val cache = object : LruCache<TileKey, Bitmap>(primaryMaxBytes) {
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

    private val previousDigestFallback = object : LruCache<TileKey, Bitmap>(fallbackMaxBytes) {
        override fun sizeOf(key: TileKey, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    private val workQueue = PriorityBlockingQueue<Runnable>(32)
    private val workerExecutor: ThreadPoolExecutor by lazy {
        val factory = ThreadFactory { runnable ->
            Thread(runnable, "ZoomArt-TileWorker").apply {
                isDaemon = true
                priority = (Thread.NORM_PRIORITY - 1).coerceAtLeast(Thread.MIN_PRIORITY)
            }
        }
        ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, workQueue, factory)
    }

    private class TileTask(
        val priority: Int,
        val distanceScore: Int,
        val seq: Long,
        val key: TileKey,
        private val job: () -> Unit,
    ) : Runnable, Comparable<TileTask> {
        override fun compareTo(other: TileTask): Int {
            if (priority != other.priority) return priority.compareTo(other.priority)
            if (distanceScore != other.distanceScore) return distanceScore.compareTo(other.distanceScore)
            return seq.compareTo(other.seq)
        }

        override fun run() {
            job()
        }
    }

    fun currentBytes(): Int = synchronized(lock) { cache.size() + previousDigestFallback.size() }

    fun size(): Int = synchronized(lock) { cache.snapshot().size }

    fun pendingJobCount(): Int = pendingJobs.get().coerceAtLeast(0)

    fun updateActiveBucket(levelId: Long, scaleBucket: Int) {
        activeLevelId = levelId
        activeScaleBucket = scaleBucket
    }

    /** Invalidates cached tiles if [digest] changed since the last frame. */
    fun syncDigest(digest: Long) {
        synchronized(lock) {
            if (sceneDigest != digest) {
                val snap = cache.snapshot()
                if (snap.isNotEmpty()) {
                    // Snapshot up to 4 MRU tiles for crisp non-blank fallback while re-tiling.
                    val recent = snap.entries.toList().takeLast(4)
                    for ((k, bmp) in recent) {
                        previousDigestFallback.put(k, bmp)
                    }
                    cache.evictAll()
                    invalidations++
                }
                digestEpoch.incrementAndGet()
                sceneDigest = digest
            }
        }
    }

    /** Non-blocking tile lookup for interactive UI frames. */
    fun getCached(key: TileKey): Bitmap? {
        synchronized(lock) {
            cache.get(key)?.let { cached ->
                hits++
                return cached
            }
        }
        return null
    }

    /**
     * Searches existing cached buckets (then previous-digest fallback tiles) for
     * overlapping tiles in the same level to composite immediately across zoom transitions.
     */
    fun findFallbackPatches(target: TileKey): List<FallbackPatch> {
        val targetWorldSize = TILE_SIZE.toDouble() / 2.0.pow(target.scaleBucket / 2.0)
        if (!targetWorldSize.isFinite() || targetWorldSize <= 0.0) return emptyList()
        val tMinX = target.tileX * targetWorldSize
        val tMaxX = (target.tileX + 1) * targetWorldSize
        val tMinY = target.tileY * targetWorldSize
        val tMaxY = (target.tileY + 1) * targetWorldSize

        fun collectBest(snapshot: Map<TileKey, Bitmap>, allowSameBucket: Boolean): List<FallbackPatch> {
            val byBucket = HashMap<Int, ArrayList<FallbackPatch>>()
            for ((k, bmp) in snapshot) {
                if (k.levelId != target.levelId) continue
                if (!allowSameBucket && k.scaleBucket == target.scaleBucket) continue
                val dist = abs(k.scaleBucket - target.scaleBucket)
                if (dist > MAX_FALLBACK_BUCKET_DISTANCE) continue
                val cWorldSize = TILE_SIZE.toDouble() / 2.0.pow(k.scaleBucket / 2.0)
                if (!cWorldSize.isFinite() || cWorldSize <= 0.0) continue
                val cMinX = k.tileX * cWorldSize
                val cMaxX = (k.tileX + 1) * cWorldSize
                val cMinY = k.tileY * cWorldSize
                val cMaxY = (k.tileY + 1) * cWorldSize
                if (cMaxX > tMinX && cMinX < tMaxX && cMaxY > tMinY && cMinY < tMaxY) {
                    byBucket.getOrPut(k.scaleBucket) { ArrayList() }.add(FallbackPatch(k, bmp))
                }
            }
            if (byBucket.isEmpty()) return emptyList()
            val bestBucket = byBucket.keys.minWith { a, b ->
                val da = abs(a - target.scaleBucket)
                val db = abs(b - target.scaleBucket)
                if (da != db) da.compareTo(db) else a.compareTo(b)
            }
            return byBucket[bestBucket].orEmpty()
        }

        synchronized(lock) {
            val fromLive = collectBest(cache.snapshot(), allowSameBucket = false)
            val result = if (fromLive.isNotEmpty()) {
                fromLive
            } else {
                collectBest(previousDigestFallback.snapshot(), allowSameBucket = true)
            }
            if (result.isNotEmpty()) {
                fallbackHits++
            }
            return result
        }
    }

    /**
     * Enqueues a tile for asynchronous off-thread rasterization unless it is already cached
     * or in flight. Cancels cleanly if the digest or active zoom bucket moves past it.
     */
    fun enqueueRender(
        key: TileKey,
        priority: Int = PRIORITY_VISIBLE,
        distanceScore: Int = 0,
        onReady: () -> Unit = {},
        render: (Canvas, isCancelled: () -> Boolean) -> Unit,
    ): Boolean {
        val jobEpoch: Long
        synchronized(lock) {
            if (cache.get(key) != null) return false
            if (!inFlightKeys.add(key)) return false
            jobEpoch = digestEpoch.get()
            if (activeLevelId == Long.MIN_VALUE) {
                activeLevelId = key.levelId
                activeScaleBucket = key.scaleBucket
            }
        }
        pendingJobs.incrementAndGet()
        val task = TileTask(
            priority = priority,
            distanceScore = distanceScore,
            seq = seqGen.getAndIncrement(),
            key = key,
        ) {
            fun isStillValid(): Boolean {
                if (digestEpoch.get() != jobEpoch) return false
                val actLvl = activeLevelId
                val actBucket = activeScaleBucket
                if (actLvl == Long.MIN_VALUE) return true
                if (key.levelId != actLvl) return false
                return if (priority == PRIORITY_VISIBLE) {
                    key.scaleBucket == actBucket
                } else {
                    abs(key.scaleBucket - actBucket) <= 1
                }
            }

            var stored = false
            var decremented = false
            try {
                if (!isStillValid()) {
                    synchronized(lock) {
                        cancelledJobs++
                        inFlightKeys.remove(key)
                    }
                    return@TileTask
                }
                val bmp = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
                val tileCanvas = Canvas(bmp)
                tileCanvas.drawColor(Color.WHITE)
                render(tileCanvas) { !isStillValid() }
                if (!isStillValid()) {
                    synchronized(lock) {
                        cancelledJobs++
                        inFlightKeys.remove(key)
                    }
                    bmp.recycle()
                    return@TileTask
                }
                synchronized(lock) {
                    inFlightKeys.remove(key)
                    if (cache.get(key) == null) {
                        misses++
                        if (priority == PRIORITY_WARMUP) warmupRenders++
                        cache.put(key, bmp)
                        stored = true
                    } else {
                        hits++
                    }
                }
            } catch (_: Throwable) {
                synchronized(lock) {
                    cancelledJobs++
                    inFlightKeys.remove(key)
                }
            } finally {
                synchronized(lock) { inFlightKeys.remove(key) }
                if (pendingJobs.decrementAndGet() <= 0) {
                    synchronized(idleMonitor) {
                        idleMonitor.notifyAll()
                    }
                }
                decremented = true
            }
            if (stored && decremented) {
                onReady()
            }
        }
        try {
            workerExecutor.execute(task)
            return true
        } catch (_: RejectedExecutionException) {
            synchronized(lock) {
                inFlightKeys.remove(key)
                cancelledJobs++
            }
            if (pendingJobs.decrementAndGet() <= 0) {
                synchronized(idleMonitor) {
                    idleMonitor.notifyAll()
                }
            }
            return false
        }
    }

    /** Blocks up to [timeoutMs] until all pending async tile jobs drain (used in tests). */
    fun awaitIdle(timeoutMs: Long = 5000L): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(1L))
        synchronized(idleMonitor) {
            while (pendingJobs.get() > 0) {
                val remNs = deadline - System.nanoTime()
                if (remNs <= 0L) return false
                idleMonitor.wait((remNs / 1_000_000L).coerceAtLeast(1L))
            }
            return true
        }
    }

    /** Marks queued jobs obsolete and drains pending work safely. */
    fun cancelPending() {
        digestEpoch.incrementAndGet()
        val drained = ArrayList<Runnable>()
        workQueue.drainTo(drained)
        if (drained.isNotEmpty()) {
            synchronized(lock) {
                for (r in drained) {
                    if (r is TileTask) inFlightKeys.remove(r.key)
                    cancelledJobs++
                }
            }
            val remaining = pendingJobs.addAndGet(-drained.size)
            if (remaining <= 0) {
                pendingJobs.set(0)
                synchronized(idleMonitor) {
                    idleMonitor.notifyAll()
                }
            }
        }
    }

    /** Drops or trims retained bitmaps in response to OS memory trim levels. */
    fun trimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                cancelPending()
                clear()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                synchronized(lock) {
                    previousDigestFallback.evictAll()
                    cache.trimToSize((primaryMaxBytes / 2).coerceAtLeast(1))
                }
            }
        }
    }

    /**
     * Fetches a tile for [key] or renders it synchronously into a fresh 512x512
     * white-backed bitmap via [render]. Used by deterministic exporters and tools.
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
            previousDigestFallback.evictAll()
            inFlightKeys.clear()
            digestEpoch.incrementAndGet()
            sceneDigest = Long.MIN_VALUE
        }
    }

    fun resetStats() {
        synchronized(lock) {
            hits = 0L
            misses = 0L
            invalidations = 0L
            evictions = 0L
            fallbackHits = 0L
            warmupRenders = 0L
            cancelledJobs = 0L
        }
    }

    companion object {
        const val TILE_SIZE = 512
        const val PRIORITY_VISIBLE = 0
        const val PRIORITY_WARMUP = 1
        private const val MAX_FALLBACK_BUCKET_DISTANCE = 4

        fun defaultMaxBytes(): Int {
            val maxMem = Runtime.getRuntime().maxMemory()
            if (maxMem <= 0L) return 16 * 1024 * 1024
            val memMb = maxMem / (1024L * 1024L)
            val maxCap = if (memMb <= 256L) 14L * 1024L * 1024L else 24L * 1024L * 1024L
            val budget = maxMem / 12L
            return budget.coerceIn(8L * 1024L * 1024L, maxCap).toInt()
        }
    }
}
