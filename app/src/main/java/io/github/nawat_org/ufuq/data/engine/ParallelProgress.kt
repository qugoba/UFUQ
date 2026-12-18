package io.github.nawat_org.ufuq.data.engine

/**
 * Adds up the progress of the video and audio runs of a parallel download (§6I.4) into one
 * [YtDlpEvent.Progress]: bytes and speeds are summed; the total is known once both runs report one.
 */
class ParallelProgress(private val streams: Int = 2) {
    private val latest = arrayOfNulls<YtDlpEvent.Progress>(streams)

    @Synchronized
    fun update(index: Int, event: YtDlpEvent.Progress): YtDlpEvent.Progress {
        latest[index] = event
        val all = latest.filterNotNull()
        val totals = all.map { it.totalBytes }
        val total = if (all.size == streams && totals.all { it != null }) totals.sumOf { it!! } else null
        return YtDlpEvent.Progress(
            downloadedBytes = all.mapNotNull { it.downloadedBytes }.takeIf { it.isNotEmpty() }?.sum(),
            totalBytes = total,
            totalIsEstimate = total != null && all.any { it.totalIsEstimate },
            speedBytesPerSecond = all.mapNotNull { it.speedBytesPerSecond }.takeIf { it.isNotEmpty() }?.sum(),
            etaSeconds = null,
            stream = YtDlpEvent.Stream.COMBINED,
        )
    }
}
