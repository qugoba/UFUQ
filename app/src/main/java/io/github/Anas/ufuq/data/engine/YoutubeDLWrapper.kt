package io.github.Anas.ufuq.data.engine

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.Anas.ufuq.domain.model.MediaUrl
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Coroutine-friendly access to youtubedl-android. Every call initializes the engine if needed. */
@Singleton
class YoutubeDLWrapper @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val initMutex = Mutex()

    @Volatile
    private var initialized = false

    private val cacheDir = File(context.filesDir, "ytdlp-cache")

    /** Unpacks Python and FFmpeg on first run. Safe to call again, including after a failure. */
    suspend fun initialize() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
            }
            initialized = true
        }
    }

    /** A request for [url]. The `--` keeps yt-dlp from ever reading the URL as an option. */
    fun newRequest(url: MediaUrl): YoutubeDLRequest =
        YoutubeDLRequest(url.value).addCommands(listOf("--")).withDefaults()

    /** A request that needs no URL, such as printing engine details. */
    fun newRequest(): YoutubeDLRequest = YoutubeDLRequest(emptyList()).withDefaults()

    /**
     * Runs [request] once; the library adds options to it, so don't reuse it. Cancelling the
     * coroutine interrupts the blocking call, and the library then kills the yt-dlp process.
     */
    suspend fun execute(request: YoutubeDLRequest): YoutubeDLResponse {
        initialize()
        return runInterruptible(Dispatchers.IO) {
            YoutubeDL.getInstance().execute(request, null, null)
        }
    }

    /** Downloads the latest stable yt-dlp. Python, FFmpeg and QuickJS only change with an app update. */
    suspend fun update(): YoutubeDL.UpdateStatus? {
        initialize()
        return withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
        }
    }

    // Without --cache-dir the library adds --no-cache-dir, which turns yt-dlp's cache off.
    private fun YoutubeDLRequest.withDefaults(): YoutubeDLRequest =
        addOption("--cache-dir", cacheDir.absolutePath)
}
