package io.github.nawat_org.ufuq.data.local.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How long the vault stays unlocked once the app is in the background (SPEC §6H.4). */
enum class VaultAutoLock(val delayMs: Long) {
    IMMEDIATELY(0),
    ONE_MINUTE(60_000),
    FIVE_MINUTES(300_000),
}

/** User preferences. If they can't be read, the defaults apply. */
@Singleton
class SettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private val preferences: Flow<Preferences> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    val autoUpdateEngine: Flow<Boolean> = preferences.map { it[AUTO_UPDATE_ENGINE] ?: true }

    /** Downloads that may run at once (§6B). */
    val maxConcurrentDownloads: Flow<Int> = preferences
        .map { (it[MAX_CONCURRENT_DOWNLOADS] ?: DEFAULT_CONCURRENT_DOWNLOADS).coerceIn(1, MAX_CONCURRENT_DOWNLOADS_LIMIT) }
        .distinctUntilChanged()

    /** The video height the picker selects first; null picks the best available. */
    val defaultVideoHeight: Flow<Int?> = preferences.map { prefs -> prefs[DEFAULT_VIDEO_HEIGHT]?.takeIf { it > 0 } }

    /** The audio choice the picker selects first; null is the original stream. */
    val defaultAudioFormat: Flow<AudioFormat?> = preferences.map { prefs ->
        prefs[DEFAULT_AUDIO_FORMAT]?.let { name -> AudioFormat.entries.firstOrNull { it.name == name } }
    }

    /** aria2c multi-connection acceleration for direct non-YouTube files (§6I.3). On by default. */
    val useAria2c: Flow<Boolean> = preferences.map { it[USE_ARIA2C] ?: true }

    val themeMode: Flow<ThemeMode> = preferences.map { prefs ->
        ThemeMode.entries.firstOrNull { it.name == prefs[THEME_MODE] } ?: ThemeMode.SYSTEM
    }

    /** Android 12+ wallpaper colors instead of the brand colors. Opt-in (DESIGN_BRIEF §7B). */
    val dynamicColor: Flow<Boolean> = preferences.map { it[DYNAMIC_COLOR] ?: false }

    /** Keep finished downloads in History (SPEC §6G). */
    val historyEnabled: Flow<Boolean> = preferences.map { it[HISTORY_ENABLED] ?: true }

    val vaultAutoLock: Flow<VaultAutoLock> = preferences.map { prefs ->
        VaultAutoLock.entries.firstOrNull { it.name == prefs[VAULT_AUTO_LOCK] } ?: VaultAutoLock.IMMEDIATELY
    }

    /** Download video and audio at the same time, then merge (§6I.4). Experimental, off by default. */
    val parallelStreams: Flow<Boolean> = preferences.map { it[PARALLEL_STREAMS] ?: false }

    /** The picker's SponsorBlock switch starts as the user last left it. */
    val sponsorBlock: Flow<Boolean> = preferences.map { it[SPONSOR_BLOCK] ?: false }

    /** The one-time cookie warning (§6F.5) was accepted. */
    val cookieWarningAccepted: Flow<Boolean> = preferences.map { it[COOKIE_WARNING_ACCEPTED] ?: false }

    suspend fun setParallelStreams(enabled: Boolean) {
        dataStore.edit { it[PARALLEL_STREAMS] = enabled }
    }

    suspend fun setSponsorBlock(enabled: Boolean) {
        dataStore.edit { it[SPONSOR_BLOCK] = enabled }
    }

    suspend fun acceptCookieWarning() {
        dataStore.edit { it[COOKIE_WARNING_ACCEPTED] = true }
    }

    suspend fun setHistoryEnabled(enabled: Boolean) {
        dataStore.edit { it[HISTORY_ENABLED] = enabled }
    }

    suspend fun setVaultAutoLock(policy: VaultAutoLock) {
        dataStore.edit { it[VAULT_AUTO_LOCK] = policy.name }
    }

    suspend fun setAutoUpdateEngine(enabled: Boolean) {
        dataStore.edit { it[AUTO_UPDATE_ENGINE] = enabled }
    }

    suspend fun setMaxConcurrentDownloads(count: Int) {
        dataStore.edit { it[MAX_CONCURRENT_DOWNLOADS] = count.coerceIn(1, MAX_CONCURRENT_DOWNLOADS_LIMIT) }
    }

    suspend fun setDefaultVideoHeight(height: Int?) {
        dataStore.edit { it[DEFAULT_VIDEO_HEIGHT] = height ?: 0 }
    }

    suspend fun setDefaultAudioFormat(format: AudioFormat?) {
        dataStore.edit { prefs -> if (format == null) prefs.remove(DEFAULT_AUDIO_FORMAT) else prefs[DEFAULT_AUDIO_FORMAT] = format.name }
    }

    suspend fun setUseAria2c(enabled: Boolean) {
        dataStore.edit { it[USE_ARIA2C] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[DYNAMIC_COLOR] = enabled }
    }

    companion object {
        const val DEFAULT_CONCURRENT_DOWNLOADS = 2
        const val MAX_CONCURRENT_DOWNLOADS_LIMIT = 3

        private val AUTO_UPDATE_ENGINE = booleanPreferencesKey("auto_update_engine")
        private val MAX_CONCURRENT_DOWNLOADS = intPreferencesKey("max_concurrent_downloads")
        private val DEFAULT_VIDEO_HEIGHT = intPreferencesKey("default_video_height")
        private val DEFAULT_AUDIO_FORMAT = stringPreferencesKey("default_audio_format")
        private val USE_ARIA2C = booleanPreferencesKey("use_aria2c")
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val HISTORY_ENABLED = booleanPreferencesKey("history_enabled")
        private val VAULT_AUTO_LOCK = stringPreferencesKey("vault_auto_lock")
        private val PARALLEL_STREAMS = booleanPreferencesKey("parallel_streams")
        private val SPONSOR_BLOCK = booleanPreferencesKey("sponsor_block")
        private val COOKIE_WARNING_ACCEPTED = booleanPreferencesKey("cookie_warning_accepted")
    }
}
