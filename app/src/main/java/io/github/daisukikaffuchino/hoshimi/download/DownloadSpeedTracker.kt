package io.github.daisukikaffuchino.hoshimi.download

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Computes smoothed per-task download throughput (bytes/sec) with EMA filtering
 * and throttled [StateFlow] emission for UI rendering.
 */
class DownloadSpeedTracker(
    private val minSampleIntervalMs: Long = DEFAULT_SAMPLE_INTERVAL_MS
) {
    private data class Sample(
        var lastBytes: Long,
        var lastTimestampMs: Long,
        var emaBytesPerSec: Long?
    )

    private val lock = Any()
    private val samples = HashMap<Long, Sample>()
    private val _speedsFlow = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val speedsFlow: StateFlow<Map<Long, Long>> = _speedsFlow.asStateFlow()

    fun recordProgress(
        taskId: Long,
        downloadedBytes: Long,
        @Suppress("UNUSED_PARAMETER") totalBytes: Long = -1L,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val safeBytes = downloadedBytes.coerceAtLeast(0L)
        val snapshotToEmit: Map<Long, Long>? = synchronized(lock) {
            val existing = samples[taskId]
            if (existing == null) {
                samples[taskId] = Sample(
                    lastBytes = safeBytes,
                    lastTimestampMs = nowMs,
                    emaBytesPerSec = null
                )
                return@synchronized null
            }

            // Reset baseline if the server restarted the single stream from byte 0.
            if (safeBytes < existing.lastBytes) {
                existing.lastBytes = safeBytes
                existing.lastTimestampMs = nowMs
                existing.emaBytesPerSec = null
                val next = HashMap(_speedsFlow.value)
                return@synchronized if (next.remove(taskId) != null) next else null
            }

            val elapsedMs = nowMs - existing.lastTimestampMs
            if (elapsedMs < minSampleIntervalMs) {
                return@synchronized null
            }

            val deltaBytes = safeBytes - existing.lastBytes
            val instantBps = if (elapsedMs > 0L) {
                ((deltaBytes.toDouble() * 1000.0) / elapsedMs.toDouble()).toLong().coerceAtLeast(0L)
            } else {
                0L
            }
            val smoothed = existing.emaBytesPerSec?.let { prev ->
                (prev * EMA_PREV_WEIGHT + instantBps * EMA_NEW_WEIGHT).toLong().coerceAtLeast(0L)
            } ?: instantBps

            existing.lastBytes = safeBytes
            existing.lastTimestampMs = nowMs
            existing.emaBytesPerSec = smoothed

            val next = HashMap(_speedsFlow.value)
            next[taskId] = smoothed
            next
        }
        if (snapshotToEmit != null) {
            _speedsFlow.value = snapshotToEmit
        }
    }

    fun clear(taskId: Long) {
        val next = synchronized(lock) {
            samples.remove(taskId)
            val current = _speedsFlow.value
            if (current.containsKey(taskId)) {
                HashMap(current).apply { remove(taskId) }
            } else {
                null
            }
        }
        if (next != null) {
            _speedsFlow.value = next
        }
    }

    fun clearAll() {
        val hadEntries = synchronized(lock) {
            samples.clear()
            _speedsFlow.value.isNotEmpty()
        }
        if (hadEntries) {
            _speedsFlow.value = emptyMap()
        }
    }

    companion object {
        const val DEFAULT_SAMPLE_INTERVAL_MS = 400L
        private const val EMA_PREV_WEIGHT = 0.6
        private const val EMA_NEW_WEIGHT = 0.4

        fun computeProgressPermille(downloaded: Long, total: Long): Int {
            if (total <= 0L) return 0
            val clamped = downloaded.coerceIn(0L, total)
            return ((clamped.toDouble() * 1000.0) / total.toDouble()).toInt().coerceIn(0, 1000)
        }

        fun formatEtaSeconds(remainingBytes: Long, bytesPerSec: Long): Long? {
            if (remainingBytes <= 0L || bytesPerSec <= 0L) return null
            return (remainingBytes + bytesPerSec - 1L) / bytesPerSec
        }

        fun formatEtaLabel(seconds: Long): String {
            val s = seconds.coerceAtLeast(0L)
            return when {
                s < 60L -> "${s}秒"
                s < 3600L -> {
                    val m = s / 60L
                    val rem = s % 60L
                    "${m}分${rem.toString().padStart(2, '0')}秒"
                }
                s < 86400L -> {
                    val h = s / 3600L
                    val m = (s % 3600L) / 60L
                    "${h}小时${m}分"
                }
                else -> ">24小时"
            }
        }
    }
}
