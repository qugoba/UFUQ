package io.github.Anas.ufuq.data.local.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** User preferences. If they can't be read, the defaults apply. */
@Singleton
class SettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val autoUpdateEngine: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[AUTO_UPDATE_ENGINE] ?: true }

    suspend fun setAutoUpdateEngine(enabled: Boolean) {
        dataStore.edit { it[AUTO_UPDATE_ENGINE] = enabled }
    }

    private companion object {
        val AUTO_UPDATE_ENGINE = booleanPreferencesKey("auto_update_engine")
    }
}
