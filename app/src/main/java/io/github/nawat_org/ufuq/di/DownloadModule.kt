package io.github.nawat_org.ufuq.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.nawat_org.ufuq.data.engine.ProcessTreeKiller
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskDao
import io.github.nawat_org.ufuq.data.local.db.UfuqDatabase
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.repository.ConcurrencyController
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DownloadModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): UfuqDatabase =
        Room.databaseBuilder(context, UfuqDatabase::class.java, "ufuq.db").build()

    @Provides
    fun provideDownloadTaskDao(database: UfuqDatabase): DownloadTaskDao = database.downloadTaskDao()

    @Provides
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)

    @Provides
    @Singleton
    fun provideConcurrencyController(settings: SettingsStore): ConcurrencyController =
        ConcurrencyController(settings.maxConcurrentDownloads)

    @Provides
    @Singleton
    fun provideProcessTreeKiller(): ProcessTreeKiller = ProcessTreeKiller()
}
