package io.github.nawat_org.ufuq.data.repository

import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.github.nawat_org.ufuq.data.engine.ProcessTreeKiller
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskDao
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskEntity
import io.github.nawat_org.ufuq.data.local.db.transition
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.storage.TaskWorkspace
import io.github.nawat_org.ufuq.di.VaultWorkspace
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import io.github.nawat_org.ufuq.domain.model.DownloadRequest
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import io.github.nawat_org.ufuq.worker.DownloadWorker
import io.github.nawat_org.ufuq.worker.NotificationHelper
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One WorkManager job per task, named after it, so a task never runs twice at once. */
@Singleton
class DownloadRepositoryImpl @Inject constructor(
    private val dao: DownloadTaskDao,
    private val workManager: WorkManager,
    private val workspace: TaskWorkspace,
    @param:VaultWorkspace private val vaultWorkspace: TaskWorkspace,
    private val settings: SettingsStore,
    private val progressStore: InMemoryProgressStore,
    private val notifications: NotificationHelper,
    private val killer: ProcessTreeKiller,
) : DownloadRepository {

    override val tasks: Flow<List<DownloadTask>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override val progress: StateFlow<Map<String, DownloadProgress>> = progressStore.progress

    override suspend fun enqueue(request: DownloadRequest): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val workspace = workspaceFor(request.toVault)
        dao.insert(
            DownloadTaskEntity(
                id = id,
                url = request.url.value,
                // Vault rows are generic (§6H.5); the title waits in the internal task folder.
                title = if (request.toVault) "" else request.title,
                thumbnailUrl = request.thumbnailUrl.takeUnless { request.toVault },
                formatSelector = request.formatSelector,
                audioFormat = request.audioFormat?.name,
                status = DownloadStatus.QUEUED.name,
                createdAt = now,
                updatedAt = now,
                toVault = request.toVault,
                sponsorBlock = request.sponsorBlock,
            ),
        )
        workspace.create(id)
        if (request.toVault) workspace.titleFile(id).writeText(request.title)
        request.infoJson?.let { json ->
            // The worker judges freshness by the file time, so give it the extraction time, not now:
            // a result may have waited in the extraction cache before the user tapped Download.
            workspace.infoJson(id).apply {
                writeText(json)
                request.infoJsonExtractedAtMillis?.let(::setLastModified)
            }
        }
        schedule(id)
        id
    }

    override suspend fun pause(taskId: String): Boolean {
        if (!dao.transition(taskId, DownloadStatus.RUNNABLE, DownloadStatus.PAUSED)) return false
        workManager.cancelUniqueWork(workName(taskId))
        return true
    }

    override suspend fun resume(taskId: String): Boolean {
        if (!dao.transition(taskId, listOf(DownloadStatus.PAUSED, DownloadStatus.FAILED), DownloadStatus.QUEUED)) return false
        notifications.cancel(taskId)
        schedule(taskId)
        return true
    }

    override suspend fun cancel(taskId: String): Boolean {
        val cancellable = DownloadStatus.KEEPS_FILES + DownloadStatus.FAILED
        val toVault = dao.get(taskId)?.toVault ?: return false
        if (!dao.transition(taskId, cancellable, DownloadStatus.CANCELED)) return false
        val workspace = workspaceFor(toVault)
        workManager.cancelUniqueWork(workName(taskId))
        // Delete only after the worker and its processes have stopped writing.
        withTimeoutOrNull(WORKER_STOP_TIMEOUT_MS) {
            workManager.getWorkInfosForUniqueWorkFlow(workName(taskId)).first { infos -> infos.all { it.state.isFinished } }
        }
        withContext(Dispatchers.IO) {
            killer.killProcessesMentioning(workspace.processMarker(taskId))
            workspace.delete(taskId)
        }
        progressStore.remove(taskId)
        notifications.cancel(taskId)
        // Vault rows go at once (§6H.5); others only when history is off (§6G).
        if (toVault || !settings.historyEnabled.first()) dao.delete(taskId)
        return true
    }

    private fun workspaceFor(toVault: Boolean) = if (toVault) vaultWorkspace else workspace

    private fun schedule(taskId: String) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            // WorkManager stops the download when the network goes and restarts it when it returns (§6I.8).
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .addTag(WORK_TAG)
            .build()
        workManager.enqueueUniqueWork(workName(taskId), ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        const val WORK_TAG = "download"
        private const val WORKER_STOP_TIMEOUT_MS = 10_000L

        fun workName(taskId: String) = "download-$taskId"
    }
}
