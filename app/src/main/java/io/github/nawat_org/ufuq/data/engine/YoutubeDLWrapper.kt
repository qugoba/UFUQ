package io.github.nawat_org.ufuq.data.engine

import android.content.Context
import android.util.Log
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import java.io.File
import java.io.IOException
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
    private val aria2cMutex = Mutex()
    private val updateMutex = Mutex()
    private val downloader = YtDlpDownloader()

    @Volatile
    private var initialized = false

    @Volatile
    private var aria2cInitialized = false

    @Volatile
    var hasCurlCffi: Boolean = false
        private set

    private val cacheDir = File(context.filesDir, "ytdlp-cache")

    // The library runs yt-dlp from this path.
    private val engineDir = File(context.noBackupFilesDir, YoutubeDL.baseName)
    private val ytDlpFile = File(File(engineDir, YoutubeDL.ytdlpDirName), YoutubeDL.ytdlpBin)

    // A verified update waiting to be installed, plus its rollback backup (yt-dlp.prev).
    // Swaps run only when IdleGate reports zero running yt-dlp processes.
    private val pendingYtDlpFile = File(engineDir, "yt-dlp.pending")
    private val backupYtDlpFile = File(engineDir, "yt-dlp.prev")
    private val unverifiedYtDlpMarker = File(engineDir, "yt-dlp.unverified")
    private val swapper = YtDlpSwapper(
        activeFile = ytDlpFile,
        pendingFile = pendingYtDlpFile,
        backupFile = backupYtDlpFile,
        unverifiedMarker = unverifiedYtDlpMarker,
    )
    private val gate = IdleGate { swapper.onIdle() }

    /** Unpacks Python and FFmpeg on first run. Safe to call again, including after a failure. */
    suspend fun initialize() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
                installCurlCffi()
            }
            initialized = true
        }
    }

    /** Lazy unpack of aria2c only when the user opts into it in Settings (§5A, §6I.3). */
    suspend fun ensureAria2c() {
        initialize()
        if (aria2cInitialized) return
        aria2cMutex.withLock {
            if (aria2cInitialized) return
            withContext(Dispatchers.IO) {
                Aria2c.getInstance().init(context)
            }
            aria2cInitialized = true
        }
    }

    // Browser impersonation for yt-dlp (§3A). Without it yt-dlp still works, only sites with
    // anti-bot checks fail, so a broken install is logged and skipped rather than stopping the engine.
    private fun installCurlCffi() {
        val archive = File(context.applicationInfo.nativeLibraryDir, CurlCffiInstaller.ARCHIVE)
        val pythonDir = File(engineDir, PYTHON_DIR)
        try {
            if (CurlCffiInstaller.install(archive, pythonDir)) Log.i(TAG, "curl_cffi installed")
            hasCurlCffi = CurlCffiInstaller.isInstalled(pythonDir)
        } catch (e: IOException) {
            Log.w(TAG, "curl_cffi not installed", e)
            hasCurlCffi = CurlCffiInstaller.isInstalled(pythonDir)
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
        return try {
            runRaw(request, callback).also {
                if (swapper.isUnverified) swapper.markHealthy()
            }
        } catch (e: Exception) {
            // If an updated yt-dlp hasn't passed a health check yet and fails even `--version`,
            // roll back to yt-dlp.prev automatically so the app recovers on its own.
            if (swapper.isUnverified && !checkHealth()) {
                Log.w(TAG, "Updated yt-dlp failed health check; rolling back to previous version")
                swapper.requestRollback()
                gate.runOnIdleIfPossible()
            }
            throw e
        }
    }

    /**
     * Downloads the latest stable yt-dlp if it changed, installs it when idle, and runs a quick
     * `--version` health check. If the new binary cannot run on the bundled Python 3.12, it rolls
     * back to `yt-dlp.prev` and throws [IOException].
     *
     * @throws java.io.IOException if the download, checksum, or health check fails.
     */
    suspend fun update(): EngineUpdateResult {
        initialize()
        return updateMutex.withLock {
            withContext(Dispatchers.IO) {
                val downloaded = downloader.downloadIfChanged(
                    installed = swapper.newestInstalled(),
                    destination = pendingYtDlpFile,
                )
                gate.runOnIdleIfPossible()
                if (swapper.isUnverified) {
                    if (checkHealth()) {
                        swapper.markHealthy()
                    } else {
                        Log.w(TAG, "Updated yt-dlp failed health check; rolling back")
                        swapper.requestRollback()
                        gate.runOnIdleIfPossible()
                        throw IOException("Updated yt-dlp failed health check; rolled back to previous version")
                    }
                }
                if (downloaded) EngineUpdateResult.UPDATED else EngineUpdateResult.UP_TO_DATE
            }
        }
    }

    /**
     * The installed yt-dlp version, e.g. "2026.11.23", as yt-dlp itself reports it. The library's
     * own `version()` only knows about its built-in updater, which isn't used.
     */
    suspend fun ytDlpVersion(): String? =
        execute(newRequest().addOption("--version")).out.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }

    private suspend fun runRaw(
        request: YoutubeDLRequest,
        callback: ((Float, Long, String) -> Unit)?,
    ): YoutubeDLResponse = runInterruptible(Dispatchers.IO) {
        // No process id: the library's process registry is only needed by its broken destroyProcessById.
        gate.run { YoutubeDL.getInstance().execute(request, null, callback) }
    }

    /** Quick smoke test that the active yt-dlp runs on our bundled Python 3.12 and prints a version. */
    private suspend fun checkHealth(): Boolean = runCatching {
        val response = runRaw(newRequest().addOption("--version"), null)
        response.exitCode == 0 && response.out.lineSequence().any { it.isNotBlank() }
    }.getOrDefault(false)

    // Without --cache-dir the library adds --no-cache-dir, which turns yt-dlp's cache off.
    private fun YoutubeDLRequest.withDefaults(): YoutubeDLRequest =
        addOption("--cache-dir", cacheDir.absolutePath)

    private companion object {
        const val TAG = "UfuqEngine"

        // youtubedl-android unpacks Python here (inside its baseName folder); seen on devices.
        const val PYTHON_DIR = "packages/python"
    }
}
