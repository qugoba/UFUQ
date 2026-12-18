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
 * Metadata plus the engine's unmodified JSON when extracted by yt-dlp (`--load-info-json`, §6I.2),
 * or null when extracted via the fast YouTube path (then DownloadWorker invokes yt-dlp with the URL).
 * [extractedAtMillis] says how old the stream URLs in the JSON are; they expire after a few hours.
 */
class ExtractedMedia(
    val info: MediaInfo,
    val rawInfoJson: String? = null,
    val extractedAtMillis: Long = System.currentTimeMillis(),
    /** Set when the link is a playlist; [info] then describes the playlist and has no formats. */
    val playlist: PlaylistInfo? = null,
)

/** A playlist read with `--flat-playlist`: titles and links, without formats (Phase 5). */
data class PlaylistInfo(
    val title: String,
    val uploader: String?,
    val entries: List<PlaylistEntry>,
)

data class PlaylistEntry(
    val title: String,
    /** The entry's own page, or null when yt-dlp gave none (then [infoJson] is set). */
    val url: String?,
    val durationSeconds: Double?,
    val thumbnailUrl: String?,
    /** The entry's full info JSON when yt-dlp already extracted it (e.g. posts with several videos). */
    val infoJson: String?,
)
