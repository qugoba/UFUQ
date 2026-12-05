package io.github.nawat_org.ufuq.data.engine

import android.content.Context
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** [UPDATED] means a new yt-dlp was downloaded. It is installed once no yt-dlp process is running. */
enum class EngineUpdateResult { UPDATED, UP_TO_DATE }

/** Coroutine-friendly access to youtubedl-android. Every call initializes the engine if needed. */
@Singleton
class YoutubeDLWrapper @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    private val downloader = YtDlpDownloader()

    @Volatile
    private var initialized = false

    private val cacheDir = File(context.filesDir, "ytdlp-cache")

    // The library runs yt-dlp from this path.
    private val engineDir = File(context.noBackupFilesDir, YoutubeDL.baseName)
    private val ytDlpFile = File(File(engineDir, YoutubeDL.ytdlpDirName), YoutubeDL.ytdlpBin)

    // A verified update waiting to be installed. Renaming it over the old file is atomic on Android,
    // so there is always a complete yt-dlp. If renaming fails, the next idle moment tries again.
    private val pendingYtDlpFile = File(engineDir, "yt-dlp.pending")
    private val gate = IdleGate {
        if (pendingYtDlpFile.exists()) pendingYtDlpFile.renameTo(ytDlpFile)
    }

    /** Unpacks Python and FFmpeg on first run. Safe to call again, including after a failure. */
    suspend fun initialize() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
                // Unpacks aria2c for the opt-in downloader setting (§6I.3).
                Aria2c.getInstance().init(context)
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
     * coroutine interrupts the blocking call, and the library then kills the yt-dlp process (but
     * not its children: see [ProcessTreeKiller]).
     *
     * @param onLine called on a background thread with each line yt-dlp prints to stdout.
     */
    suspend fun execute(request: YoutubeDLRequest, onLine: ((String) -> Unit)? = null): YoutubeDLResponse {
        initialize()
        val callback: ((Float, Long, String) -> Unit)? = onLine?.let { { _, _, line -> it(line) } }
        return runInterruptible(Dispatchers.IO) {
            // No process id: the library's process registry is only needed by its broken destroyProcessById.
            gate.run { YoutubeDL.getInstance().execute(request, null, callback) }
        }
    }

    /**
     * Downloads the latest stable yt-dlp if it changed. Python, FFmpeg and QuickJS only change with
     * an app update.
     *
     * @throws java.io.IOException if the download or its checksum fails.
     */
    suspend fun update(): EngineUpdateResult {
        initialize()
        return updateMutex.withLock {
            withContext(Dispatchers.IO) {
                val newest = if (pendingYtDlpFile.exists()) pendingYtDlpFile else ytDlpFile
                val downloaded = downloader.downloadIfChanged(installed = newest, destination = pendingYtDlpFile)
                gate.runOnIdleIfPossible()
                if (downloaded) EngineUpdateResult.UPDATED else EngineUpdateResult.UP_TO_DATE
            }
        }
    }

    /**
     * The installed yt-dlp version, e.g. "2026.11.23", as yt-dlp itself reports it. The library's
     * own `version()` only knows about its updater, which isn't used (CLAUDE.md rule 3).
     */
    suspend fun ytDlpVersion(): String? =
        execute(newRequest().addOption("--version")).out.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }

    // Without --cache-dir the library adds --no-cache-dir, which turns yt-dlp's cache off.
    private fun YoutubeDLRequest.withDefaults(): YoutubeDLRequest =
        addOption("--cache-dir", cacheDir.absolutePath)
}
