package io.github.nawat_org.ufuq.di

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.nawat_org.ufuq.data.engine.EngineUpdateScheduler
import io.github.nawat_org.ufuq.data.engine.UpdateCheckFile
import io.github.nawat_org.ufuq.data.engine.YoutubeDLWrapper
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first

@Module
@InstallIn(SingletonComponent::class)
object EngineModule {

    /** Lives as long as the app process. */
    @Provides
    @Singleton
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @Singleton
    fun provideSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { context.preferencesDataStoreFile("settings") },
        )

    @Provides
    @Singleton
    fun provideEngineUpdateScheduler(
        @ApplicationContext context: Context,
        scope: CoroutineScope,
        settings: SettingsStore,
        engine: YoutubeDLWrapper,
    ): EngineUpdateScheduler {
        val checkFile = UpdateCheckFile(File(context.noBackupFilesDir, "yt-dlp-last-check"))
        return EngineUpdateScheduler(
            scope = scope,
            isEnabled = { settings.autoUpdateEngine.first() },
            readLastCheck = checkFile::read,
            saveLastCheck = checkFile::save,
            update = engine::update,
            onFailure = { Log.w("UfuqEngineUpdate", "Automatic yt-dlp update failed", it) },
        )
    }
}
