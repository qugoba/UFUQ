package io.github.nawat_org.ufuq.ui.screens.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import io.github.nawat_org.ufuq.domain.usecase.PauseResumeUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class QueueItem(val task: DownloadTask, val progress: DownloadProgress?)

/** The download queue (DESIGN_BRIEF §7C.4): unfinished and failed tasks with live progress. */
@HiltViewModel
class DownloadsViewModel @Inject constructor(
    downloads: DownloadRepository,
    private val actions: PauseResumeUseCase,
) : ViewModel() {

    /** Null until the first list arrives, so the empty state doesn't flash on open. */
    val items: StateFlow<List<QueueItem>?> =
        combine(downloads.tasks, downloads.progress, ::queueItems)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun pause(taskId: String) {
        viewModelScope.launch { actions.pause(taskId) }
    }

    /** Resumes a paused task, or retries a failed one (§6C). */
    fun resume(taskId: String) {
        viewModelScope.launch { actions.resume(taskId) }
    }

    fun cancel(taskId: String) {
        viewModelScope.launch { actions.cancel(taskId) }
    }

    companion object {
        /** Completed and canceled tasks belong to History, not the queue. */
        val QUEUE_STATUSES = DownloadStatus.KEEPS_FILES + DownloadStatus.FAILED

        fun queueItems(tasks: List<DownloadTask>, progress: Map<String, DownloadProgress>): List<QueueItem> =
            tasks.filter { it.status in QUEUE_STATUSES }.map { QueueItem(it, progress[it.id]) }
    }
}
