package io.github.nawat_org.ufuq.domain.model

enum class StreamKind { COMBINED, VIDEO_ONLY, AUDIO_ONLY }

data class FormatItem(
    val formatId: String,
    val kind: StreamKind,
    val extension: String?,
    val protocol: String?,
    val videoCodec: String?,
    val audioCodec: String?,
    val width: Int?,
    val height: Int?,
    val fps: Double?,
    /** Audio bitrate for audio-only streams (when known), otherwise the total bitrate. */
    val bitrateKbps: Double?,
    val sizeBytes: Long?,
    /** True when [sizeBytes] is the engine's estimate rather than a reported size. */
    val isSizeEstimated: Boolean,
)
