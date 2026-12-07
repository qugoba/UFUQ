package io.github.nawat_org.ufuq.ui.screens.downloads

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.cookies.CookieSites
import io.github.nawat_org.ufuq.domain.model.LoginRequired
import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.ui.components.RemoteImage
import io.github.nawat_org.ufuq.ui.components.statusLabel
import io.github.nawat_org.ufuq.ui.components.statusRes
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

@Composable
fun DownloadsRoute(
    onOpenSettings: () -> Unit,
    onGoHome: () -> Unit,
    onOpenVault: () -> Unit = {},
    onAddCookies: (site: String) -> Unit = {},
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    DownloadsScreen(
        items = items,
        onPause = viewModel::pause,
        onResume = viewModel::resume,
        onCancel = viewModel::cancel,
        onOpenSettings = onOpenSettings,
        onGoHome = onGoHome,
        onOpenVault = onOpenVault,
        onAddCookies = onAddCookies,
    )
}

/** Layout from design/screens/04-downloads and 04-downloads-empty. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    items: List<QueueItem>?,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onGoHome: () -> Unit,
    onOpenVault: () -> Unit = {},
    onAddCookies: (site: String) -> Unit = {},
) {
    val dimens = UfuqTheme.dimens
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_downloads), style = MaterialTheme.typography.headlineSmall) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.nav_settings))
                    }
                },
            )
        },
        // The app's bottom bar already covers the navigation bar inset.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        when {
            items == null -> Unit
            items.isEmpty() -> EmptyQueue(onGoHome, Modifier.padding(padding))
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = dimens.spaceL, end = dimens.spaceL, top = dimens.spaceS, bottom = dimens.spaceXl),
                verticalArrangement = Arrangement.spacedBy(dimens.spaceM),
            ) {
                items(items, key = { it.task.id }) { item ->
                    QueueCard(
                        item,
                        onPause = { onPause(item.task.id) },
                        onResume = { onResume(item.task.id) },
                        onCancel = { onCancel(item.task.id) },
                        onOpenVault = onOpenVault,
                        onAddCookies = onAddCookies,
                        // New downloads slide in, finished ones slide out.
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueCard(
    item: QueueItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onOpenVault: () -> Unit,
    modifier: Modifier = Modifier,
    onAddCookies: (String) -> Unit = {},
) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    val task = item.task
    val status = task.status
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(dimens.spaceM), verticalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
            Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
                val thumbnailModifier = Modifier
                    .width(dimens.queueThumbnailWidth)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(dimens.thumbnailCorner))
                    .background(colors.surfaceContainerHigh)
                if (task.toVault) {
                    // Vault downloads have no thumbnail or title in Room (SPEC §6H.5).
                    Box(thumbnailModifier, contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_lock), contentDescription = null, tint = colors.onSurfaceVariant)
                    }
                } else {
                    RemoteImage(url = task.thumbnailUrl, contentDescription = null, modifier = thumbnailModifier)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
                    Text(
                        if (task.toVault) stringResource(R.string.vault_private_download) else task.title.ifBlank { stringResource(R.string.download_untitled) },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StatusChip(status)
                }
                Row {
                    when (status) {
                        DownloadStatus.PAUSED -> IconButton(onClick = onResume) {
                            Icon(painterResource(R.drawable.ic_play_arrow), stringResource(R.string.action_resume), tint = colors.primary)
                        }
                        DownloadStatus.FAILED -> Unit
                        else -> IconButton(onClick = onPause, enabled = status in PAUSABLE) {
                            Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.action_pause))
                        }
                    }
                    IconButton(onClick = onCancel) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.action_cancel))
                    }
                }
            }

            if (status == DownloadStatus.PENDING_VAULT_ENCRYPTION) {
                Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.notification_unlock_to_save),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = onOpenVault, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
                        Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Text(stringResource(R.string.vault_open), modifier = Modifier.padding(start = dimens.spaceXs))
                    }
                }
            } else if (status == DownloadStatus.FAILED) {
                Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        task.errorMessage?.takeIf { it.isNotBlank() } ?: stringResource(R.string.notification_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // A login error offers cookies for the site first (SPEC §6F.4); Retry follows.
                    val loginSite = if (LoginRequired.matches(task.errorMessage)) CookieSites.siteOfUrl(task.url) else null
                    if (loginSite != null) {
                        FilledTonalButton(onClick = { onAddCookies(loginSite) }, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
                            Text(stringResource(R.string.login_required_action))
                        }
                        IconButton(onClick = onResume) {
                            Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.action_retry))
                        }
                    } else {
                        FilledTonalButton(onClick = onResume, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
                            Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Text(stringResource(R.string.action_retry), modifier = Modifier.padding(start = dimens.spaceXs))
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
                    val fraction = item.progress?.fraction
                    val barModifier = Modifier.fillMaxWidth().height(dimens.progressHeight)
                    // Primary, not dusk orange, for contrast (design/NOTES.md).
                    when {
                        status !in DownloadStatus.RUNNABLE -> Unit
                        fraction != null -> LinearProgressIndicator(progress = { fraction }, modifier = barModifier, trackColor = colors.surfaceContainerHighest)
                        else -> LinearProgressIndicator(modifier = barModifier, trackColor = colors.surfaceContainerHighest)
                    }
                    Text(
                        statusLabel(status, item.progress, task.sizeBytes, showPhase = item.progress?.phase != DownloadPhase.DOWNLOADING),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Stitch status chip: a small pill with the status in its own container color. */
@Composable
private fun StatusChip(status: DownloadStatus) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (status) {
        DownloadStatus.FETCHING, DownloadStatus.DOWNLOADING -> colors.primaryContainer to colors.onPrimaryContainer
        DownloadStatus.MUXING, DownloadStatus.PENDING_VAULT_ENCRYPTION, DownloadStatus.ENCRYPTING ->
            colors.tertiaryContainer to colors.onTertiaryContainer
        DownloadStatus.FAILED -> colors.errorContainer to colors.onErrorContainer
        else -> colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    Surface(shape = CircleShape, color = container, contentColor = content) {
        Row(
            modifier = Modifier.padding(horizontal = dimens.spaceS, vertical = dimens.spaceXs),
            horizontalArrangement = Arrangement.spacedBy(dimens.spaceXs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            chipIcon(status)?.let { Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(dimens.chipIcon)) }
            Text(stringResource(statusRes(status)), style = MaterialTheme.typography.labelMedium)
        }
    }
}

// Stitch's chip icons; Queued has none.
@DrawableRes
private fun chipIcon(status: DownloadStatus): Int? = when (status) {
    DownloadStatus.FETCHING, DownloadStatus.DOWNLOADING -> R.drawable.ic_downloading
    DownloadStatus.MUXING -> R.drawable.ic_call_merge
    DownloadStatus.PAUSED -> R.drawable.ic_pause_circle
    DownloadStatus.FAILED -> R.drawable.ic_error
    DownloadStatus.PENDING_VAULT_ENCRYPTION, DownloadStatus.ENCRYPTING -> R.drawable.ic_lock
    else -> null
}

/** Merging and saving can't be paused: yt-dlp would start the step again on resume. */
private val PAUSABLE = listOf(DownloadStatus.QUEUED, DownloadStatus.FETCHING, DownloadStatus.DOWNLOADING)

@Composable
private fun EmptyQueue(onGoHome: () -> Unit, modifier: Modifier = Modifier) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = dimens.spaceL, vertical = dimens.spaceXl),
        verticalArrangement = Arrangement.spacedBy(dimens.spaceL, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(dimens.emptyIllustration)
                .clip(MaterialTheme.shapes.large)
                .background(colors.surfaceContainerLow),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_download), contentDescription = null, tint = colors.primary, modifier = Modifier.size(dimens.emptyIcon))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
            Text(stringResource(R.string.downloads_empty_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.downloads_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        FilledTonalButton(onClick = onGoHome, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
            Text(stringResource(R.string.action_go_home))
        }
    }
}

// Previews: light, dark and Arabic RTL, plus the empty state.
private fun previewTask(id: String, title: String, status: DownloadStatus, error: String? = null) = DownloadTask(
    id = id,
    url = "https://example.com/$id",
    title = title,
    thumbnailUrl = null,
    formatSelector = "b",
    audioFormat = null,
    status = status,
    createdAt = 0,
    updatedAt = 0,
    outputUri = null,
    fileName = null,
    sizeBytes = null,
    errorMessage = error,
)

private val previewItems = listOf(
    QueueItem(
        previewTask("1", "Inside the Solar Desalination Plants Transforming Coastal Cities", DownloadStatus.DOWNLOADING),
        DownloadProgress(DownloadPhase.DOWNLOADING, 34_500_000, 82_000_000, 1_200_000.0, 120),
    ),
    QueueItem(previewTask("2", "Desert Clay Courtyards: Passive Cooling", DownloadStatus.MUXING), DownloadProgress(DownloadPhase.MERGING)),
    QueueItem(previewTask("3", "Maqam Hijaz — Live Acoustic Oud Session", DownloadStatus.PAUSED), null),
    QueueItem(previewTask("4", "Dusk Over Jebel Akhdar — 4K Timelapse", DownloadStatus.FAILED, "No internet connection"), null),
)

@Composable
private fun QueuePreview(items: List<QueueItem>) {
    UfuqTheme { DownloadsScreen(items, {}, {}, {}, {}, {}) }
}

@Preview(name = "Queue", showBackground = true)
@Composable
private fun QueueLightPreview() = QueuePreview(previewItems)

@Preview(name = "Queue dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun QueueDarkPreview() = QueuePreview(previewItems)

@Preview(name = "Queue Arabic RTL", showBackground = true, locale = "ar")
@Composable
private fun QueueRtlPreview() = QueuePreview(previewItems)

@Preview(name = "Empty", showBackground = true)
@Composable
private fun QueueEmptyPreview() = QueuePreview(emptyList())
