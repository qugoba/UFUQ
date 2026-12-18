package io.github.nawat_org.ufuq.data.repository

import android.util.Log
import com.yausername.youtubedl_android.YoutubeDLException
import io.github.nawat_org.ufuq.BuildConfig
import io.github.nawat_org.ufuq.data.cookies.CookieStore
import io.github.nawat_org.ufuq.data.engine.EngineUpdateScheduler
import io.github.nawat_org.ufuq.data.engine.MediaSniffClassifier
import io.github.nawat_org.ufuq.data.engine.SniffedMedia
import io.github.nawat_org.ufuq.data.engine.WebMediaSniffer
import io.github.nawat_org.ufuq.data.engine.YoutubeDLWrapper
import io.github.nawat_org.ufuq.data.engine.YoutubeFastExtractor
import io.github.nawat_org.ufuq.data.engine.YtDlpInfoParser
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.repository.MediaInfoRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Singleton, because it holds the in-memory [ExtractionCache]. */
@Singleton
class MediaInfoRepositoryImpl private constructor(
    private val engine: YoutubeDLWrapper,
    private val engineUpdates: EngineUpdateScheduler,
    private val cookies: CookieStore,
    private val fastExtractor: YoutubeFastExtractor?,
    private val webSniffer: WebMediaSniffer?,
    applicationScope: CoroutineScope,
    @Suppress("UNUSED_PARAMETER") internalOnly: Unit,
) : MediaInfoRepository {

    @Inject
    constructor(
        engine: YoutubeDLWrapper,
        engineUpdates: EngineUpdateScheduler,
        cookies: CookieStore,
        fastExtractor: YoutubeFastExtractor,
        webSniffer: WebMediaSniffer,
        applicationScope: CoroutineScope,
    ) : this(engine, engineUpdates, cookies, fastExtractor, webSniffer, applicationScope, Unit)

    /** Constructor used by instrumented engine tests that explicitly exercise yt-dlp directly. */
    constructor(
        engine: YoutubeDLWrapper,
        engineUpdates: EngineUpdateScheduler,
        cookies: CookieStore,
        applicationScope: CoroutineScope,
    ) : this(engine, engineUpdates, cookies, fastExtractor = null, webSniffer = null, applicationScope = applicationScope, internalOnly = Unit)

    private val cache = ExtractionCache(applicationScope, ::extract)

    init {
        // New or removed cookies can change what a link returns (more formats, or no login error).
        applicationScope.launch { cookies.profiles.drop(1).collect { cache.clearFinished() } }
    }

    override fun prefetch(url: MediaUrl) = cache.prefetch(url)

    override suspend fun fetch(url: MediaUrl): ExtractedMedia = cache.get(url)

    private suspend fun extract(url: MediaUrl): ExtractedMedia {
        // Hybrid fast path: public single YouTube videos extract in ~1–2 s natively via
        // NewPipeExtractor without booting Python + QuickJS, falling back seamlessly to yt-dlp.
        if (fastExtractor != null && YoutubeFastExtractor.isEligible(url.value) && !cookies.hasCookiesFor(url.value)) {
            engineUpdates.startIfDue()
            fastExtractor.extract(url)?.let { return it }
        }

        engineUpdates.awaitFirstUpdate()

        // Cookies only for a site the user added them for (§6F.3).
        var sniffedTitle: String? = null
        val response = cookies.withCookieFile(url.value) { cookieFile ->
            try {
                val first = runExtraction(url, cookieFile, impersonate = false)
                // If yt-dlp hit a transient player-code drop on YouTube, retry once so formats aren't missing.
                if (shouldRetryChallenge(first.err)) {
                    runCatching { runExtraction(url, cookieFile, impersonate = false) }.getOrDefault(first)
                } else {
                    first
                }
            } catch (e: MediaExtractionException) {
                // Fallback for generic webpages whose JS/iframe loads the real .m3u8/.mp4 stream.
                if (webSniffer != null && MediaSniffClassifier.shouldFallbackToSniffer(e.message.orEmpty(), url.value)) {
                    val sniffed = webSniffer.sniff(url)
                    val sniffedUrl = sniffed?.mediaUrl?.let(MediaUrl::parse)
                    if (sniffed != null && sniffedUrl != null) {
                        sniffedTitle = sniffed.pageTitle
                        try {
                            return@withCookieFile engine.execute(buildSniffedRequest(sniffedUrl, sniffed, cookieFile, impersonate = false))
                        } catch (sniffErr: YoutubeDLException) {
                            if (engine.hasCurlCffi && shouldRetryWithImpersonation(sniffErr.message.orEmpty())) {
                                try {
                                    return@withCookieFile engine.execute(buildSniffedRequest(sniffedUrl, sniffed, cookieFile, impersonate = true))
                                } catch (_: YoutubeDLException) {
                                    // Fall through to the original yt-dlp error if impersonation also fails.
                                }
                            }
                        }
                    }
                }
                throw e
            }
        }

        return withContext(Dispatchers.Default) {
            val json = response.out.lineSequence().firstOrNull { it.startsWith("{") }
                ?: throw MediaExtractionException("yt-dlp returned no media information")
            val (parsedInfo, playlist) = try {
                val playlist = YtDlpInfoParser.parsePlaylist(json)
                val info = YtDlpInfoParser.parse(json).let { if (playlist != null) it.copy(formats = emptyList()) else it }
                info to playlist
            } catch (e: IllegalArgumentException) {
                throw MediaExtractionException("Could not read yt-dlp's media information", e)
            }
            val info = if (!sniffedTitle.isNullOrBlank() && MediaSniffClassifier.isGenericTitle(parsedInfo.title, parsedInfo.id)) {
                parsedInfo.copy(title = sniffedTitle!!)
            } else {
                parsedInfo
            }
            if (playlist != null && playlist.entries.isEmpty()) throw MediaExtractionException("The playlist has no videos")
            if (BuildConfig.DEBUG) {
                // No URL or title here: logs must not reveal what the user downloads.
                val what = playlist?.let { "playlist of ${it.entries.size}" } ?: "${info.formats.size} formats"
                Log.d(TAG, "Extraction: ${response.elapsedTime} ms, ${info.extractor}, $what")
            }
            ExtractedMedia(info, json, playlist = playlist)
        }
    }

    private suspend fun runExtraction(
        url: MediaUrl,
        cookieFile: java.io.File?,
        impersonate: Boolean,
    ): com.yausername.youtubedl_android.YoutubeDLResponse {
        val request = buildRequest(url, cookieFile, impersonate)
        return try {
            engine.execute(request)
        } catch (e: YoutubeDLException) {
            val message = e.message?.trim().orEmpty()
            // Browser links behind Cloudflare/WAF often return 403 on yt-dlp's generic extractor;
            // when curl_cffi is installed, retry once impersonating Chrome.
            if (!impersonate && engine.hasCurlCffi && shouldRetryWithImpersonation(message)) {
                try {
                    return engine.execute(buildRequest(url, cookieFile, impersonate = true))
                } catch (_: YoutubeDLException) {
                    // Fall through and report the original error if impersonation also fails.
                }
            }
            throw MediaExtractionException(message.ifEmpty { "yt-dlp failed" }, e)
        }
    }

    private fun buildRequest(url: MediaUrl, cookieFile: java.io.File?, impersonate: Boolean) =
        // getInfo() hides the raw JSON that --load-info-json needs, so run --dump-json ourselves (§6A).
        // -J prints one JSON object: a video's info, or a playlist with its entries. --flat-playlist
        // lists entries without extracting each one; --no-playlist keeps "video in a playlist" links
        // to the video.
        engine.newRequest(url)
            .addOption("--dump-single-json")
            .addOption("--flat-playlist")
            .addOption("--no-playlist")
            // --dump-json still runs format selection, which downloads a piece of any format that
            // YouTube marks for testing (~5 s on a slow connection). The download step tests the
            // format it actually picks, so skipping the test here loses nothing.
            .addOption("--no-check-formats")
            .addOption("--socket-timeout", SOCKET_TIMEOUT_SECONDS)
            .apply {
                if (impersonate) addOption("--impersonate", IMPERSONATE_TARGET)
                cookieFile?.let { addOption("--cookies", it.absolutePath) }
            }

    /**
     * Builds a yt-dlp extraction request for a stream caught by [WebMediaSniffer], carrying its
     * `Referer`, `User-Agent` and session `Cookie` so yt-dlp bakes `http_headers` into `info.json`
     * for the subsequent download.
     */
    private fun buildSniffedRequest(
        mediaUrl: MediaUrl,
        sniffed: SniffedMedia,
        cookieFile: java.io.File?,
        impersonate: Boolean,
    ) = engine.newRequest(mediaUrl)
        .addOption("--dump-single-json")
        .addOption("--no-playlist")
        .addOption("--no-check-formats")
        .addOption("--socket-timeout", SOCKET_TIMEOUT_SECONDS)
        .apply {
            if (impersonate) addOption("--impersonate", IMPERSONATE_TARGET)
            sniffed.referer?.takeIf { it.isNotBlank() }?.let { addOption("--referer", it) }
            sniffed.userAgent?.takeIf { it.isNotBlank() }?.let { addOption("--user-agent", it) }
            if (cookieFile != null) {
                addOption("--cookies", cookieFile.absolutePath)
            } else {
                sniffed.cookie?.takeIf { it.isNotBlank() }?.let { addOption("--add-header", "Cookie: $it") }
            }
        }

    internal companion object {
        private const val TAG = "UfuqExtraction"
        private const val SOCKET_TIMEOUT_SECONDS = "15"
        private const val IMPERSONATE_TARGET = "chrome"

        fun shouldRetryWithImpersonation(error: String): Boolean {
            val lower = error.lowercase()
            return "http error 403" in lower ||
                "403: forbidden" in lower ||
                "cloudflare" in lower ||
                "impersonat" in lower ||
                "unable to download webpage" in lower && "403" in lower
        }

        fun shouldRetryChallenge(stderr: String?): Boolean =
            stderr?.contains("n challenge solving failed", ignoreCase = true) == true
    }
}
