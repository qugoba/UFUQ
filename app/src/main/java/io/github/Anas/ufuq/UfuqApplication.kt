package io.github.Anas.ufuq

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.yausername.youtubedl_android.YoutubeDLException
import dagger.hilt.android.HiltAndroidApp
import io.github.Anas.ufuq.data.engine.YoutubeDLWrapper
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class UfuqApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var engine: YoutubeDLWrapper

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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
    }

    private companion object {
        const val TAG = "UfuqApplication"
    }
}
