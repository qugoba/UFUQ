package io.github.nawat_org.ufuq.worker

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import com.yausername.youtubedl_android.YoutubeDLException
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.nawat_org.ufuq.data.cookies.CookieStore
import io.github.nawat_org.ufuq.data.engine.DownloadCommand
import io.github.nawat_org.ufuq.data.engine.ParallelProgress
import io.github.nawat_org.ufuq.data.engine.ProcessTreeKiller
import io.github.nawat_org.ufuq.data.engine.YoutubeDLWrapper
import io.github.nawat_org.ufuq.data.engine.YtDlpEvent
import io.github.nawat_org.ufuq.data.engine.YtDlpOutputParser
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskDao
import io.github.nawat_org.ufuq.data.local.db.transition
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.repository.ConcurrencyController
import io.github.nawat_org.ufuq.data.repository.InMemoryProgressStore
import io.github.nawat_org.ufuq.data.repository.MediaInfoRepositoryImpl
import io.github.nawat_org.ufuq.data.storage.ExportException
import io.github.nawat_org.ufuq.data.storage.MediaExporter
import io.github.nawat_org.ufuq.data.storage.TaskWorkspace
import io.github.nawat_org.ufuq.data.vault.VaultSaver
import io.github.nawat_org.ufuq.di.VaultWorkspace
import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs one download: waits for a free slot, becomes a foreground service, runs yt-dlp in the task's
 * folder and saves the result to Downloads, or hands it to the vault (§6H.5). Room only records
 * status changes (§6E).
 *
 * Stopping: a user pause or cancel sets the status first and then cancels this work, so the status
 * says what to do with the files. Android's `dataSync` time limit pauses the task (§5B). Any other
 * stop, such as lost network, leaves it queued and WorkManager runs it again later, continuing from
 * the partial files.
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dao: DownloadTaskDao,
    private val engine: YoutubeDLWrapper,
    private val workspace: TaskWorkspace,
    @param:VaultWorkspace private val vaultWorkspace: TaskWorkspace,
    private val vaultSaver: VaultSaver,
    private val exporter: MediaExporter,
    private val progressStore: InMemoryProgressStore,
    private val concurrency: ConcurrencyController,
    private val notifications: NotificationHelper,
    private val wifiLock: WifiLockController,
    private val killer: ProcessTreeKiller,
    private val settings: SettingsStore,
    private val cookies: CookieStore,
) : CoroutineWorker(context, params) {

    private val taskId: String? get() = inputData.getString(KEY_TASK_ID)

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val id = requireNotNull(taskId)
        val task = dao.get(id)
        return notifications.foregroundInfo(id, task?.title.orEmpty(), progressStore.progress.value[id], secret = task?.toVault == true)
    }

    override suspend fun doWork(): Result {
        val id = taskId ?: return Result.failure()
        val task = dao.get(id)?.toDomain() ?: return Result.success()
        if (task.status !in DownloadStatus.RUNNABLE) return Result.success()

        progressStore.setPhase(id, DownloadPhase.WAITING)
        return try {
            concurrency.withPermit { download(task) }
        } catch (e: CancellationException) {
            withContext(NonCancellable) { onStopped(task) }
            throw e
        } finally {
            withContext(NonCancellable) { killProcesses(task) }
        }
    }

    /** Vault tasks work in internal `vault-tmp/`, never in shared or external storage (§6H.5). */
    private fun workspaceOf(task: DownloadTask) = if (task.toVault) vaultWorkspace else workspace

    private suspend fun download(task: DownloadTask): Result {
        val id = task.id
        val workspace = workspaceOf(task)
        if (!becomeForeground(task)) return Result.success()
        wifiLock.acquire()
        try {
            workspace.create(id)
            val infoJson = workspace.infoJson(id).takeIf { it.isFile }?.let { file ->
                // YouTube's stream URLs expire after a few hours; then extract again instead.
                if (System.currentTimeMillis() - file.lastModified() < INFO_JSON_MAX_AGE_MS) file else null.also { file.delete() }
            }
            val startStatus = if (infoJson != null) DownloadStatus.DOWNLOADING else DownloadStatus.FETCHING
            // The user may have paused or cancelled while this waited for a slot.
            if (!dao.transition(id, DownloadStatus.RUNNABLE, startStatus)) return Result.success()
            progressStore.setPhase(id, if (infoJson != null) DownloadPhase.DOWNLOADING else DownloadPhase.EXTRACTING)
            notifications.updateProgress(id, task.title, progressStore.progress.value[id], task.toVault)

            val useAria2c = settings.useAria2c.first() && !DownloadCommand.isYouTube(task.url)
            if (useAria2c) engine.ensureAria2c()

            // Cookies only for a site the user added them for (§6F.3); one copy serves every run.
            cookies.withCookieFile(task.url) { cookieFile ->
                val pair = DownloadCommand.parallelPair(task.formatSelector)
                if (infoJson != null && pair != null && settings.parallelStreams.first()) {
                    downloadStreamsInParallel(task, workspace, infoJson, pair, cookieFile, useAria2c)
                }
                val request = buildDownloadRequest(task, workspace, infoJson, useAria2c, impersonate = false, cookieFile)
                    ?: return@withCookieFile
                try {
                    runYtDlp(task, request, startStatus)
                } catch (e: YoutubeDLException) {
                    val err = e.message.orEmpty()
                    val needsImpersonate = engine.hasCurlCffi && MediaInfoRepositoryImpl.shouldRetryWithImpersonation(err)
                    // If aria2c fails (e.g. CDN rejects its TLS/headers) or a site returns 403/Cloudflare,
                    // fall back cleanly to native yt-dlp (with Chrome impersonation when needed) and resume.
                    if (useAria2c || needsImpersonate) {
                        Log.w(TAG, "Primary download attempt failed; retrying natively (impersonate=$needsImpersonate)")
                        val fallback = buildDownloadRequest(
                            task,
                            workspace,
                            infoJson,
                            useAria2c = false,
                            impersonate = needsImpersonate,
                            cookieFile = cookieFile,
                        ) ?: throw e
                        runYtDlp(task, fallback, startStatus)
                    } else {
                        throw e
                    }
                }
            }
            if (infoJson == null && MediaUrl.parse(task.url) == null) return fail(task, "Invalid URL")

            val file = workspace.finishedFile(id) ?: return fail(task, "yt-dlp finished without producing a file")
            if (task.toVault) {
                // Never exported: the vault encrypts it now, or at the next unlock.
                progressStore.remove(id)
                notifications.cancel(id)
                vaultSaver.onDownloaded(id)
                return Result.success()
            }
            progressStore.setPhase(id, DownloadPhase.SAVING)
            notifications.updateProgress(id, task.title, progressStore.progress.value[id], task.toVault)
            val exported = exporter.export(file)
            val completed = dao.complete(
                id = id,
                from = DownloadStatus.RUNNABLE.map { it.name },
                uri = exported.uri,
                fileName = exported.displayName,
                size = exported.sizeBytes,
                now = System.currentTimeMillis(),
            ) > 0
            if (!completed) {
                // Paused or cancelled while saving. A resume finds the finished file and saves it again.
                runCatching { applicationContext.contentResolver.delete(exported.uri.toUri(), null, null) }
                return Result.success()
            }
            workspace.delete(id)
            progressStore.remove(id)
            notifications.showCompleted(id, task.title, exported)
            // History off (§6G): the row goes once the file is saved.
            if (!settings.historyEnabled.first()) dao.delete(id)
            return Result.success()
        } catch (e: YoutubeDLException) {
            return fail(task, summarize(e.message))
        } catch (e: ExportException) {
            return fail(task, e.message)
        } finally {
            wifiLock.release()
        }
    }

    /**
     * Experimental (§6I.4): video and audio download at the same time, each into the file name the
     * merge run expects, so the normal run afterwards only merges. Best effort: if a stream fails,
     * the normal run downloads it again from where it stopped. Stops (pause, cancel) still end the task.
     */
    private suspend fun downloadStreamsInParallel(
        task: DownloadTask,
        workspace: TaskWorkspace,
        infoJson: File,
        pair: Pair<String, String>,
        cookieFile: File?,
        useAria2c: Boolean,
    ) {
        val combined = ParallelProgress()
        coroutineScope {
            pair.toList().mapIndexed { index, formatId ->
                async {
                    val request = engine.newRequest()
                    request.addAll(DownloadCommand.streamOptions(formatId, workspace.tempDir(task.id).absolutePath, infoJson.absolutePath, useAria2c))
                    cookieFile?.let { request.addOption("--cookies", it.absolutePath) }
                    try {
                        engine.execute(request) { line ->
                            val event = YtDlpOutputParser.parse(line) as? YtDlpEvent.Progress ?: return@execute
                            progressStore.onEvent(task.id, combined.update(index, event))
                        }
                        true
                    } catch (e: YoutubeDLException) {
                        Log.w(TAG, "Parallel stream failed; the normal run continues it")
                        false
                    }
                }
            }.awaitAll()
        }
    }

    private fun buildDownloadRequest(
        task: DownloadTask,
        workspace: TaskWorkspace,
        infoJson: File?,
        useAria2c: Boolean,
        impersonate: Boolean,
        cookieFile: File?,
    ): YoutubeDLRequest? {
        val request = if (infoJson != null) {
            engine.newRequest()
        } else {
            engine.newRequest(MediaUrl.parse(task.url) ?: return null)
        }
        request.addAll(
            DownloadCommand.options(
                formatSelector = task.formatSelector,
                audioFormat = task.audioFormat,
                tempDir = workspace.tempDir(task.id).absolutePath,
                outputDir = workspace.outputDir(task.id).absolutePath,
                infoJsonPath = infoJson?.absolutePath,
                useAria2c = useAria2c,
                // SponsorBlock only knows YouTube videos.
                sponsorBlock = task.sponsorBlock && DownloadCommand.isYouTube(task.url),
                impersonate = impersonate,
            ),
        )
        cookieFile?.let { request.addOption("--cookies", it.absolutePath) }
        return request
    }

    private suspend fun runYtDlp(task: DownloadTask, request: YoutubeDLRequest, startStatus: DownloadStatus) {
        val events = Channel<YtDlpEvent>(Channel.UNLIMITED)
        coroutineScope {
            val consumer = launch {
                var status = startStatus
                var lastNotification = 0L
                for (event in events) {
                    progressStore.onEvent(task.id, event)
                    // Room gets each status change once.
                    val next = when {
                        event is YtDlpEvent.Progress && status == DownloadStatus.FETCHING -> DownloadStatus.DOWNLOADING
                        event == YtDlpEvent.Merging && status != DownloadStatus.MUXING -> DownloadStatus.MUXING
                        else -> null
                    }
                    if (next != null && dao.transition(task.id, listOf(status), next)) status = next
                    val now = System.currentTimeMillis()
                    if (event !is YtDlpEvent.Progress || now - lastNotification >= NOTIFICATION_INTERVAL_MS) {
                        lastNotification = now
                        notifications.updateProgress(task.id, task.title, progressStore.progress.value[task.id], task.toVault)
                    }
                }
            }
            try {
                engine.execute(request) { line -> YtDlpOutputParser.parse(line)?.let(events::trySend) }
            } finally {
                events.close()
            }
            consumer.join()
        }
    }

    /** Returns false, after pausing the task, if Android doesn't allow a foreground service now. */
    private suspend fun becomeForeground(task: DownloadTask): Boolean = try {
        setForeground(notifications.foregroundInfo(task.id, task.title, progressStore.progress.value[task.id], task.toVault))
        true
    } catch (e: IllegalStateException) {
        // ForegroundServiceStartNotAllowedException (API 31+): started from the background, or the
        // dataSync time limit is used up. Only the user can continue it (§5B).
        Log.w(TAG, "Could not start the foreground service", e)
        dao.transition(task.id, DownloadStatus.RUNNABLE, DownloadStatus.PAUSED)
        progressStore.remove(task.id)
        notifications.showNeedsResume(task.id, task.title, NotificationHelper.ResumeReason.BACKGROUND_START, task.toVault)
        false
    }

    private suspend fun onStopped(task: DownloadTask) {
        val id = task.id
        killProcesses(task)
        when {
            dao.get(id)?.status == DownloadStatus.CANCELED.name -> {
                workspaceOf(task).delete(id)
                progressStore.remove(id)
                notifications.cancel(id)
            }
            dao.get(id)?.status == DownloadStatus.PAUSED.name -> {
                progressStore.remove(id)
                notifications.cancel(id)
            }
            // The dataSync time limit exists only on Android 15+ (stopReason itself needs API 31).
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                stopReason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT -> {
                dao.transition(id, DownloadStatus.RUNNABLE, DownloadStatus.PAUSED)
                progressStore.remove(id)
                notifications.showNeedsResume(id, task.title, NotificationHelper.ResumeReason.TIME_LIMIT, task.toVault)
            }
            else -> {
                // Lost network or another system stop: WorkManager runs this work again later.
                dao.transition(id, DownloadStatus.RUNNABLE - DownloadStatus.QUEUED, DownloadStatus.QUEUED)
                progressStore.setPhase(id, DownloadPhase.WAITING)
            }
        }
    }

    private suspend fun fail(task: DownloadTask, message: String?): Result {
        // Never log raw yt-dlp error strings (may include URLs/IDs, rule 10), and keep vault Room rows generic (rule 9).
        Log.w(TAG, "Download failed (vault=${task.toVault})")
        val storedMessage = if (task.toVault) VAULT_DOWNLOAD_FAILED else message
        dao.transition(task.id, DownloadStatus.RUNNABLE, DownloadStatus.FAILED, error = storedMessage)
        progressStore.remove(task.id)
        notifications.cancel(task.id)
        notifications.showFailed(task.id, task.title, storedMessage, task.toVault)
        return Result.success()
    }

    private fun YoutubeDLRequest.addAll(options: List<DownloadCommand.Option>) {
        options.forEach { option -> option.value?.let { addOption(option.name, it) } ?: addOption(option.name) }
    }

    private fun killProcesses(task: DownloadTask) {
        val killed = killer.killProcessesMentioning(workspaceOf(task).processMarker(task.id))
        if (killed.isNotEmpty()) Log.i(TAG, "Stopped ${killed.size} leftover process(es)")
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        private const val TAG = "UfuqDownload"
        private const val INFO_JSON_MAX_AGE_MS = 3L * 60 * 60 * 1000
        private const val NOTIFICATION_INTERVAL_MS = 1_000L
        private const val MAX_ERROR_LENGTH = 500
        private const val VAULT_DOWNLOAD_FAILED = "Download failed"

        /** yt-dlp's last ERROR line, which says what went wrong, without the rest of its output. */
        fun summarize(output: String?): String {
            val lines = output.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
            val error = lines.lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()
            return (error ?: lines.lastOrNull() ?: "yt-dlp failed").take(MAX_ERROR_LENGTH)
        }
    }
}
