package io.github.nawat_org.ufuq.data.local.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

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

    suspend fun setAutoUpdateEngine(enabled: Boolean) {
        dataStore.edit { it[AUTO_UPDATE_ENGINE] = enabled }
    }

    suspend fun setMaxConcurrentDownloads(count: Int) {
        dataStore.edit { it[MAX_CONCURRENT_DOWNLOADS] = count.coerceIn(1, MAX_CONCURRENT_DOWNLOADS_LIMIT) }
    }

    companion object {
        const val DEFAULT_CONCURRENT_DOWNLOADS = 2
        const val MAX_CONCURRENT_DOWNLOADS_LIMIT = 3

        private val AUTO_UPDATE_ENGINE = booleanPreferencesKey("auto_update_engine")
        private val MAX_CONCURRENT_DOWNLOADS = intPreferencesKey("max_concurrent_downloads")
    }
}
