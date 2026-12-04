package io.github.nawat_org.ufuq.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Pause, resume and cancel buttons in download notifications. Not exported: only our notifications can send it. */
@AndroidEntryPoint
class DownloadActionReceiver : BroadcastReceiver() {

    @Inject
    lateinit var repository: DownloadRepository

    @Inject
    lateinit var applicationScope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return
        val pending = goAsync()
        applicationScope.launch {
            try {
                when (intent.action) {
                    ACTION_PAUSE -> repository.pause(taskId)
                    ACTION_RESUME -> repository.resume(taskId)
                    ACTION_CANCEL -> repository.cancel(taskId)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "io.github.nawat_org.ufuq.action.PAUSE"
        const val ACTION_RESUME = "io.github.nawat_org.ufuq.action.RESUME"
        const val ACTION_CANCEL = "io.github.nawat_org.ufuq.action.CANCEL"
        const val EXTRA_TASK_ID = "task_id"
    }
}
