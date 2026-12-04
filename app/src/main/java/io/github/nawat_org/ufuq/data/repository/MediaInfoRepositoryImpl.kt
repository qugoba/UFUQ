package io.github.nawat_org.ufuq.data.repository

import android.util.Log
import com.yausername.youtubedl_android.YoutubeDLException
import io.github.nawat_org.ufuq.BuildConfig
import io.github.nawat_org.ufuq.data.engine.EngineUpdateScheduler
import io.github.nawat_org.ufuq.data.engine.YoutubeDLWrapper
import io.github.nawat_org.ufuq.data.engine.YtDlpInfoParser
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.repository.MediaInfoRepository
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaInfoRepositoryImpl @Inject constructor(
    private val engine: YoutubeDLWrapper,
    private val engineUpdates: EngineUpdateScheduler,
) : MediaInfoRepository {

    override suspend fun fetch(url: MediaUrl): ExtractedMedia {
        engineUpdates.awaitFirstUpdate()

        // getInfo() hides the raw JSON that --load-info-json needs, so run --dump-json ourselves (§6A).
        val request = engine.newRequest(url)
            .addOption("--dump-json")
            .addOption("--no-playlist")
            // Reads only the first entry of a playlist link. Playlist selection is Phase 5.
            .addOption("--playlist-items", "1")

        val response = try {
            engine.execute(request)
        } catch (e: YoutubeDLException) {
            throw MediaExtractionException(e.message?.trim().orEmpty().ifEmpty { "yt-dlp failed" }, e)
        }

        return withContext(Dispatchers.Default) {
            val json = response.out.lineSequence().firstOrNull { it.startsWith("{") }
                ?: throw MediaExtractionException("yt-dlp returned no media information")
            val info = try {
                YtDlpInfoParser.parse(json)
            } catch (e: IllegalArgumentException) {
                throw MediaExtractionException("Could not read yt-dlp's media information", e)
            }
            if (BuildConfig.DEBUG) {
                // No URL or title here: logs must not reveal what the user downloads.
                Log.d(TAG, "Extraction: ${response.elapsedTime} ms, ${info.extractor}, ${info.formats.size} formats")
            }
            ExtractedMedia(info, json)
        }
    }

    private companion object {
        const val TAG = "UfuqExtraction"
    }
}
