package io.github.nawat_org.ufuq

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import com.yausername.youtubedl_android.YoutubeDLException
import dagger.hilt.android.HiltAndroidApp
import io.github.nawat_org.ufuq.data.cookies.CookieStore
import io.github.nawat_org.ufuq.data.engine.EngineUpdateScheduler
import io.github.nawat_org.ufuq.data.engine.YoutubeDLWrapper
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskDao
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.storage.TaskWorkspace
import io.github.nawat_org.ufuq.data.vault.VaultManager
import io.github.nawat_org.ufuq.data.vault.VaultSaver
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.data.vault.resetInterruptedEncryption
import io.github.nawat_org.ufuq.di.VaultWorkspace
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import io.github.nawat_org.ufuq.ui.main.AppLanguage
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

    @Inject
    @VaultWorkspace
    lateinit var vaultWorkspace: TaskWorkspace

    @Inject
    lateinit var vault: VaultManager

    @Inject
    lateinit var vaultSaver: VaultSaver

    @Inject
    lateinit var cookies: CookieStore

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    // Below Android 13 the app's own language (notifications use the application's resources).
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createChannels()
        // Plain cookie copies of runs killed with the process (§6F.2). Before any download starts.
        cookies.deleteLeftoverCopies()
        // Delete working folders of tasks that finished, failed or are gone (§6D.3).
        applicationScope.launch(Dispatchers.IO) {
            val keep = downloadTasks.idsWithStatus(DownloadStatus.KEEPS_FILES.map { it.name }).toSet()
            val deleted = workspace.deleteAllExcept(keep)
            if (deleted > 0) Log.i(TAG, "Deleted $deleted unused task folder(s)")
            // The vault's own cleanup (§6H.5): encryption cut off by a dead process starts over, and
            // a vault-tmp folder goes only when its task is canceled or gone (failed ones can retry).
            downloadTasks.resetInterruptedEncryption()
            val keepVault = downloadTasks.idsWithStatus((DownloadStatus.KEEPS_FILES + DownloadStatus.FAILED).map { it.name }).toSet()
            vaultWorkspace.deleteAllExcept(keepVault)
        }
        // Waiting vault downloads are encrypted as soon as the vault is unlocked (§6H.5).
        applicationScope.launch {
            vault.state.collect { if (it == VaultState.UNLOCKED) vaultSaver.finishPending() }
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
                    vault.onAppForeground()
                }

                // Vault auto-lock (§6H.4).
                override fun onStop(owner: LifecycleOwner) {
                    vault.onAppBackground()
                }
            },
        )
    }

    private companion object {
        const val TAG = "UfuqApplication"
    }
}
