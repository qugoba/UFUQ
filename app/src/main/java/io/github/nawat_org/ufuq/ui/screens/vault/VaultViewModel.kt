package io.github.nawat_org.ufuq.ui.screens.vault

import android.content.IntentSender
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nawat_org.ufuq.data.storage.MediaExporter
import io.github.nawat_org.ufuq.data.vault.MoveInResult
import io.github.nawat_org.ufuq.data.vault.VaultItem
import io.github.nawat_org.ufuq.data.vault.VaultManager
import io.github.nawat_org.ufuq.data.vault.VaultOutcome
import io.github.nawat_org.ufuq.data.vault.VaultSaver
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.data.vault.VaultUnlockMethod
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import io.github.nawat_org.ufuq.ui.screens.history.HistoryFilter
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VaultUiState(
    val state: VaultState = VaultState.NOT_SET_UP,
    /** Filtered, newest first. */
    val items: List<VaultItem> = emptyList(),
    val hasAny: Boolean = false,
    val filter: HistoryFilter = HistoryFilter.ALL,
    /** Vault downloads waiting to be encrypted (§6H.5). */
    val pendingCount: Int = 0,
    /** Setting up, unlocking or moving a file in. */
    val isBusy: Boolean = false,
    /** How the vault opens; null before it is set up. */
    val method: VaultUnlockMethod? = null,
)

enum class VaultMessage {
    SET_UP_FAILED,
    UNLOCK_FAILED,
    USE_DEVICE_CREDENTIAL,
    EXPORTED,
    EXPORT_FAILED,
    TAKE_OUT_FAILED,
    WRONG_PIN,
    WRONG_PASSWORD,
    MOVED_IN,
    ORIGINAL_KEPT,
    MOVE_FAILED,
    DELETE_FAILED,
}

sealed interface VaultEvent {
    data object Authenticate : VaultEvent
    class Message(val message: VaultMessage) : VaultEvent
    class AskToDeleteOriginal(val request: IntentSender) : VaultEvent

    /** Too many wrong PINs or passwords. */
    class Wait(val seconds: Long) : VaultEvent

    /** Taken out of the vault into [folder]. */
    class TakenOut(val folder: String) : VaultEvent
}

/** The Vault tab (SPEC §6H, DESIGN_BRIEF §7C, Stitch 08 and 09). */
@HiltViewModel
class VaultViewModel @Inject constructor(
    private val vault: VaultManager,
    private val saver: VaultSaver,
    downloads: DownloadRepository,
) : ViewModel() {

    private val filterState = MutableStateFlow(HistoryFilter.ALL)
    private val busyState = MutableStateFlow(false)

    private val pendingCount = downloads.tasks.map { tasks ->
        tasks.count { it.toVault && it.status in WAITING_FOR_VAULT }
    }

    val uiState: StateFlow<VaultUiState> =
        combine(vault.state, vault.items, filterState, pendingCount, combine(busyState, vault.method, ::Pair)) { state, items, filter, pending, (busy, method) ->
            VaultUiState(
                state = state,
                items = filterItems(items, filter),
                hasAny = items.isNotEmpty(),
                filter = filter,
                pendingCount = pending,
                isBusy = busy,
                method = method,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VaultUiState(state = vault.state.value, method = vault.method.value))

    private val events = Channel<VaultEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    /** Decrypted thumbnails, in memory only and dropped on lock. */
    private val thumbnailState = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    val thumbnails: StateFlow<Map<String, ImageBitmap>> = thumbnailState.asStateFlow()
    private val requested = HashSet<String>()

    init {
        viewModelScope.launch {
            vault.state.collect { state ->
                if (state != VaultState.UNLOCKED) {
                    requested.clear()
                    thumbnailState.value = emptyMap()
                }
            }
        }
    }

    fun onFilterChange(filter: HistoryFilter) {
        filterState.value = filter
    }

    /** Biometric step 1 of setting up: create the Keystore key, then the screen asks the user to authenticate. */
    fun startSetUp() = busy {
        if (vault.prepareBiometric() == VaultOutcome.SUCCESS) {
            events.send(VaultEvent.Authenticate)
        } else {
            events.send(VaultEvent.Message(VaultMessage.SET_UP_FAILED))
        }
    }

    fun finishSetUp() = busy {
        val outcome = vault.finishSetUp()
        if (outcome != VaultOutcome.SUCCESS) events.send(VaultEvent.Message(messageFor(outcome, VaultMessage.SET_UP_FAILED)))
    }

    /** Sets the vault up with its own PIN or password. */
    fun setUpWithSecret(method: VaultUnlockMethod, secret: String) = busy {
        val bytes = secret.encodeToByteArray()
        val outcome = try {
            vault.setUpWithSecret(method, bytes)
        } finally {
            bytes.fill(0)
        }
        if (outcome != VaultOutcome.SUCCESS) events.send(VaultEvent.Message(VaultMessage.SET_UP_FAILED))
    }

    /** Right after the user authenticated. */
    fun unlock() = busy {
        val outcome = vault.unlock()
        if (outcome != VaultOutcome.SUCCESS) events.send(VaultEvent.Message(messageFor(outcome, VaultMessage.UNLOCK_FAILED)))
    }

    /** Unlocks with the vault's own PIN or password. */
    fun unlockWithSecret(secret: String) = busy {
        val bytes = secret.encodeToByteArray()
        val outcome = try {
            vault.unlockWithSecret(bytes)
        } finally {
            bytes.fill(0)
        }
        when (outcome) {
            VaultOutcome.SUCCESS -> Unit
            VaultOutcome.WRONG_SECRET -> events.send(
                VaultEvent.Message(if (vault.method.value == VaultUnlockMethod.PIN) VaultMessage.WRONG_PIN else VaultMessage.WRONG_PASSWORD),
            )
            VaultOutcome.TOO_MANY_ATTEMPTS -> events.send(VaultEvent.Wait(waitSeconds(vault.retryAfterMs())))
            else -> events.send(VaultEvent.Message(messageFor(outcome, VaultMessage.UNLOCK_FAILED)))
        }
    }

    fun lock() = vault.lock()

    fun reset() = busy { vault.reset() }

    /** See [VaultManager.holdOpen]: while the file picker is open, auto-lock waits. */
    fun holdOpen(): () -> Unit = vault.holdOpen()

    fun moveIn(uri: Uri) = busy {
        val message = when (val result = saver.moveIn(uri, title = null)) {
            MoveInResult.Done -> VaultMessage.MOVED_IN
            MoveInResult.OriginalKept -> VaultMessage.ORIGINAL_KEPT
            is MoveInResult.NeedsDeletePermission -> {
                events.send(VaultEvent.AskToDeleteOriginal(result.request))
                null
            }
            MoveInResult.Locked, MoveInResult.Failed -> VaultMessage.MOVE_FAILED
        }
        message?.let { events.send(VaultEvent.Message(it)) }
    }

    /** A copy to Download/Ufuq; the file stays in the vault. */
    fun export(item: VaultItem) {
        viewModelScope.launch {
            val message = try {
                saver.export(item)
                VaultMessage.EXPORTED
            } catch (e: IOException) {
                VaultMessage.EXPORT_FAILED
            }
            events.send(VaultEvent.Message(message))
        }
    }

    /** Back where it came from, out of the vault (§6H.8). */
    fun takeOut(item: VaultItem) = busy {
        try {
            events.send(VaultEvent.TakenOut(saver.takeOut(item).folder))
        } catch (e: IOException) {
            events.send(VaultEvent.Message(VaultMessage.TAKE_OUT_FAILED))
        }
    }

    fun delete(item: VaultItem) {
        viewModelScope.launch {
            try {
                vault.remove(item.id)
            } catch (e: IOException) {
                events.send(VaultEvent.Message(VaultMessage.DELETE_FAILED))
            }
        }
    }

    fun loadThumbnail(item: VaultItem) {
        if (!item.hasThumbnail || !requested.add(item.id)) return
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                vault.thumbnail(item.id)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
            } ?: return@launch
            if (vault.state.value == VaultState.UNLOCKED) thumbnailState.update { it + (item.id to bitmap) }
        }
    }

    private fun busy(block: suspend () -> Unit) {
        if (busyState.value) return
        busyState.value = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                busyState.value = false
            }
        }
    }

    companion object {
        private val WAITING_FOR_VAULT = setOf(DownloadStatus.PENDING_VAULT_ENCRYPTION, DownloadStatus.ENCRYPTING)

        fun filterItems(items: List<VaultItem>, filter: HistoryFilter): List<VaultItem> = when (filter) {
            HistoryFilter.ALL -> items
            HistoryFilter.VIDEO -> items.filterNot { it.isAudio }
            HistoryFilter.AUDIO -> items.filter { it.isAudio }
        }

        /** Rounded up, so "0 s" never shows while a wait remains. */
        fun waitSeconds(ms: Long): Long = (ms + 999) / 1000

        /** Where a taken-out file will go, as the user reads it ("Download/Ufuq"). */
        fun destinationOf(item: VaultItem): String =
            (item.origin?.folder?.let(MediaExporter::normalizeFolder) ?: MediaExporter.DEFAULT_FOLDER).trimEnd('/')

        private fun messageFor(outcome: VaultOutcome, failure: VaultMessage) = when (outcome) {
            // A weak biometric below Android 11 doesn't unlock the Keystore key; the PIN does.
            VaultOutcome.NEEDS_AUTHENTICATION -> VaultMessage.USE_DEVICE_CREDENTIAL
            else -> failure
        }
    }
}
