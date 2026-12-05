package io.github.nawat_org.ufuq.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.work.ForegroundInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.storage.ExportedFile
import io.github.nawat_org.ufuq.data.storage.MediaExporter
import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Download notifications (§6I.10 and §5B). Text is localized; numbers use the device's format.
 * Vault downloads pass `secret = true`: a generic title and `VISIBILITY_SECRET`, so nothing shows on
 * the lock screen (§6H.5).
 */
@Singleton
class NotificationHelper @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    enum class ResumeReason { TIME_LIMIT, BACKGROUND_START }

    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, context.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW),
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_EVENTS, context.getString(R.string.channel_download_events), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun foregroundInfo(taskId: String, title: String, progress: DownloadProgress?, secret: Boolean = false): ForegroundInfo {
        val notification = progressNotification(taskId, title, progress, secret)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(progressId(taskId), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(progressId(taskId), notification)
        }
    }

    fun updateProgress(taskId: String, title: String, progress: DownloadProgress?, secret: Boolean = false) {
        notify(progressId(taskId), progressNotification(taskId, title, progress, secret))
    }

    fun showCompleted(taskId: String, title: String, file: ExportedFile) {
        val builder = eventBuilder(title, context.getString(R.string.notification_completed))
        // Only content:// URIs may be handed to other apps; file:// would crash them on API 24+.
        val uri = file.uri.toUri()
        if (uri.scheme == "content") {
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, MediaExporter.mimeTypeOf(file.displayName))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            builder.setContentIntent(
                PendingIntent.getActivity(context, eventId(taskId), view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
        notify(eventId(taskId), builder.build())
    }

    fun showFailed(taskId: String, title: String, message: String?, secret: Boolean = false) {
        val builder = eventBuilder(title, context.getString(R.string.notification_failed), secret)
        message?.let { builder.setStyle(NotificationCompat.BigTextStyle().bigText(it)) }
        builder.addAction(0, context.getString(R.string.action_retry), action(taskId, DownloadActionReceiver.ACTION_RESUME))
        notify(eventId(taskId), builder.build())
    }

    fun showNeedsResume(taskId: String, title: String, reason: ResumeReason, secret: Boolean = false) {
        val text = context.getString(
            when (reason) {
                ResumeReason.TIME_LIMIT -> R.string.notification_paused_time_limit
                ResumeReason.BACKGROUND_START -> R.string.notification_paused_background
            },
        )
        val builder = eventBuilder(title, text, secret)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .addAction(0, context.getString(R.string.action_resume), action(taskId, DownloadActionReceiver.ACTION_RESUME))
            .addAction(0, context.getString(R.string.action_cancel), action(taskId, DownloadActionReceiver.ACTION_CANCEL))
        notify(eventId(taskId), builder.build())
    }

    /** A vault download is encrypted and in the vault. */
    fun showSavedToVault(taskId: String) {
        notify(eventId(taskId), eventBuilder(privateTitle(), context.getString(R.string.notification_saved_to_vault), secret = true).build())
    }

    /** A vault download finished while the vault was locked: unlocking finishes saving it (§6H.5). */
    fun showNeedsVaultUnlock(taskId: String) {
        val text = context.getString(R.string.notification_unlock_to_save)
        val builder = eventBuilder(privateTitle(), text, secret = true).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
            builder.setContentIntent(
                PendingIntent.getActivity(context, eventId(taskId), launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
        notify(eventId(taskId), builder.build())
    }

    /** The generic title of vault downloads. */
    fun privateTitle(): String = context.getString(R.string.vault_private_download)

    fun cancel(taskId: String) {
        manager.cancel(progressId(taskId))
        manager.cancel(eventId(taskId))
    }

    private fun progressNotification(taskId: String, title: String, progress: DownloadProgress?, secret: Boolean) =
        NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_ufuq)
            .setContentTitle(if (secret) privateTitle() else title.ifBlank { context.getString(R.string.download_untitled) })
            .setVisibility(visibility(secret))
            .setContentText(describe(progress))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                val fraction = progress?.fraction
                if (fraction != null) setProgress(PROGRESS_MAX, (fraction * PROGRESS_MAX).toInt(), false) else setProgress(0, 0, true)
            }
            .addAction(0, context.getString(R.string.action_pause), action(taskId, DownloadActionReceiver.ACTION_PAUSE))
            .addAction(0, context.getString(R.string.action_cancel), action(taskId, DownloadActionReceiver.ACTION_CANCEL))
            .build()

    private fun describe(progress: DownloadProgress?): String {
        val phase = context.getString(phaseLabel(progress?.phase ?: DownloadPhase.WAITING))
        val downloaded = progress?.downloadedBytes ?: return phase
        val parts = mutableListOf(phase)
        val total = progress.totalBytes
        parts += if (total != null) {
            context.getString(R.string.notification_size_of_total, size(downloaded), size(total))
        } else {
            size(downloaded)
        }
        progress.speedBytesPerSecond?.let { parts += context.getString(R.string.notification_speed, size(it.toLong())) }
        progress.etaSeconds?.let { parts += context.getString(R.string.notification_eta, DateUtils.formatElapsedTime(it)) }
        return parts.joinToString(" · ")
    }

    private fun phaseLabel(phase: DownloadPhase) = when (phase) {
        DownloadPhase.WAITING -> R.string.phase_waiting
        DownloadPhase.EXTRACTING -> R.string.phase_extracting
        DownloadPhase.DOWNLOADING -> R.string.phase_downloading
        DownloadPhase.DOWNLOADING_VIDEO -> R.string.phase_downloading_video
        DownloadPhase.DOWNLOADING_AUDIO -> R.string.phase_downloading_audio
        DownloadPhase.MERGING -> R.string.phase_merging
        DownloadPhase.POST_PROCESSING -> R.string.phase_post_processing
        DownloadPhase.SAVING -> R.string.phase_saving
    }

    private fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    private fun eventBuilder(title: String, text: String, secret: Boolean = false) =
        NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_ufuq)
            .setContentTitle(if (secret) privateTitle() else title.ifBlank { context.getString(R.string.download_untitled) })
            .setContentText(text)
            .setVisibility(visibility(secret))
            .setAutoCancel(true)

    private fun visibility(secret: Boolean) =
        if (secret) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE

    private fun action(taskId: String, action: String): PendingIntent {
        val intent = Intent(context, DownloadActionReceiver::class.java)
            .setAction(action)
            .putExtra(DownloadActionReceiver.EXTRA_TASK_ID, taskId)
        val requestCode = (taskId + action).hashCode()
        return PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // Without the permission (API 33+) Android drops the notification; downloads still run.
    private fun notify(id: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        manager.notify(id, notification)
    }

    private companion object {
        const val CHANNEL_PROGRESS = "downloads"
        const val CHANNEL_EVENTS = "download_events"
        const val PROGRESS_MAX = 1000

        // Two ids per task: the progress notification ends with the worker, so results use their own.
        fun progressId(taskId: String) = (taskId.hashCode() and 0x3FFFFFFF) * 2 + 2
        fun eventId(taskId: String) = progressId(taskId) + 1
    }
}
