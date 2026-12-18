package io.github.nawat_org.ufuq.ui.screens.history

import android.content.IntentSender
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.repository.HistoryCleaner
import io.github.nawat_org.ufuq.data.vault.MoveInResult
import io.github.nawat_org.ufuq.data.vault.VaultSaver
import io.github.nawat_org.ufuq.data.vault.VaultManager
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.domain.model.DownloadOptionsBuilder
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HistoryFilter { ALL, VIDEO, AUDIO }

data class HistoryItem(val task: DownloadTask, val isAudio: Boolean)

data class HistoryUiState(
    /** Null until the first list arrives, so the empty state doesn't flash on open. */
    val items: List<HistoryItem>? = null,
    /** Whether any completed download exists at all, to tell "no history" from "no match". */
    val hasAny: Boolean = false,
    /** "History is paused" (§6G). */
    val isPaused: Boolean = false,
    /** The vault is set up, so items offer "Move to vault" (§6H.1). */
    val vaultAvailable: Boolean = false,
)

sealed interface HistoryEvent {
    data object MovedToVault : HistoryEvent
    data object OriginalKept : HistoryEvent
    class AskToDeleteOriginal(val request: IntentSender) : HistoryEvent
    data object VaultLocked : HistoryEvent
    data object MoveFailed : HistoryEvent
    data object FileKept : HistoryEvent
}

/** History (DESIGN_BRIEF §7C.5): completed downloads, searchable and filtered by kind. */
@HiltViewModel
class HistoryViewModel @Inject constructor(
    downloads: DownloadRepository,
    private val settings: SettingsStore,
    private val cleaner: HistoryCleaner,
    private val vaultSaver: VaultSaver,
    vault: VaultManager,
) : ViewModel() {

    private val events = Channel<HistoryEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    /** Set while a file is being encrypted, so it can't be moved twice. */
    private val movingState = MutableStateFlow<String?>(null)
    val moving: StateFlow<String?> = movingState.asStateFlow()

    private val queryState = MutableStateFlow("")
    val query: StateFlow<String> = queryState.asStateFlow()

    private val filterState = MutableStateFlow(HistoryFilter.ALL)
    val filter: StateFlow<HistoryFilter> = filterState.asStateFlow()

    val uiState: StateFlow<HistoryUiState> =
        combine(downloads.tasks, queryState, filterState, settings.historyEnabled, vault.state) { tasks, query, filter, enabled, vaultState ->
            val completed = completedItems(tasks)
            HistoryUiState(
                items = filterItems(completed, query, filter),
                hasAny = completed.isNotEmpty(),
                isPaused = !enabled,
                vaultAvailable = vaultState == VaultState.LOCKED || vaultState == VaultState.UNLOCKED,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    fun onQueryChange(text: String) {
        queryState.value = text
    }

    fun onFilterChange(filter: HistoryFilter) {
        filterState.value = filter
    }

    fun enableHistory() {
        viewModelScope.launch { settings.setHistoryEnabled(true) }
    }

    fun delete(task: DownloadTask, deleteFile: Boolean) {
        viewModelScope.launch {
            if (!cleaner.delete(task.id, deleteFile)) events.send(HistoryEvent.FileKept)
        }
    }

    /** "Move to vault" (§6H.6): encrypt, delete the original, and drop the History row. */
    fun moveToVault(task: DownloadTask) {
        val uri = task.outputUri?.toUri() ?: return
        if (movingState.value != null) return
        movingState.value = task.id
        viewModelScope.launch {
            try {
                val result = vaultSaver.moveIn(uri, task.title, history = task)
                // Once the file is in the vault, History no longer lists it, whatever happens to the original.
                if (result !is MoveInResult.Locked && result !is MoveInResult.Failed) cleaner.removeRow(task.id)
                events.send(
                    when (result) {
                        MoveInResult.Done -> HistoryEvent.MovedToVault
                        MoveInResult.OriginalKept -> HistoryEvent.OriginalKept
                        is MoveInResult.NeedsDeletePermission -> HistoryEvent.AskToDeleteOriginal(result.request)
                        MoveInResult.Locked -> HistoryEvent.VaultLocked
                        MoveInResult.Failed -> HistoryEvent.MoveFailed
                    },
                )
            } finally {
                movingState.value = null
            }
        }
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
