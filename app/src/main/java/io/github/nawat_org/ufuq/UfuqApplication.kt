package io.github.nawat_org.ufuq

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import com.yausername.youtubedl_android.YoutubeDLException
import dagger.hilt.android.HiltAndroidApp
import io.github.nawat_org.ufuq.data.engine.EngineUpdateScheduler
import io.github.nawat_org.ufuq.data.engine.YoutubeDLWrapper
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskDao
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.storage.TaskWorkspace
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import io.github.nawat_org.ufuq.worker.NotificationHelper
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@HiltAndroidApp
class UfuqApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var engine: YoutubeDLWrapper

    @Inject
    lateinit var engineUpdates: EngineUpdateScheduler

    @Inject
    lateinit var settings: SettingsStore

    @Inject
    lateinit var downloads: DownloadRepository

    @Inject
    lateinit var downloadTasks: DownloadTaskDao

    @Inject
    lateinit var workspace: TaskWorkspace

    @Inject
    lateinit var notifications: NotificationHelper

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        notifications.createChannels()
        // Delete working folders of tasks that finished, failed or are gone (§6D.3). The vault has its own cleanup.
        applicationScope.launch(Dispatchers.IO) {
            val keep = downloadTasks.idsWithStatus(DownloadStatus.KEEPS_FILES.map { it.name }).toSet()
            val deleted = workspace.deleteAllExcept(keep)
            if (deleted > 0) Log.i(TAG, "Deleted $deleted unused task folder(s)")
        }
        // Prepare the engine early so the first link doesn't wait for it. If this fails, the first
        // request tries again and reports the error.
        applicationScope.launch {
            try {
                engine.initialize()
            } catch (e: YoutubeDLException) {
                Log.e(TAG, "Engine initialization failed", e)
            }
        }
        // Check for updates only when the user opens the app, not when Android starts the process
        // for background work.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    engineUpdates.startIfDue()
                }
            },
        )
    }

    private companion object {
        const val TAG = "UfuqApplication"
    }
}
