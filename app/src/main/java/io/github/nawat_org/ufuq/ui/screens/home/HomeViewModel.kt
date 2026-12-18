package io.github.nawat_org.ufuq.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.vault.VaultManager
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.domain.model.DownloadOptions
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.model.PlaylistInfo
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import io.github.nawat_org.ufuq.domain.usecase.EnqueueDownloadUseCase
import io.github.nawat_org.ufuq.domain.usecase.PrefetchMediaInfoUseCase
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecentDownload(val task: DownloadTask, val progress: DownloadProgress?)

sealed interface PickerState {
    data object Hidden : PickerState
    /** Extraction is running. [site] and [thumbnailUrl] are instant; [title]/[uploader] arrive via fast preview. */
    data class Loading(
        val site: String? = null,
        val thumbnailUrl: String? = null,
        val title: String? = null,
        val uploader: String? = null,
    ) : PickerState

    /**
     * [videoIndex] and [audioIndex] are the options selected first, from the default settings.
     * [offerSponsorBlock] is true for YouTube; [sponsorBlock] is the switch's first state.
     */
    data class Loaded(
        val media: ExtractedMedia,
        val options: DownloadOptions,
        val videoIndex: Int = 0,
        val audioIndex: Int = 0,
        val offerSponsorBlock: Boolean = false,
        val sponsorBlock: Boolean = false,
    ) : PickerState

    /** A playlist link: pick entries, then one quality for all (Phase 5). Indexes into [PlaylistFormats]. */
    data class Playlist(
        val media: ExtractedMedia,
        val playlist: PlaylistInfo,
        val heightIndex: Int = 0,
        val audioIndex: Int = 0,
        val offerSponsorBlock: Boolean = false,
        val sponsorBlock: Boolean = false,
    ) : PickerState

    /** [loginSite] is set when the site wants a login (SPEC §6F.4): the picker offers to add cookies. */
    data class Failed(val details: String, val loginSite: String? = null) : PickerState
}

/** What the picker's Download button asks for. */
data class DownloadChoice(
    val formatSelector: String,
    val audioFormat: AudioFormat?,
    val toVault: Boolean = false,
    val sponsorBlock: Boolean = false,
)

data class HomeUiState(
    val url: String = "",
    val isValidUrl: Boolean = false,
    /** A link found in the clipboard, or [CLIPBOARD_UNREAD] when Android only says it looks like one. */
    val clipboardLink: String? = null,
    val picker: PickerState = PickerState.Hidden,
    val isEnqueueing: Boolean = false,
    /** The vault is set up, so the picker offers "Save to encrypted vault". */
    val vaultAvailable: Boolean = false,
) {
    companion object {
        const val CLIPBOARD_UNREAD = ""
    }
}

sealed interface HomeEvent {
    data object Enqueued : HomeEvent
    class PlaylistEnqueued(val count: Int) : HomeEvent
    data class EnqueueFailed(val details: String) : HomeEvent
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val prefetchMediaInfo: PrefetchMediaInfoUseCase,
    private val pickerLoader: PickerLoader,
    private val enqueueDownload: EnqueueDownloadUseCase,
    downloads: DownloadRepository,
    private val settings: SettingsStore,
    vault: VaultManager,
) : ViewModel() {

    private val state = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = combine(state, vault.state) { ui, vaultState ->
        ui.copy(vaultAvailable = vaultState == VaultState.LOCKED || vaultState == VaultState.UNLOCKED)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState())

    private val events = Channel<HomeEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    val recentDownloads: StateFlow<List<RecentDownload>> =
        // Hidden while history is paused (§6G).
        combine(downloads.tasks, downloads.progress, settings.historyEnabled) { tasks, progress, historyEnabled ->
            if (historyEnabled) tasks.take(RECENT_COUNT).map { RecentDownload(it, progress[it.id]) } else emptyList()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var prefetchJob: Job? = null
    private var pickerJob: Job? = null

    /** Typing: start extracting once the text contains a valid URL for a moment (§6I.2). */
    fun onUrlChange(text: String) {
        val url = MediaUrl.find(text)
        state.update { it.copy(url = text, isValidUrl = url != null) }
        prefetchJob?.cancel()
        if (url != null) {
            prefetchJob = viewModelScope.launch {
                delay(TYPING_PAUSE_MS)
                prefetchMediaInfo(url.value)
            }
        }
    }

    /** Paste and share: extract the clean URL from text like "Title https://…" and prefetch at once. */
    fun onUrlPasted(text: String) {
        prefetchJob?.cancel()
        val url = prefetchMediaInfo(text)
        state.update { it.copy(url = url?.value ?: text.trim(), isValidUrl = url != null) }
    }

    /**
     * Called when the app gets focus. [text] is null when Android only reported that the clipboard
     * probably holds a link (API 31+, read on tap to avoid the clipboard-access notice).
     */
    fun onClipboardChecked(text: String?, looksLikeLink: Boolean) {
        val link = when {
            text != null -> MediaUrl.find(text)?.value
            looksLikeLink -> HomeUiState.CLIPBOARD_UNREAD
            else -> null
        }
        if (link == state.value.url) return
        state.update { it.copy(clipboardLink = link) }
        // The link is already read, so extract it now; the user will most likely use it.
        if (!link.isNullOrEmpty()) prefetchMediaInfo(link)
    }

    fun onClipboardLinkUsed(text: String?) {
        state.update { it.copy(clipboardLink = null) }
        if (text != null) {
            onUrlPasted(text)
            if (state.value.isValidUrl) openPicker()
        }
    }

    fun dismissClipboardLink() = state.update { it.copy(clipboardLink = null) }

    fun openPicker() {
        val url = MediaUrl.find(state.value.url) ?: return
        pickerJob?.cancel()
        val initialLoading = LinkPreview.loading(url.value)
        state.update { it.copy(url = url.value, isValidUrl = true, picker = initialLoading) }
        pickerJob = viewModelScope.launch {
            val previewJob = launch {
                val quick = LinkPreview.fetchQuickMetadata(url.value) ?: return@launch
                state.update { current ->
                    val loading = current.picker as? PickerState.Loading ?: return@update current
                    current.copy(picker = loading.copy(title = quick.title, uploader = quick.uploader))
                }
            }
            val picker = pickerLoader.load(url)
            previewJob.cancel()
            state.update { it.copy(picker = picker) }
        }
    }

    /** "Open app" in the share sheet: show the shared link with its picker (already extracting). */
    fun onSharedUrl(text: String) {
        onUrlPasted(text)
        if (state.value.isValidUrl) openPicker()
    }

    /** Closing the sheet stops waiting, not the extraction: the result stays cached for later. */
    fun closePicker() {
        pickerJob?.cancel()
        state.update { it.copy(picker = PickerState.Hidden) }
    }

    fun download(choice: DownloadChoice) {
        val loaded = state.value.picker as? PickerState.Loaded ?: return
        if (state.value.isEnqueueing) return
        state.update { it.copy(isEnqueueing = true) }
        viewModelScope.launch {
            try {
                enqueueDownload(loaded.media, choice.formatSelector, choice.audioFormat, choice.toVault, choice.sponsorBlock)
                if (loaded.offerSponsorBlock) settings.setSponsorBlock(choice.sponsorBlock)
                state.update { it.copy(picker = PickerState.Hidden, url = "", isValidUrl = false) }
                events.send(HomeEvent.Enqueued)
            } catch (e: MediaExtractionException) {
                events.send(HomeEvent.EnqueueFailed(e.message.orEmpty()))
            } finally {
                state.update { it.copy(isEnqueueing = false) }
            }
        }
    }

    /** Queues the playlist entries at [indexes], each as its own download. */
    fun downloadPlaylist(indexes: List<Int>, choice: DownloadChoice) {
        val picker = state.value.picker as? PickerState.Playlist ?: return
        if (state.value.isEnqueueing || indexes.isEmpty()) return
        state.update { it.copy(isEnqueueing = true) }
        viewModelScope.launch {
            try {
                val entries = indexes.mapNotNull(picker.playlist.entries::getOrNull)
                val count = enqueueDownload.playlist(picker.media, entries, choice.formatSelector, choice.audioFormat, choice.toVault, choice.sponsorBlock)
                if (picker.offerSponsorBlock) settings.setSponsorBlock(choice.sponsorBlock)
                state.update { it.copy(picker = PickerState.Hidden, url = "", isValidUrl = false) }
                events.send(HomeEvent.PlaylistEnqueued(count))
            } catch (e: MediaExtractionException) {
                events.send(HomeEvent.EnqueueFailed(e.message.orEmpty()))
            } finally {
                state.update { it.copy(isEnqueueing = false) }
            }
        }
    }

    private companion object {
        const val RECENT_COUNT = 3
        const val TYPING_PAUSE_MS = 400L
    }
}
