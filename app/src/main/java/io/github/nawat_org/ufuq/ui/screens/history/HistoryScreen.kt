package io.github.nawat_org.ufuq.ui.screens.history

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.storage.MediaExporter
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.ui.components.ConfirmDialog
import io.github.nawat_org.ufuq.ui.components.RemoteImage
import io.github.nawat_org.ufuq.ui.components.size
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme
import kotlinx.coroutines.launch

@Composable
fun HistoryRoute(onOpenSettings: () -> Unit, viewModel: HistoryViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val noAppText = stringResource(R.string.history_no_app)
    val shareTitle = stringResource(R.string.action_share)
    val messages = mapOf(
        HistoryEvent.MovedToVault to stringResource(R.string.history_moved_to_vault),
        HistoryEvent.OriginalKept to stringResource(R.string.history_original_kept),
        HistoryEvent.VaultLocked to stringResource(R.string.history_vault_locked),
        HistoryEvent.MoveFailed to stringResource(R.string.history_move_failed),
        HistoryEvent.FileKept to stringResource(R.string.history_file_kept),
    )
    // Android asks the user before deleting a file the app no longer owns (API 30+, §6H.6).
    val deleteOriginal = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {}
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                is HistoryEvent.AskToDeleteOriginal -> deleteOriginal.launch(IntentSenderRequest.Builder(event.request).build())
                else -> messages[event]?.let { snackbar.showSnackbar(it) }
            }
        }
    }

    fun launch(intent: Intent?) {
        try {
            context.startActivity(intent ?: throw ActivityNotFoundException())
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbar.showSnackbar(noAppText) }
        }
    }

    HistoryScreen(
        state = state,
        query = query,
        filter = filter,
        snackbar = snackbar,
        onQueryChange = viewModel::onQueryChange,
        onFilterChange = viewModel::onFilterChange,
        onOpen = { task -> launch(fileIntent(task, share = false)) },
        onShare = { task -> launch(fileIntent(task, share = true)?.let { Intent.createChooser(it, shareTitle) }) },
        onMoveToVault = viewModel::moveToVault,
        onDelete = viewModel::delete,
        onEnableHistory = viewModel::enableHistory,
        onOpenSettings = onOpenSettings,
    )
}

/** Only content:// URIs are handed to other apps; file:// would crash them on API 24+. */
private fun fileIntent(task: DownloadTask, share: Boolean): Intent? {
    val uri = task.outputUri?.toUri()?.takeIf { it.scheme == "content" } ?: return null
    val type = MediaExporter.mimeTypeOf(task.fileName.orEmpty())
    val intent = if (share) {
        Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
    } else {
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
    }
    return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

/** Layout from design/screens/05-history and 05-history-empty. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    query: String,
    filter: HistoryFilter,
    snackbar: SnackbarHostState,
    onQueryChange: (String) -> Unit,
    onFilterChange: (HistoryFilter) -> Unit,
    onOpen: (DownloadTask) -> Unit,
    onShare: (DownloadTask) -> Unit,
    onOpenSettings: () -> Unit,
    onMoveToVault: (DownloadTask) -> Unit = {},
    onDelete: (DownloadTask, deleteFile: Boolean) -> Unit = { _, _ -> },
    onEnableHistory: () -> Unit = {},
) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    var deleting by remember { mutableStateOf<DownloadTask?>(null) }
    deleting?.let { task ->
        ConfirmDialog(
            title = stringResource(R.string.history_delete_title),
            text = stringResource(R.string.history_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            checkboxLabel = stringResource(R.string.history_delete_file),
            destructive = true,
            onConfirm = { deleteFile ->
                onDelete(task, deleteFile)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_history), style = MaterialTheme.typography.headlineSmall) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.nav_settings))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        // The app's bottom bar already covers the navigation bar inset.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        val items = state.items ?: return@Scaffold
        // Paused with nothing kept: Stitch 10-history-paused. Items kept from before stay listed.
        if (state.isPaused && !state.hasAny) {
            HistoryPaused(onEnable = onEnableHistory, onOpenSettings = onOpenSettings, modifier = Modifier.padding(padding))
            return@Scaffold
        }
        if (!state.hasAny) {
            EmptyHistory(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = dimens.spaceL, end = dimens.spaceL, top = dimens.spaceXs, bottom = dimens.spaceXl),
            verticalArrangement = Arrangement.spacedBy(dimens.spaceM),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.history_search)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_clear))
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceContainerHigh,
                        unfocusedContainerColor = colors.surfaceContainerHigh,
                        unfocusedBorderColor = Color.Transparent,
                    ),
                )
            }
            item(key = "filters") {
                Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
                    HistoryFilter.entries.forEach { option ->
                        FilterChip(
                            selected = filter == option,
                            onClick = { onFilterChange(option) },
                            label = { Text(stringResource(filterLabel(option))) },
                            leadingIcon = if (filter == option) {
                                { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                            } else {
                                null
                            },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = dimens.minTouchTarget),
                        )
                    }
                }
            }
            item(key = "hint") {
                Text(stringResource(R.string.history_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (items.isEmpty()) {
                item(key = "no-results") {
                    Text(
                        stringResource(R.string.history_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = dimens.spaceXl).fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(items, key = { it.task.id }) { item ->
                HistoryRow(
                    item,
                    vaultAvailable = state.vaultAvailable,
                    onOpen = { onOpen(item.task) },
                    onShare = { onShare(item.task) },
                    onMoveToVault = { onMoveToVault(item.task) },
                    onDelete = { deleting = item.task },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(
    item: HistoryItem,
    vaultAvailable: Boolean,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onMoveToVault: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val task = item.task
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            // Stitch marks the row whose menu is open.
            color = if (menuOpen) colors.primaryContainer.copy(alpha = 0.5f) else colors.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true }),
        ) {
            Row(
                modifier = Modifier.padding(dimens.spaceM),
                horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(dimens.listThumbnailWidth)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(dimens.thumbnailCorner))
                        .background(colors.surfaceContainerHigh),
                ) {
                    RemoteImage(url = task.thumbnailUrl, contentDescription = null, modifier = Modifier.fillMaxSize())
                    KindBadge(item.isAudio, Modifier.align(Alignment.BottomEnd).padding(dimens.spaceXs))
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
                    Text(
                        task.title.ifBlank { stringResource(R.string.download_untitled) },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(task.sizeBytes?.let { size(context, it) }, date(context, task.updatedAt)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_open)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
                onClick = { menuOpen = false; onOpen() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_share)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_share), contentDescription = null) },
                onClick = { menuOpen = false; onShare() },
            )
            if (vaultAvailable) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.history_move_to_vault)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null) },
                    onClick = { menuOpen = false; onMoveToVault() },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_delete), color = colors.error) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = colors.error) },
                onClick = { menuOpen = false; onDelete() },
            )
        }
    }
}

/** "Video" or "Audio" on the thumbnail's bottom end corner. */
@Composable
private fun KindBadge(isAudio: Boolean, modifier: Modifier = Modifier) {
    val dimens = UfuqTheme.dimens
    Surface(shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.inverseSurface, modifier = modifier) {
        Text(
            stringResource(if (isAudio) R.string.picker_tab_audio else R.string.picker_tab_video),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = dimens.spaceXs),
        )
    }
}

private fun filterLabel(filter: HistoryFilter) = when (filter) {
    HistoryFilter.ALL -> R.string.history_filter_all
    HistoryFilter.VIDEO -> R.string.picker_tab_video
    HistoryFilter.AUDIO -> R.string.picker_tab_audio
}

/** Locale-aware short date, e.g. "Dec 4" or "٤ ديسمبر". */
private fun date(context: Context, millis: Long): String =
    DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)

/** Stitch 10-history-paused (SPEC §6G). */
@Composable
private fun HistoryPaused(onEnable: () -> Unit, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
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
            Icon(painterResource(R.drawable.ic_history), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(dimens.emptyIcon))
            Surface(shape = MaterialTheme.shapes.small, color = colors.primaryContainer, modifier = Modifier.align(Alignment.BottomEnd).padding(dimens.spaceL)) {
                Icon(painterResource(R.drawable.ic_pause), contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.padding(dimens.spaceXs))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
            Text(stringResource(R.string.history_paused_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.history_paused_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Button(onClick = onEnable, modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget)) {
            Text(stringResource(R.string.history_enable))
        }
        TextButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
            Text(stringResource(R.string.history_privacy_settings))
        }
    }
}

@Composable
private fun EmptyHistory(modifier: Modifier = Modifier) {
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
            Icon(painterResource(R.drawable.ic_history), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(dimens.emptyIcon))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
            Text(stringResource(R.string.history_empty_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.history_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// Previews: light, dark and Arabic RTL, plus the empty state.
private fun previewTask(id: String, title: String, selector: String, size: Long) = DownloadTask(
    id = id,
    url = "https://example.com/$id",
    title = title,
    thumbnailUrl = null,
    formatSelector = selector,
    audioFormat = null,
    status = DownloadStatus.COMPLETED,
    createdAt = 0,
    updatedAt = 1_764_806_400_000,
    outputUri = "content://media/external/downloads/$id",
    fileName = "$id.mp4",
    sizeBytes = size,
    errorMessage = null,
)

private val previewState = HistoryUiState(
    items = listOf(
        HistoryItem(previewTask("1", "Inside the Solar Desalination Plants Transforming Coastal Cities", "136+140", 82_000_000), false),
        HistoryItem(previewTask("2", "Maqam Hijaz — Live Acoustic Oud Studio Session", "140/ba/b", 15_000_000), true),
    ),
    hasAny = true,
)

@Composable
private fun HistoryPreview(state: HistoryUiState) {
    UfuqTheme { HistoryScreen(state, "", HistoryFilter.ALL, remember { SnackbarHostState() }, {}, {}, {}, {}, {}) }
}

@Preview(name = "History", showBackground = true)
@Composable
private fun HistoryLightPreview() = HistoryPreview(previewState)

@Preview(name = "History dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HistoryDarkPreview() = HistoryPreview(previewState)

@Preview(name = "History Arabic RTL", showBackground = true, locale = "ar")
@Composable
private fun HistoryRtlPreview() = HistoryPreview(previewState)

@Preview(name = "Empty", showBackground = true)
@Composable
private fun HistoryEmptyPreview() = HistoryPreview(HistoryUiState(items = emptyList(), hasAny = false))
