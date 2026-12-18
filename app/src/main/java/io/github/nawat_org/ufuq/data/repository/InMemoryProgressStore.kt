package io.github.nawat_org.ufuq.data.repository

import io.github.nawat_org.ufuq.data.engine.YtDlpEvent
import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.exp
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Live progress, kept only in memory so Room isn't written twice a second (§6E). Byte updates are
 * published at most every [PUBLISH_INTERVAL_MS] per task; phase changes are published at once.
 */
@Singleton
class InMemoryProgressStore(private val now: () -> Long) {

    @Inject
    constructor() : this(System::currentTimeMillis)

    private val state = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<String, DownloadProgress>> = state.asStateFlow()

    private class Tracker(var latest: DownloadProgress, var lastPublished: Long, var lastSample: Long)

    private val trackers = HashMap<String, Tracker>()

    fun setPhase(taskId: String, phase: DownloadPhase) = synchronized(trackers) {
        val time = now()
        val kept = trackers[taskId]?.latest?.takeIf { phase.isDownloading() && it.phase == phase }
        val next = kept ?: DownloadProgress(phase)
        trackers[taskId] = Tracker(next, time, time)
        publish(taskId, next)
    }

    fun onEvent(taskId: String, event: YtDlpEvent) {
        when (event) {
            YtDlpEvent.Merging -> setPhase(taskId, DownloadPhase.MERGING)
            YtDlpEvent.PostProcessing -> setPhase(taskId, DownloadPhase.POST_PROCESSING)
            is YtDlpEvent.Progress -> onProgress(taskId, event)
        }
    }

    fun remove(taskId: String) = synchronized(trackers) {
        trackers.remove(taskId)
        state.update { it - taskId }
    }

    private fun onProgress(taskId: String, event: YtDlpEvent.Progress) = synchronized(trackers) {
        val time = now()
        val phase = when (event.stream) {
            YtDlpEvent.Stream.VIDEO -> DownloadPhase.DOWNLOADING_VIDEO
            YtDlpEvent.Stream.AUDIO -> DownloadPhase.DOWNLOADING_AUDIO
            else -> DownloadPhase.DOWNLOADING
        }
        val tracker = trackers[taskId]
        val previous = tracker?.latest?.takeIf { it.phase == phase }
        val speed = smooth(previous?.speedBytesPerSecond, event.speedBytesPerSecond, time - (tracker?.lastSample ?: time))
        val total = event.totalBytes
        val downloaded = event.downloadedBytes
        val eta = if (speed != null && speed > 0 && total != null && downloaded != null) {
            ((total - downloaded).coerceAtLeast(0) / speed).roundToLong()
        } else {
            event.etaSeconds
        }
        val next = DownloadProgress(phase, downloaded, total, speed, eta)
        val publishNow = tracker == null || previous == null || time - tracker.lastPublished >= PUBLISH_INTERVAL_MS
        trackers[taskId] = Tracker(next, if (publishNow) time else tracker.lastPublished, time)
        if (publishNow) publish(taskId, next)
    }

    private fun publish(taskId: String, progress: DownloadProgress) = state.update { it + (taskId to progress) }

    private fun DownloadPhase.isDownloading() =
        this == DownloadPhase.DOWNLOADING || this == DownloadPhase.DOWNLOADING_VIDEO || this == DownloadPhase.DOWNLOADING_AUDIO

    companion object {
        const val PUBLISH_INTERVAL_MS = 500L
        const val SPEED_WINDOW_MS = 2_000.0

        /** Exponential moving average whose weight depends on the time since the last sample. */
        fun smooth(previous: Double?, sample: Double?, elapsedMs: Long): Double? {
            if (sample == null) return previous
            if (previous == null || elapsedMs <= 0) return sample
            val weight = 1 - exp(-elapsedMs / SPEED_WINDOW_MS)
            return previous + weight * (sample - previous)
        }
    }
}
