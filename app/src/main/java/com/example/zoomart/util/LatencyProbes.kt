package com.example.zoomart.util

import android.os.Trace

/**
 * Guarded nanosecond & android.os.Trace instrumentation for diagnosing
 * inter-stroke, popover, and layer-switch main-thread bottlenecks on hardware.
 * Zero allocation and zero tracing overhead when [enabled] is false.
 */
object LatencyProbes {
    @Volatile
    var enabled: Boolean = false

    val actionUpTotalNs = ArrayList<Long>()
    val actionUpCommitModelNs = ArrayList<Long>()
    val actionUpBandCommitNs = ArrayList<Long>()
    val actionUpLimitsNs = ArrayList<Long>()
    val actionUpStateChangedNs = ArrayList<Long>()
    val journalLockWaitNs = ArrayList<Long>()
    val bandBakeNs = ArrayList<Long>()
    val popoverShowNs = ArrayList<Long>()
    val backdropSnapshotNs = ArrayList<Long>()
    val layerSwitchClickNs = ArrayList<Long>()
    val layersRefreshNs = ArrayList<Long>()
    val layerThumbDrawNs = ArrayList<Long>()

    @Synchronized
    fun reset() {
        actionUpTotalNs.clear()
        actionUpCommitModelNs.clear()
        actionUpBandCommitNs.clear()
        actionUpLimitsNs.clear()
        actionUpStateChangedNs.clear()
        journalLockWaitNs.clear()
        bandBakeNs.clear()
        popoverShowNs.clear()
        backdropSnapshotNs.clear()
        layerSwitchClickNs.clear()
        layersRefreshNs.clear()
        layerThumbDrawNs.clear()
    }

    @Synchronized
    fun record(bucket: ArrayList<Long>, elapsedNs: Long) {
        bucket.add(elapsedNs)
    }

    fun beginTrace(sectionName: String) {
        if (enabled) Trace.beginSection(sectionName)
    }

    fun endTrace() {
        if (enabled) Trace.endSection()
    }

    @Synchronized
    fun formatSummary(): String {
        fun fmt(name: String, samples: List<Long>): String {
            if (samples.isEmpty()) return "$name: n=0"
            val sorted = samples.sorted()
            val p50 = sorted[sorted.size / 2] / 1_000_000.0
            val p95 = sorted[(sorted.size * 0.95).toInt().coerceAtMost(sorted.lastIndex)] / 1_000_000.0
            val max = sorted.last() / 1_000_000.0
            val sum = sorted.sum() / 1_000_000.0
            return "$name: n=${sorted.size} p50=${"%.3f".format(p50)}ms p95=${"%.3f".format(p95)}ms max=${"%.3f".format(max)}ms sum=${"%.2f".format(sum)}ms"
        }
        return listOf(
            fmt("actionUpTotal", actionUpTotalNs),
            fmt("actionUpCommitModel", actionUpCommitModelNs),
            fmt("actionUpBandCommit", actionUpBandCommitNs),
            fmt("actionUpLimits", actionUpLimitsNs),
            fmt("actionUpStateChanged", actionUpStateChangedNs),
            fmt("journalLockWait", journalLockWaitNs),
            fmt("bandBake", bandBakeNs),
            fmt("popoverShow", popoverShowNs),
            fmt("backdropSnapshot", backdropSnapshotNs),
            fmt("layerSwitchClick", layerSwitchClickNs),
            fmt("layersRefresh", layersRefreshNs),
            fmt("layerThumbDraw", layerThumbDrawNs),
        ).joinToString("\n")
    }
}
