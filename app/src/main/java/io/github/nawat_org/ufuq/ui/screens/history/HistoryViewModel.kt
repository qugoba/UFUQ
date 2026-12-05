package io.github.nawat_org.ufuq.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nawat_org.ufuq.domain.model.DownloadOptionsBuilder
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class HistoryFilter { ALL, VIDEO, AUDIO }

data class HistoryItem(val task: DownloadTask, val isAudio: Boolean)

data class HistoryUiState(
    /** Null until the first list arrives, so the empty state doesn't flash on open. */
    val items: List<HistoryItem>? = null,
    /** Whether any completed download exists at all, to tell "no history" from "no match". */
    val hasAny: Boolean = false,
)

/** History (DESIGN_BRIEF §7C.5): completed downloads, searchable and filtered by kind. */
@HiltViewModel
class HistoryViewModel @Inject constructor(downloads: DownloadRepository) : ViewModel() {

    private val queryState = MutableStateFlow("")
    val query: StateFlow<String> = queryState.asStateFlow()

    private val filterState = MutableStateFlow(HistoryFilter.ALL)
    val filter: StateFlow<HistoryFilter> = filterState.asStateFlow()

    val uiState: StateFlow<HistoryUiState> =
        combine(downloads.tasks, queryState, filterState) { tasks, query, filter ->
            val completed = completedItems(tasks)
            HistoryUiState(items = filterItems(completed, query, filter), hasAny = completed.isNotEmpty())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    fun onQueryChange(text: String) {
        queryState.value = text
    }

    fun onFilterChange(filter: HistoryFilter) {
        filterState.value = filter
    }

    companion object {
        /** Completed tasks with a saved file, newest first (the repository's order). */
        fun completedItems(tasks: List<DownloadTask>): List<HistoryItem> =
            tasks.filter { it.status == DownloadStatus.COMPLETED && it.outputUri != null }
                .map { HistoryItem(it, isAudio(it)) }

        fun filterItems(items: List<HistoryItem>, query: String, filter: HistoryFilter): List<HistoryItem> {
            val words = query.trim()
            return items.filter { item ->
                val kindMatches = when (filter) {
                    HistoryFilter.ALL -> true
                    HistoryFilter.VIDEO -> !item.isAudio
                    HistoryFilter.AUDIO -> item.isAudio
                }
                kindMatches && (words.isEmpty() || item.task.title.contains(words, ignoreCase = true))
            }
        }

        // From what was chosen, not the file type: an original-audio download can be a .webm file.
        private fun isAudio(task: DownloadTask) = task.audioFormat != null || DownloadOptionsBuilder.isAudioSelector(task.formatSelector)
    }
}
