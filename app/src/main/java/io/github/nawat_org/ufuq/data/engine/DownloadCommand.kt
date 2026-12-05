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
    ): List<Option> = buildList {
        infoJsonPath?.let { add(Option("--load-info-json", it)) }
        add(Option("-f", formatSelector))
        add(Option("-P", "temp:$tempDir"))
        add(Option("-P", "home:$outputDir"))
        // Byte limit keeps long titles under the 255-byte file name limit, even in Arabic.
        add(Option("-o", "%(title).150B [%(id)s].%(ext)s"))
        add(Option("--no-playlist"))
        add(Option("--continue"))
        // Without this the file gets the upload date, and galleries sort it far back.
        add(Option("--no-mtime"))
        add(Option("--retries", "infinite"))
        add(Option("--fragment-retries", "10"))
        add(Option("--retry-sleep", "linear=1::2"))
        add(Option("--throttled-rate", "100K"))
        add(Option("-N", "8"))
        if (useAria2c) {
            // Direct files only; fragmented formats keep the native downloader and its -N 8 (§6I.3).
            // The library adds aria2c's CA certificate and progress options only for this exact name.
            add(Option("--downloader", ARIA2C))
            add(Option("--downloader", "dash,m3u8:native"))
            add(Option("--external-downloader-args", "aria2c:-x 8 -s 8 -k 1M"))
        }
        add(Option("--embed-thumbnail"))
        add(Option("--add-metadata"))
        audioFormat?.let {
            add(Option("-x"))
            add(Option("--audio-format", it.ytDlpName))
        }
        add(Option("--newline"))
        add(Option("--progress-delta", "0.5"))
        add(Option("--progress-template", YtDlpOutputParser.PROGRESS_TEMPLATE))
    }

    private const val ARIA2C = "libaria2c.so"

    private val YOUTUBE_HOSTS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")

    /** aria2c is never used for YouTube (§6I.3): its streams are fragmented or already chunked. */
    fun isYouTube(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase()?.removeSuffix(".") ?: return false
        return YOUTUBE_HOSTS.any { host == it || host.endsWith(".$it") }
    }
}
