package io.github.nawat_org.ufuq.ui.components

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import io.github.nawat_org.ufuq.domain.model.DownloadStatus

/** One line describing a task: its phase while running, with size, speed and time left. */
@Composable
fun statusLabel(status: DownloadStatus, progress: DownloadProgress?): String {
    val context = LocalContext.current
    if (progress == null || status !in DownloadStatus.RUNNABLE) return stringResource(statusRes(status))
    val parts = mutableListOf(stringResource(phaseRes(progress.phase)))
    progress.downloadedBytes?.let { downloaded ->
        val total = progress.totalBytes
        parts += if (total != null) {
            stringResource(R.string.notification_size_of_total, size(context, downloaded), size(context, total))
        } else {
            size(context, downloaded)
        }
    }
    progress.speedBytesPerSecond?.let { parts += stringResource(R.string.notification_speed, size(context, it.toLong())) }
    progress.etaSeconds?.let { parts += stringResource(R.string.notification_eta, DateUtils.formatElapsedTime(it)) }
    return parts.joinToString(" · ")
}

fun size(context: android.content.Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

private fun statusRes(status: DownloadStatus) = when (status) {
    DownloadStatus.QUEUED -> R.string.status_queued
    DownloadStatus.FETCHING -> R.string.status_fetching
    DownloadStatus.DOWNLOADING -> R.string.status_downloading
    DownloadStatus.MUXING -> R.string.status_merging
    DownloadStatus.PAUSED -> R.string.status_paused
    DownloadStatus.PENDING_VAULT_ENCRYPTION, DownloadStatus.ENCRYPTING -> R.string.status_saving_to_vault
    DownloadStatus.COMPLETED -> R.string.status_completed
    DownloadStatus.FAILED -> R.string.status_failed
    DownloadStatus.CANCELED -> R.string.status_canceled
}

private fun phaseRes(phase: DownloadPhase) = when (phase) {
    DownloadPhase.WAITING -> R.string.phase_waiting
    DownloadPhase.EXTRACTING -> R.string.phase_extracting
    DownloadPhase.DOWNLOADING -> R.string.phase_downloading
    DownloadPhase.DOWNLOADING_VIDEO -> R.string.phase_downloading_video
    DownloadPhase.DOWNLOADING_AUDIO -> R.string.phase_downloading_audio
    DownloadPhase.MERGING -> R.string.phase_merging
    DownloadPhase.POST_PROCESSING -> R.string.phase_post_processing
    DownloadPhase.SAVING -> R.string.phase_saving
}
