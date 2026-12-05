package io.github.nawat_org.ufuq.ui.share

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nawat_org.ufuq.data.vault.VaultManager
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.usecase.EnqueueDownloadUseCase
import io.github.nawat_org.ufuq.domain.usecase.PrefetchMediaInfoUseCase
import io.github.nawat_org.ufuq.ui.screens.home.PickerLoader
import io.github.nawat_org.ufuq.ui.screens.home.PickerState
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ShareUiState(
    val picker: PickerState = PickerState.Loading,
    val isEnqueueing: Boolean = false,
    /** The vault is set up, so the picker offers "Save to encrypted vault". */
    val vaultAvailable: Boolean = false,
)

/** A download waiting for the notification-permission answer. */
data class PendingDownload(val formatSelector: String, val audioFormat: AudioFormat?, val toVault: Boolean)

sealed interface ShareEvent {
    data object Enqueued : ShareEvent
    data object EnqueueFailed : ShareEvent
}

/** The share sheet (Phase 4): the format picker for a link shared from another app. */
@HiltViewModel
class ShareViewModel @Inject constructor(
    private val prefetchMediaInfo: PrefetchMediaInfoUseCase,
    private val pickerLoader: PickerLoader,
    private val enqueueDownload: EnqueueDownloadUseCase,
    vault: VaultManager,
) : ViewModel() {

    private val state = MutableStateFlow(ShareUiState())
    val uiState: StateFlow<ShareUiState> = combine(state, vault.state) { ui, vaultState ->
        ui.copy(vaultAvailable = vaultState == VaultState.LOCKED || vaultState == VaultState.UNLOCKED)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ShareUiState())

    private val events = Channel<ShareEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    /** The shared link, once [start] found one. */
    var url: MediaUrl? = null
        private set
    private var started = false
    private var pickerJob: Job? = null

    var pendingDownload: PendingDownload? = null

    /**
     * Finds the link in [sharedText] and starts extracting it at once (§6I.2). Returns false when
     * there is no http(s) link. Calls after the first (configuration changes) change nothing.
     */
    fun start(sharedText: String?): Boolean {
        if (!started) {
            started = true
            url = sharedText?.let(MediaUrl::find)?.also {
                prefetchMediaInfo(it.value)
                loadPicker()
            }
        }
        return url != null
    }

    fun retry() = loadPicker()

    private fun loadPicker() {
        val url = url ?: return
        pickerJob?.cancel()
        state.update { it.copy(picker = PickerState.Loading) }
        pickerJob = viewModelScope.launch {
            val picker = pickerLoader.load(url)
            state.update { it.copy(picker = picker) }
        }
    }

    fun download(formatSelector: String, audioFormat: AudioFormat?, toVault: Boolean) {
        val loaded = state.value.picker as? PickerState.Loaded ?: return
        if (state.value.isEnqueueing) return
        state.update { it.copy(isEnqueueing = true) }
        viewModelScope.launch {
            try {
                enqueueDownload(loaded.media, formatSelector, audioFormat, toVault)
                events.send(ShareEvent.Enqueued)
            } catch (_: MediaExtractionException) {
                events.send(ShareEvent.EnqueueFailed)
            } finally {
                state.update { it.copy(isEnqueueing = false) }
            }
        }
    }
}
