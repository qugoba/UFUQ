package io.github.nawat_org.ufuq.domain.model

data class MediaInfo(
    val id: String,
    val title: String,
    val uploader: String?,
    val thumbnailUrl: String?,
    val durationSeconds: Double?,
    val webpageUrl: String?,
    val extractor: String?,
    val isLive: Boolean,
    val formats: List<FormatItem>,
)

/**
 * Metadata plus the engine's unmodified JSON, which a download reuses via `--load-info-json` (§6I.2).
 * [extractedAtMillis] says how old the stream URLs in the JSON are; they expire after a few hours.
 */
class ExtractedMedia(
    val info: MediaInfo,
    val rawInfoJson: String,
    val extractedAtMillis: Long = System.currentTimeMillis(),
)
