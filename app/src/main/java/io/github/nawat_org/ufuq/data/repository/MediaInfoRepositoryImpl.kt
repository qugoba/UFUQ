package io.github.nawat_org.ufuq.data.repository

import android.util.Log
import com.yausername.youtubedl_android.YoutubeDLException
import io.github.nawat_org.ufuq.BuildConfig
import io.github.nawat_org.ufuq.data.cookies.CookieStore
import io.github.nawat_org.ufuq.data.engine.EngineUpdateScheduler
import io.github.nawat_org.ufuq.data.engine.YoutubeDLWrapper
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
class MediaInfoRepositoryImpl @Inject constructor(
    private val engine: YoutubeDLWrapper,
    private val engineUpdates: EngineUpdateScheduler,
    private val cookies: CookieStore,
    applicationScope: CoroutineScope,
) : MediaInfoRepository {

    private val cache = ExtractionCache(applicationScope, ::extract)

    init {
        // New or removed cookies can change what a link returns (more formats, or no login error).
        applicationScope.launch { cookies.profiles.drop(1).collect { cache.clearFinished() } }
    }

    override fun prefetch(url: MediaUrl) = cache.prefetch(url)

    override suspend fun fetch(url: MediaUrl): ExtractedMedia = cache.get(url)

    private suspend fun extract(url: MediaUrl): ExtractedMedia {
        engineUpdates.awaitFirstUpdate()

        // getInfo() hides the raw JSON that --load-info-json needs, so run --dump-json ourselves (§6A).
        // -J prints one JSON object: a video's info, or a playlist with its entries. --flat-playlist
        // lists entries without extracting each one; --no-playlist keeps "video in a playlist" links
        // to the video.
        val request = engine.newRequest(url)
            .addOption("--dump-single-json")
            .addOption("--flat-playlist")
            .addOption("--no-playlist")
            // --dump-json still runs format selection, which downloads a piece of any format that
            // YouTube marks for testing (~5 s on a slow connection). The download step tests the
            // format it actually picks, so skipping the test here loses nothing.
            .addOption("--no-check-formats")

        val response = try {
            // Cookies only for a site the user added them for (§6F.3).
            cookies.withCookieFile(url.value) { file ->
                file?.let { request.addOption("--cookies", it.absolutePath) }
                engine.execute(request)
            }
        } catch (e: YoutubeDLException) {
            throw MediaExtractionException(e.message?.trim().orEmpty().ifEmpty { "yt-dlp failed" }, e)
        }

        return withContext(Dispatchers.Default) {
            val json = response.out.lineSequence().firstOrNull { it.startsWith("{") }
                ?: throw MediaExtractionException("yt-dlp returned no media information")
            val (info, playlist) = try {
                val playlist = YtDlpInfoParser.parsePlaylist(json)
                val info = YtDlpInfoParser.parse(json).let { if (playlist != null) it.copy(formats = emptyList()) else it }
                info to playlist
            } catch (e: IllegalArgumentException) {
                throw MediaExtractionException("Could not read yt-dlp's media information", e)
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

    private companion object {
        const val TAG = "UfuqExtraction"
    }
}
