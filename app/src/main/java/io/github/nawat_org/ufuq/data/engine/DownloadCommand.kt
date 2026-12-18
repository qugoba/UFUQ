package io.github.nawat_org.ufuq.data.engine

import io.github.nawat_org.ufuq.domain.model.AudioFormat

/** yt-dlp options for one download (§6A.2, §6D, §6I). The URL or info file is added separately. */
object DownloadCommand {

    /** One option and its value, if it has one. */
    data class Option(val name: String, val value: String? = null)

    fun options(
        formatSelector: String,
        audioFormat: AudioFormat?,
        tempDir: String,
        outputDir: String,
        infoJsonPath: String?,
        useAria2c: Boolean = false,
        sponsorBlock: Boolean = false,
        impersonate: Boolean = false,
    ): List<Option> = buildList {
        infoJsonPath?.let { add(Option("--load-info-json", it)) }
        add(Option("-f", formatSelector))
        add(Option("-P", "temp:$tempDir"))
        add(Option("-P", "home:$outputDir"))
        add(Option("-o", OUTPUT_TEMPLATE))
        addTransferOptions(useAria2c, impersonate)
        add(Option("--embed-thumbnail"))
        add(Option("--add-metadata"))
        if (sponsorBlock) {
            // Cuts by stream copy at the nearest keyframes; nothing is re-encoded (§6I.5).
            add(Option("--sponsorblock-remove", SPONSORBLOCK_CATEGORIES))
        }
        audioFormat?.let {
            add(Option("-x"))
            add(Option("--audio-format", it.ytDlpName))
        }
        addProgressOptions()
    }

    /**
     * One stream of the parallel video + audio download (§6I.4). It lands in [tempDir] under the name
     * the merge run gives that format (`<name>.f<id>.<ext>`), so the merge run finds it and only
     * merges. Partial files have the same name, so the merge run can also continue them.
     */
    fun streamOptions(formatId: String, tempDir: String, infoJsonPath: String, useAria2c: Boolean = false): List<Option> = buildList {
        add(Option("--load-info-json", infoJsonPath))
        add(Option("-f", formatId))
        add(Option("-P", "temp:$tempDir"))
        add(Option("-P", "home:$tempDir"))
        add(Option("-o", STREAM_TEMPLATE))
        addTransferOptions(useAria2c)
        addProgressOptions()
    }

    /** The two format ids of a selector that starts with exactly `<video>+<audio>`, or null. */
    fun parallelPair(formatSelector: String): Pair<String, String>? {
        val match = PAIR.matchEntire(formatSelector.substringBefore('/')) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    private fun MutableList<Option>.addTransferOptions(useAria2c: Boolean, impersonate: Boolean = false) {
        add(Option("--no-playlist"))
        add(Option("--continue"))
        // Without this the file gets the upload date, and galleries sort it far back.
        add(Option("--no-mtime"))
        add(Option("--retries", "15"))
        add(Option("--fragment-retries", "15"))
        // Capped linear backoff so flaky CDN segments recover fast instead of sleeping for minutes.
        add(Option("--retry-sleep", "linear=1:5:1"))
        add(Option("--socket-timeout", "20"))
        add(Option("--buffer-size", "64K"))
        add(Option("--http-chunk-size", "10M"))
        add(Option("-N", "16"))
        if (impersonate) {
            add(Option("--impersonate", "chrome"))
        }
        if (useAria2c) {
            // Direct files only; fragmented formats keep the native downloader and its -N 16 (§6I.3).
            // The library adds aria2c's CA certificate and progress options only for this exact name.
            add(Option("--downloader", ARIA2C))
            add(Option("--downloader", "dash,m3u8:native"))
            add(Option("--external-downloader-args", ARIA2C_ARGS))
        }
    }

    private fun MutableList<Option>.addProgressOptions() {
        add(Option("--newline"))
        add(Option("--progress-delta", "0.5"))
        add(Option("--progress-template", YtDlpOutputParser.PROGRESS_TEMPLATE))
    }

    // Byte limit keeps long titles under the 255-byte file name limit, even in Arabic.
    private const val OUTPUT_TEMPLATE = "%(title).150B [%(id)s].%(ext)s"

    // yt-dlp names each format of a merge "<name>.f<format_id>.<format ext>" in the temp folder.
    private const val STREAM_TEMPLATE = "%(title).150B [%(id)s].f%(format_id)s.%(ext)s"

    /** Sponsors, self-promotion and "like and subscribe" reminders; intros and outros stay. */
    const val SPONSORBLOCK_CATEGORIES = "sponsor,selfpromo,interaction"

    private val PAIR = Regex("""([A-Za-z0-9_.-]+)\+([A-Za-z0-9_.-]+)""")

    private const val ARIA2C = "libaria2c.so"
    private const val ARIA2C_ARGS = "aria2c:-x 16 -s 16 -k 1M --file-allocation=none --max-tries=5 --retry-wait=2 --connect-timeout=15 --timeout=20"

    private val YOUTUBE_HOSTS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")

    /** aria2c is never used for YouTube (§6I.3): its streams are fragmented or already chunked. */
    fun isYouTube(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase()?.removeSuffix(".") ?: return false
        return YOUTUBE_HOSTS.any { host == it || host.endsWith(".$it") }
    }
}
