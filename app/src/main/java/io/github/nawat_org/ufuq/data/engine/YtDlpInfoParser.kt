package io.github.nawat_org.ufuq.data.engine

import io.github.nawat_org.ufuq.domain.model.FormatItem
import io.github.nawat_org.ufuq.domain.model.MediaInfo
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.model.PlaylistEntry
import io.github.nawat_org.ufuq.domain.model.PlaylistInfo
import io.github.nawat_org.ufuq.domain.model.StreamKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

/** Reads yt-dlp's info JSON. Extractors are inconsistent, so almost every field is optional. */
object YtDlpInfoParser {
    private const val NONE = "none"

    /** @throws IllegalArgumentException if [json] is not a JSON object. */
    fun parse(json: String): MediaInfo {
        val root = Json.parseToJsonElement(json).jsonObject
        // With a single format, yt-dlp puts its fields on the root object and may leave out `formats`.
        val formats = (root["formats"] as? JsonArray)?.filterIsInstance<JsonObject>() ?: listOf(root)
        return MediaInfo(
            id = root.string("id").orEmpty(),
            title = root.string("title").orEmpty(),
            uploader = root.string("uploader") ?: root.string("channel"),
            thumbnailUrl = root.string("thumbnail"),
            durationSeconds = root.number("duration"),
            webpageUrl = root.string("webpage_url"),
            extractor = root.string("extractor_key") ?: root.string("extractor"),
            isLive = (root["is_live"] as? JsonPrimitive)?.booleanOrNull ?: false,
            formats = formats.mapNotNull(::parseFormat),
        )
    }

    /**
     * The playlist in [json], or null if it describes a single video. Entries without a usable
     * http(s) link or info of their own are left out.
     *
     * @throws IllegalArgumentException if [json] is not a JSON object.
     */
    fun parsePlaylist(json: String): PlaylistInfo? {
        val root = Json.parseToJsonElement(json).jsonObject
        val type = root.string("_type")
        if (type != "playlist" && type != "multi_video") return null
        val entries = (root["entries"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty().mapNotNull { entry ->
            val url = (entry.string("webpage_url") ?: entry.string("url"))?.let(MediaUrl::parse)?.value
            // Entries yt-dlp already extracted carry their formats; flat ones only a link.
            val infoJson = if (entry["formats"] is JsonArray || entry.string("format_id") != null) entry.toString() else null
            if (url == null && infoJson == null) return@mapNotNull null
            PlaylistEntry(
                title = entry.string("title").orEmpty(),
                url = url,
                durationSeconds = entry.number("duration"),
                thumbnailUrl = entry.string("thumbnail") ?: lastThumbnail(entry),
                infoJson = infoJson,
            )
        }
        return PlaylistInfo(
            title = root.string("title").orEmpty(),
            uploader = root.string("uploader") ?: root.string("channel"),
            entries = entries,
        )
    }

    // Flat entries list thumbnails smallest first.
    private fun lastThumbnail(entry: JsonObject): String? =
        (entry["thumbnails"] as? JsonArray)?.filterIsInstance<JsonObject>()?.lastOrNull { it.string("url") != null }?.string("url")

    private fun parseFormat(format: JsonObject): FormatItem? {
        val formatId = format.string("format_id") ?: return null
        val videoCodec = format.string("vcodec")
        val audioCodec = format.string("acodec")
        // Only "none" means the stream is missing. A null codec means yt-dlp doesn't know it.
        val kind = when {
            videoCodec == NONE && audioCodec == NONE -> return null // Storyboards and other images.
            videoCodec == NONE -> StreamKind.AUDIO_ONLY
            audioCodec == NONE -> StreamKind.VIDEO_ONLY
            else -> StreamKind.COMBINED
        }
        val exactSize = format.number("filesize")
        val estimatedSize = format.number("filesize_approx")
        val totalBitrate = format.number("tbr")
        return FormatItem(
            formatId = formatId,
            kind = kind,
            extension = format.string("ext"),
            protocol = format.string("protocol"),
            videoCodec = videoCodec.takeUnless { it == NONE },
            audioCodec = audioCodec.takeUnless { it == NONE },
            width = format.number("width")?.toInt(),
            height = format.number("height")?.toInt(),
            fps = format.number("fps"),
            bitrateKbps = if (kind == StreamKind.AUDIO_ONLY) format.number("abr") ?: totalBitrate else totalBitrate,
            sizeBytes = (exactSize ?: estimatedSize)?.toLong(),
            isSizeEstimated = exactSize == null && estimatedSize != null,
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
}
