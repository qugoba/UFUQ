package io.github.nawat_org.ufuq.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nawat_org.ufuq.data.cookies.CookieStore
import io.github.nawat_org.ufuq.data.engine.EngineUpdateResult
import io.github.nawat_org.ufuq.data.engine.EngineUpdateScheduler
import io.github.nawat_org.ufuq.data.engine.YoutubeDLWrapper
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.local.prefs.ThemeMode
import io.github.nawat_org.ufuq.data.local.prefs.VaultAutoLock
import io.github.nawat_org.ufuq.data.repository.HistoryCleaner
import io.github.nawat_org.ufuq.data.vault.VaultManager
import io.github.nawat_org.ufuq.data.vault.VaultOutcome
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.data.vault.VaultUnlockMethod
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.ui.components.clearThumbnailCache
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val defaultHeight: Int? = null,
    val defaultAudio: AudioFormat? = null,
    val concurrentDownloads: Int = SettingsStore.DEFAULT_CONCURRENT_DOWNLOADS,
    val autoUpdateEngine: Boolean = true,
    val useAria2c: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val historyEnabled: Boolean = true,
    val vaultAutoLock: VaultAutoLock = VaultAutoLock.IMMEDIATELY,
    val parallelStreams: Boolean = false,
    /** Sites with cookies (§6F.4). */
    val cookieSites: Int = 0,
)

data class EngineState(val version: String? = null, val isUpdating: Boolean = false)

/** The vault as Settings shows it: its state and how it opens. */
data class VaultSettings(
    val state: VaultState = VaultState.NOT_SET_UP,
    val method: VaultUnlockMethod? = null,
    val isChanging: Boolean = false,
)

enum class SettingsMessage { UPDATED, UP_TO_DATE, FAILED, HISTORY_CLEARED, VAULT_METHOD_CHANGED, VAULT_METHOD_FAILED }

/** Settings (DESIGN_BRIEF §7C.6): download defaults, engine, privacy and appearance. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsStore,
    private val engine: YoutubeDLWrapper,
    private val updater: EngineUpdateScheduler,
    private val historyCleaner: HistoryCleaner,
    private val cookies: CookieStore,
    private val vault: VaultManager,
) : ViewModel() {

    private val downloadSettings = combine(
        settings.defaultVideoHeight,
        settings.defaultAudioFormat,
        settings.maxConcurrentDownloads,
    ) { height, audio, concurrent -> Triple(height, audio, concurrent) }

    private val otherSettings = combine(
        settings.autoUpdateEngine,
        settings.useAria2c,
        settings.themeMode,
        settings.dynamicColor,
    ) { autoUpdate, aria2c, theme, dynamic -> SettingsUiState(autoUpdateEngine = autoUpdate, useAria2c = aria2c, themeMode = theme, dynamicColor = dynamic) }

    private val privacySettings = combine(settings.historyEnabled, settings.vaultAutoLock) { history, autoLock -> history to autoLock }

    private val advancedSettings = combine(settings.parallelStreams, cookies.profiles) { parallel, profiles -> parallel to profiles.size }

    val uiState: StateFlow<SettingsUiState> =
        combine(downloadSettings, otherSettings, privacySettings, advancedSettings) { (height, audio, concurrent), other, (history, autoLock), (parallel, sites) ->
            other.copy(
                defaultHeight = height,
                defaultAudio = audio,
                concurrentDownloads = concurrent,
                historyEnabled = history,
                vaultAutoLock = autoLock,
                parallelStreams = parallel,
                cookieSites = sites,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    private val changingVault = MutableStateFlow(false)
    val vaultUiState: StateFlow<VaultSettings> = combine(vault.state, vault.method, changingVault, ::VaultSettings)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VaultSettings(vault.state.value, vault.method.value))

    private val vaultAuthentication = Channel<Unit>(Channel.BUFFERED)

    /** The screen asks the user to authenticate, then calls [finishBiometric]. */
    val vaultAuthenticationFlow = vaultAuthentication.receiveAsFlow()

    private val engineState = MutableStateFlow(EngineState())
    val engineUiState: StateFlow<EngineState> = engineState.asStateFlow()

    private val messages = Channel<SettingsMessage>(Channel.BUFFERED)
    val messageFlow = messages.receiveAsFlow()

    init {
        loadVersion()
        viewModelScope.launch { cookies.refresh() }
    }

    fun setParallelStreams(enabled: Boolean) = save { settings.setParallelStreams(enabled) }

    fun setDefaultHeight(height: Int?) = save { settings.setDefaultVideoHeight(height) }

    fun setDefaultAudio(format: AudioFormat?) = save { settings.setDefaultAudioFormat(format) }

    fun setConcurrentDownloads(count: Int) = save { settings.setMaxConcurrentDownloads(count) }

    fun setAutoUpdateEngine(enabled: Boolean) = save { settings.setAutoUpdateEngine(enabled) }

    fun setUseAria2c(enabled: Boolean) = save { settings.setUseAria2c(enabled) }

    fun setThemeMode(mode: ThemeMode) = save { settings.setThemeMode(mode) }

    fun setDynamicColor(enabled: Boolean) = save { settings.setDynamicColor(enabled) }

    /** Turning history off can also clear what is kept (SPEC §6G). */
    fun setHistoryEnabled(enabled: Boolean, clearExisting: Boolean = false) = save {
        settings.setHistoryEnabled(enabled)
        if (!enabled && clearExisting) clearHistoryNow(deleteFiles = false)
    }

    fun clearHistory(deleteFiles: Boolean) = save { clearHistoryNow(deleteFiles) }

    fun setVaultAutoLock(policy: VaultAutoLock) = save { settings.setVaultAutoLock(policy) }

    /** Switches the unlocked vault to its own PIN or password. */
    fun changeVaultToSecret(method: VaultUnlockMethod, secret: String) = changingVaultMethod {
        val bytes = secret.encodeToByteArray()
        try {
            vault.changeToSecret(method, bytes)
        } finally {
            bytes.fill(0)
        }
    }

    /** Step 1 of switching to the biometric method: the key, then the user authenticates. */
    fun startVaultBiometric() = changingVaultMethod(reportSuccess = false) {
        vault.prepareBiometric().also { if (it == VaultOutcome.SUCCESS) vaultAuthentication.send(Unit) }
    }

    /** Step 2, right after the user authenticated. */
    fun finishVaultBiometric() = changingVaultMethod { vault.changeToBiometric() }

    /** [reportSuccess] is false for step 1 of the biometric switch, which only asks for authentication. */
    private fun changingVaultMethod(reportSuccess: Boolean = true, block: suspend () -> VaultOutcome) {
        if (changingVault.value) return
        changingVault.value = true
        viewModelScope.launch {
            val outcome = try {
                block()
            } finally {
                changingVault.value = false
            }
            when {
                outcome != VaultOutcome.SUCCESS -> messages.send(SettingsMessage.VAULT_METHOD_FAILED)
                reportSuccess -> messages.send(SettingsMessage.VAULT_METHOD_CHANGED)
            }
        }
    }

    private suspend fun clearHistoryNow(deleteFiles: Boolean) {
        historyCleaner.clear(deleteFiles)
        clearThumbnailCache()
        messages.send(SettingsMessage.HISTORY_CLEARED)
    }

    fun updateEngine() {
        if (engineState.value.isUpdating) return
        engineState.value = engineState.value.copy(isUpdating = true)
        viewModelScope.launch {
            val message = try {
                when (updater.updateNow()) {
                    EngineUpdateResult.UPDATED -> SettingsMessage.UPDATED
                    EngineUpdateResult.UP_TO_DATE -> SettingsMessage.UP_TO_DATE
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SettingsMessage.FAILED
            }
            engineState.value = engineState.value.copy(isUpdating = false)
            messages.send(message)
            if (message == SettingsMessage.UPDATED) loadVersion()
        }
    }

    // Runs yt-dlp once (about a second), so only while this screen is open.
    private fun loadVersion() {
        viewModelScope.launch {
            val version = try {
                engine.ytDlpVersion()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            engineState.value = engineState.value.copy(version = version)
        }
    }

    private fun save(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        /** Default quality choices; null is the best available. */
        val HEIGHTS: List<Int?> = listOf(null, 2160, 1440, 1080, 720, 480, 360)

        /** Default audio choices; null keeps the original stream. */
        val AUDIO_FORMATS: List<AudioFormat?> = listOf(null, AudioFormat.MP3, AudioFormat.M4A, AudioFormat.OPUS, AudioFormat.FLAC)
    }
}
