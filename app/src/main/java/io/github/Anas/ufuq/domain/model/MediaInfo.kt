package io.github.Anas.ufuq.domain.model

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

/** Metadata plus the engine's unmodified JSON, which a download reuses via `--load-info-json` (§6I.2). */
class ExtractedMedia(
    val info: MediaInfo,
    val rawInfoJson: String,
)
