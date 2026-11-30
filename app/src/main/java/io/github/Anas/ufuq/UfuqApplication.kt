package io.github.Anas.ufuq

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import com.yausername.youtubedl_android.YoutubeDLException
import dagger.hilt.android.HiltAndroidApp
import io.github.Anas.ufuq.data.engine.EngineUpdateScheduler
import io.github.Anas.ufuq.data.engine.YoutubeDLWrapper
import io.github.Anas.ufuq.data.local.prefs.SettingsStore
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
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

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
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
