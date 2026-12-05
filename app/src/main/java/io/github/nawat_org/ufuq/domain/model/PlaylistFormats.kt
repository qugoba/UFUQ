package io.github.nawat_org.ufuq.domain.model

/**
 * Format choices for a whole playlist (Phase 5). Entries aren't extracted one by one beforehand, so
 * the choice is a height limit, not exact format ids. H.264 + M4A comes first at each height, so the
 * merge is a stream copy into MP4 (SPEC §6I.5); "Best" takes the best of any codec.
 */
object PlaylistFormats {
    /** Null = best. Highest first. */
    val HEIGHTS: List<Int?> = listOf(null, 1080, 720, 480, 360)

    val AUDIO: List<AudioFormat?> = listOf(null, AudioFormat.MP3, AudioFormat.M4A, AudioFormat.OPUS, AudioFormat.FLAC)

    // Video selectors never end with "ba/b": that ending marks audio choices (DownloadOptionsBuilder).
    fun videoSelector(height: Int?): String = if (height == null) {
        "bestvideo*+bestaudio/best"
    } else {
        "bv*[height<=$height][vcodec^=avc1]+ba[ext=m4a]/bv*[height<=$height]+ba/b[height<=$height]/best"
    }

    const val AUDIO_SELECTOR = "ba/b"

    /** The choice for the default quality [height]: the tallest at or below it, else the lowest. */
    fun defaultHeightIndex(height: Int?): Int {
        if (height == null) return 0
        return HEIGHTS.indexOfFirst { it != null && it <= height }.takeIf { it >= 0 } ?: HEIGHTS.lastIndex
    }

    fun defaultAudioIndex(format: AudioFormat?): Int = AUDIO.indexOf(format).coerceAtLeast(0)
}
