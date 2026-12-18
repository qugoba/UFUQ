package io.github.nawat_org.ufuq.domain.model

enum class DownloadPhase {
    WAITING,
    EXTRACTING,
    DOWNLOADING,
    DOWNLOADING_VIDEO,
    DOWNLOADING_AUDIO,
    MERGING,
    POST_PROCESSING,
    SAVING,
}

/**
 * Live, in-memory progress of one task (§6E). Byte counts are for the stream being downloaded now:
 * when video and audio are separate, they restart for the audio.
 */
data class DownloadProgress(
    val phase: DownloadPhase,
    val downloadedBytes: Long? = null,
    val totalBytes: Long? = null,
    /** Smoothed over about two seconds (§6I.10). */
    val speedBytesPerSecond: Double? = null,
    val etaSeconds: Long? = null,
) {
    /** 0..1, or null when the total size is unknown. */
    val fraction: Float?
        get() {
            val total = totalBytes?.takeIf { it > 0 } ?: return null
            return ((downloadedBytes ?: 0).toFloat() / total).coerceIn(0f, 1f)
        }
}
