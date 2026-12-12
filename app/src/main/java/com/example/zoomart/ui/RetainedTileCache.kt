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
    /** Upper bound the primary budget may grow to so a full visible grid always fits. */
    val hardMaxBytes: Int = defaultHardMaxBytes(),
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

    data class StatsSnapshot(
        val hits: Long,
        val misses: Long,
        val invalidations: Long,
        val evictions: Long,
        val fallbackHits: Long,
        val warmupRenders: Long,
        val cancelledJobs: Long,
    )

    private data class InFlightKey(
        val key: TileKey,
        val epoch: Long,
    )

    private class InFlightEntry(
        @Volatile var priority: Int,
        val callbacks: MutableList<() -> Unit>,
    ) {
        /** Set once the job observed cancellation; a latched-cancelled entry must not absorb new requests. */
        @Volatile var cancelled: Boolean = false

        /** The queued runnable, so a queued warmup can be re-ordered when promoted to visible priority. */
        var task: TileTask? = null
    }

    private val lock = Any()
    private val idleMonitor = Object()
    private val digestEpoch = AtomicLong(0L)
    private val pendingJobs = AtomicInteger(0)
    private val seqGen = AtomicLong(0L)
    private val inFlight = HashMap<InFlightKey, InFlightEntry>()

    @Volatile
    private var activeLevelId: Long = Long.MIN_VALUE

    @Volatile
    private var activeScaleBucket: Int = Int.MIN_VALUE

    private val fallbackMaxBytes = minOf(maxBytes / 4, 4 * 1024 * 1024).coerceAtLeast(1)
    private val basePrimaryMaxBytes: Int = (maxBytes - fallbackMaxBytes).coerceAtLeast(1)
    private val hardPrimaryMaxBytes: Int = (maxOf(hardMaxBytes, maxBytes) - fallbackMaxBytes).coerceAtLeast(basePrimaryMaxBytes)

    @Volatile
    private var growthBlockStartNanos: Long = 0L

    @Volatile
    private var growthBlocked: Boolean = false

    /** Current primary (visible/warm tile) budget; grows on demand up to the hard cap. */
    val primaryMaxBytes: Int
        get() = cache.maxSize()

    private val cache = object : LruCache<TileKey, Bitmap>(basePrimaryMaxBytes) {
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

    private var workQueue = PriorityBlockingQueue<Runnable>(32)
    private var workerExecutor: ThreadPoolExecutor? = null

    private fun getOrCreateExecutorLocked(): ThreadPoolExecutor {
        val existing = workerExecutor
        if (existing != null && !existing.isShutdown) return existing
        val queue = workQueue
        val factory = ThreadFactory { runnable ->
            Thread(runnable, "ZoomArt-TileWorker").apply {
                isDaemon = true
                priority = (Thread.NORM_PRIORITY - 1).coerceAtLeast(Thread.MIN_PRIORITY)
            }
        }
        return ThreadPoolExecutor(1, 1, 15L, TimeUnit.SECONDS, queue, factory).apply {
            allowCoreThreadTimeOut(true)
            workerExecutor = this
        }
    }

    private class TileTask(
        @Volatile var priority: Int,
        @Volatile var distanceScore: Int,
        val seq: Long,
        val key: TileKey,
        val epoch: Long,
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

    fun statsSnapshot(): StatsSnapshot = synchronized(lock) {
        StatsSnapshot(
            hits = hits,
            misses = misses,
            invalidations = invalidations,
            evictions = evictions,
            fallbackHits = fallbackHits,
            warmupRenders = warmupRenders,
            cancelledJobs = cancelledJobs,
        )
    }

    fun updateActiveBucket(levelId: Long, scaleBucket: Int) {
        activeLevelId = levelId
        activeScaleBucket = scaleBucket
    }

    /** Invalidates cached tiles if [digest] changed since the last frame. */
    fun syncDigest(digest: Long) {
        val drained = ArrayList<Runnable>()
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
                workQueue.drainTo(drained)
                for (r in drained) {
                    if (r is TileTask) {
                        inFlight.remove(InFlightKey(r.key, r.epoch))
                    }
                    cancelledJobs++
                }
                sceneDigest = digest
            }
        }
        if (drained.isNotEmpty()) {
            // Never clamp with set(0): a concurrent enqueue may have incremented the counter and
            // overwriting it would report idle while that job is still queued.
            val remaining = pendingJobs.addAndGet(-drained.size)
            if (remaining <= 0) {
                synchronized(idleMonitor) {
                    idleMonitor.notifyAll()
                }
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

    /** Single-target convenience wrapper around [findFallbackPatchesFor]. */
    fun findFallbackPatches(target: TileKey): List<FallbackPatch> =
        findFallbackPatchesFor(listOf(target))[0]

    private class FallbackEntry(
        val key: TileKey,
        val bitmap: Bitmap,
        val minX: Double,
        val maxX: Double,
        val minY: Double,
        val maxY: Double,
    )

    /** Precomputes world-space bounds once per snapshot entry (instead of once per entry per target tile). */
    private fun buildFallbackEntries(snapshot: Map<TileKey, Bitmap>): List<FallbackEntry> {
        if (snapshot.isEmpty()) return emptyList()
        val out = ArrayList<FallbackEntry>(snapshot.size)
        for ((k, bmp) in snapshot) {
            val worldSize = TILE_SIZE.toDouble() / 2.0.pow(k.scaleBucket / 2.0)
            if (!worldSize.isFinite() || worldSize <= 0.0) continue
            out.add(
                FallbackEntry(
                    k, bmp,
                    k.tileX * worldSize, (k.tileX + 1) * worldSize,
                    k.tileY * worldSize, (k.tileY + 1) * worldSize,
                ),
            )
        }
        return out
    }

    private fun collectBest(
        entries: List<FallbackEntry>,
        target: TileKey,
        allowSameBucket: Boolean,
    ): List<FallbackPatch> {
        val targetWorldSize = TILE_SIZE.toDouble() / 2.0.pow(target.scaleBucket / 2.0)
        if (!targetWorldSize.isFinite() || targetWorldSize <= 0.0) return emptyList()
        val tMinX = target.tileX * targetWorldSize
        val tMaxX = (target.tileX + 1) * targetWorldSize
        val tMinY = target.tileY * targetWorldSize
        val tMaxY = (target.tileY + 1) * targetWorldSize
        fun matches(e: FallbackEntry): Boolean {
            val k = e.key
            if (k.levelId != target.levelId) return false
            if (!allowSameBucket && k.scaleBucket == target.scaleBucket) return false
            if (abs(k.scaleBucket - target.scaleBucket) > MAX_FALLBACK_BUCKET_DISTANCE) return false
            return e.maxX > tMinX && e.minX < tMaxX && e.maxY > tMinY && e.minY < tMaxY
        }
        // Prefer the nearest bucket; ties go to the lower bucket index.
        var found = false
        var bestBucket = 0
        var bestDist = Int.MAX_VALUE
        for (e in entries) {
            if (!matches(e)) continue
            val b = e.key.scaleBucket
            val d = abs(b - target.scaleBucket)
            if (!found || d < bestDist || (d == bestDist && b < bestBucket)) {
                found = true
                bestBucket = b
                bestDist = d
            }
        }
        if (!found) return emptyList()
        val out = ArrayList<FallbackPatch>(4)
        for (e in entries) {
            if (e.key.scaleBucket == bestBucket && matches(e)) out.add(FallbackPatch(e.key, e.bitmap))
        }
        return out
    }

    /**
     * Resolves fallback patches for every visible-but-missing tile with ONE lock acquisition and ONE
     * cache snapshot per frame. Searches existing cached buckets (then previous-digest fallback tiles)
     * for overlapping tiles in the same level to composite immediately across zoom transitions.
     * The result list is index-aligned with [targets].
     */
    fun findFallbackPatchesFor(targets: List<TileKey>): List<List<FallbackPatch>> {
        if (targets.isEmpty()) return emptyList()
        synchronized(lock) {
            val live = buildFallbackEntries(cache.snapshot())
            var previous: List<FallbackEntry>? = null
            val results = ArrayList<List<FallbackPatch>>(targets.size)
            for (target in targets) {
                val fromLive = collectBest(live, target, allowSameBucket = false)
                val result = if (fromLive.isNotEmpty()) {
                    fromLive
                } else {
                    val prev = previous ?: buildFallbackEntries(previousDigestFallback.snapshot()).also { previous = it }
                    collectBest(prev, target, allowSameBucket = true)
                }
                if (result.isNotEmpty()) fallbackHits++
                results.add(result)
            }
            return results
        }
    }

    /**
     * Enqueues a tile for asynchronous off-thread rasterization unless it is already cached
     * or in flight in the current generation. Cancels cleanly if the digest or active zoom bucket moves past it.
     */
    fun enqueueRender(
        key: TileKey,
        priority: Int = PRIORITY_VISIBLE,
        distanceScore: Int = 0,
        onReady: (() -> Unit)? = null,
        render: (Canvas, isCancelled: () -> Boolean) -> Unit,
    ): Boolean {
        val jobEpoch: Long
        val flightKey: InFlightKey
        val entry: InFlightEntry
        val task: TileTask
        synchronized(lock) {
            if (cache.get(key) != null) return false
            jobEpoch = digestEpoch.get()
            flightKey = InFlightKey(key, jobEpoch)
            var existing = inFlight[flightKey]
            if (existing != null && existing.cancelled) {
                // A job that already latched cancellation publishes nothing; never let it absorb a fresh
                // request (bucket A -> B -> A would otherwise leave the tile blank until another repaint).
                inFlight.remove(flightKey, existing)
                existing = null
            }
            if (existing != null) {
                val upgraded = priority < existing.priority
                if (upgraded) {
                    existing.priority = priority
                    // PriorityBlockingQueue does not re-sift mutated elements: remove, update, re-insert.
                    val queued = existing.task
                    if (queued != null && workQueue.remove(queued)) {
                        queued.priority = priority
                        queued.distanceScore = minOf(queued.distanceScore, distanceScore)
                        workQueue.offer(queued)
                        workerExecutor?.takeIf { !it.isShutdown }?.prestartCoreThread()
                    }
                }
                if (onReady != null && (upgraded || existing.callbacks.isEmpty())) {
                    existing.callbacks.add(onReady)
                }
                return false
            }
            val callbacks = ArrayList<() -> Unit>(2)
            if (onReady != null) callbacks.add(onReady)
            entry = InFlightEntry(priority, callbacks)
            inFlight[flightKey] = entry
            if (activeLevelId == Long.MIN_VALUE) {
                activeLevelId = key.levelId
                activeScaleBucket = key.scaleBucket
            }
            task = TileTask(
                priority = priority,
                distanceScore = distanceScore,
                seq = seqGen.getAndIncrement(),
                key = key,
                epoch = jobEpoch,
            ) {
                var observedCancel = false
                fun isBucketAndEpochValid(): Boolean {
                    if (digestEpoch.get() != jobEpoch) return false
                    val actLvl = activeLevelId
                    val actBucket = activeScaleBucket
                    if (actLvl == Long.MIN_VALUE) return true
                    if (key.levelId != actLvl) return false
                    val effectivePriority = entry.priority
                    return if (effectivePriority == PRIORITY_VISIBLE) {
                        key.scaleBucket == actBucket
                    } else {
                        abs(key.scaleBucket - actBucket) <= 1
                    }
                }
                fun isCancelledNow(): Boolean {
                    if (observedCancel) return true
                    if (!isBucketAndEpochValid()) {
                        observedCancel = true
                        entry.cancelled = true
                        return true
                    }
                    return false
                }

                var bmpToRecycle: Bitmap? = null
                var callbacksToRun: List<() -> Unit> = emptyList()
                try {
                    if (isCancelledNow()) {
                        synchronized(lock) {
                            cancelledJobs++
                            inFlight.remove(flightKey, entry)
                        }
                        return@TileTask
                    }
                    val bmp = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
                    val tileCanvas = Canvas(bmp)
                    tileCanvas.drawColor(Color.WHITE)
                    render(tileCanvas) { isCancelledNow() }
                    synchronized(lock) {
                        inFlight.remove(flightKey, entry)
                        if (isCancelledNow()) {
                            cancelledJobs++
                            bmpToRecycle = bmp
                        } else if (cache.get(key) == null) {
                            misses++
                            if (entry.priority == PRIORITY_WARMUP) warmupRenders++
                            cache.put(key, bmp)
                            callbacksToRun = entry.callbacks.toList()
                        } else {
                            hits++
                            bmpToRecycle = bmp
                            callbacksToRun = entry.callbacks.toList()
                        }
                    }
                } catch (_: Throwable) {
                    synchronized(lock) {
                        cancelledJobs++
                        inFlight.remove(flightKey, entry)
                    }
                } finally {
                    synchronized(lock) { inFlight.remove(flightKey, entry) }
                    bmpToRecycle?.recycle()
                    try {
                        for (cb in callbacksToRun) cb()
                    } finally {
                        if (pendingJobs.decrementAndGet() <= 0) {
                            synchronized(idleMonitor) {
                                idleMonitor.notifyAll()
                            }
                        }
                    }
                }
            }
            entry.task = task
            pendingJobs.incrementAndGet()
            try {
                getOrCreateExecutorLocked().execute(task)
            } catch (_: RejectedExecutionException) {
                inFlight.remove(flightKey, entry)
                cancelledJobs++
                if (pendingJobs.decrementAndGet() <= 0) {
                    synchronized(idleMonitor) {
                        idleMonitor.notifyAll()
                    }
                }
                return false
            }
        }
        return true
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
        val drained = ArrayList<Runnable>()
        synchronized(lock) {
            digestEpoch.incrementAndGet()
            workQueue.drainTo(drained)
            for (r in drained) {
                if (r is TileTask) inFlight.remove(InFlightKey(r.key, r.epoch))
                cancelledJobs++
            }
        }
        if (drained.isNotEmpty()) {
            // Never clamp with set(0): a concurrent enqueue may have incremented the counter and
            // overwriting it would report idle while that job is still queued.
            val remaining = pendingJobs.addAndGet(-drained.size)
            if (remaining <= 0) {
                synchronized(idleMonitor) {
                    idleMonitor.notifyAll()
                }
            }
        }
    }

    /** Drains queued jobs and shuts down the worker executor cleanly; recreates on next enqueue. */
    fun shutdown() {
        cancelPending()
        val oldExecutor: ThreadPoolExecutor?
        synchronized(lock) {
            oldExecutor = workerExecutor
            workerExecutor = null
            workQueue = PriorityBlockingQueue(32)
        }
        oldExecutor?.shutdown()
    }

    /**
     * Drops or trims retained bitmaps in response to OS memory trim levels.
     *
     * Handles Android 14+/16 process-lifecycle levels (`UI_HIDDEN`, `BACKGROUND`, `MODERATE`,
     * `COMPLETE`) and the legacy foreground `RUNNING_*` levels still delivered on Android 9.
     */
    fun trimMemory(level: Int) {
        when (TrimPolicy.classify(level)) {
            TrimPolicy.Action.HARD -> {
                cancelPending()
                clear()
                synchronized(lock) {
                    cache.resize(basePrimaryMaxBytes)
                    growthBlockStartNanos = System.nanoTime()
                    growthBlocked = true
                }
            }
            TrimPolicy.Action.SOFT -> {
                synchronized(lock) {
                    previousDigestFallback.evictAll()
                    cache.resize(basePrimaryMaxBytes)
                    cache.trimToSize((basePrimaryMaxBytes / 2).coerceAtLeast(1))
                    growthBlockStartNanos = System.nanoTime()
                    growthBlocked = true
                }
            }
            TrimPolicy.Action.NONE -> Unit
        }
    }

    /**
     * Grows the primary tile budget so a complete visible grid of [requiredVisibleBytes] fits with
     * headroom for stale fallbacks and warm-up, bounded by [hardMaxBytes]. Returns false when the
     * grid cannot safely fit (caller must draw directly) — the old silent-bypass condition.
     */
    fun ensureVisibleCapacity(requiredVisibleBytes: Long): Boolean {
        synchronized(lock) {
            val limit = if (growthBlocked && System.nanoTime() - growthBlockStartNanos < GROWTH_BLOCK_NANOS) {
                basePrimaryMaxBytes.toLong()
            } else {
                hardPrimaryMaxBytes.toLong()
            }
            if (requiredVisibleBytes > limit) return false
            val headroom = (requiredVisibleBytes / 4).coerceAtLeast(2L * TILE_BYTES)
            val target = (requiredVisibleBytes + headroom).coerceIn(basePrimaryMaxBytes.toLong(), limit)
            if (target > cache.maxSize()) cache.resize(target.toInt())
            return true
        }
    }

    /**
     * Fetches a tile for [key] or renders it synchronously into a fresh 512x512
     * white-backed bitmap via [render]. Used by deterministic exporters and tools.
     */
    fun getOrRender(key: TileKey, render: (Canvas) -> Unit): Bitmap {
        val startEpoch: Long
        synchronized(lock) {
            cache.get(key)?.let { cached ->
                hits++
                return cached
            }
            startEpoch = digestEpoch.get()
        }
        val bmp = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val tileCanvas = Canvas(bmp)
        tileCanvas.drawColor(Color.WHITE)
        render(tileCanvas)
        synchronized(lock) {
            cache.get(key)?.let { existing ->
                hits++
                bmp.recycle()
                return existing
            }
            misses++
            if (digestEpoch.get() == startEpoch) {
                cache.put(key, bmp)
            }
        }
        return bmp
    }

    fun clear() {
        synchronized(lock) {
            cache.evictAll()
            previousDigestFallback.evictAll()
            val newEpoch = digestEpoch.incrementAndGet()
            val it = inFlight.entries.iterator()
            while (it.hasNext()) {
                if (it.next().key.epoch < newEpoch) it.remove()
            }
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
        const val TILE_BYTES = TILE_SIZE * TILE_SIZE * 4
        const val PRIORITY_VISIBLE = 0
        const val PRIORITY_WARMUP = 1
        private const val MAX_FALLBACK_BUCKET_DISTANCE = 4
        private const val GROWTH_BLOCK_NANOS = 8_000_000_000L

        /** Largest visible grid the compositor will retain; covers 1440x2960 portrait and 2560x1600 tablets. */
        const val MAX_VISIBLE_TILES = 48

        /**
         * Hard ceiling for the grown primary + fallback budget. Bitmaps live in native memory on API 26+
         * (Android 9 Note 8 included), so a quarter of the app heap limit, clamped to 32..64 MiB, leaves
         * room for a full 48-tile grid on 256 MiB-class heaps while staying safe on tight ones.
         */
        fun defaultHardMaxBytes(): Int {
            val maxMem = Runtime.getRuntime().maxMemory()
            if (maxMem <= 0L) return 32 * 1024 * 1024
            return (maxMem / 4L).coerceIn(32L * 1024L * 1024L, 64L * 1024L * 1024L).toInt()
        }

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
