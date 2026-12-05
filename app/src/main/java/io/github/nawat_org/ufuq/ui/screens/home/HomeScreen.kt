package io.github.nawat_org.ufuq.ui.screens.home

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.textclassifier.TextClassifier
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.ui.components.RemoteImage
import io.github.nawat_org.ufuq.ui.components.statusLabel
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

@Composable
fun HomeRoute(
    onOpenSettings: () -> Unit,
    sharedUrl: String? = null,
    onSharedUrlShown: () -> Unit = {},
    onAddCookies: (site: String) -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val recent by viewModel.recentDownloads.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    val enqueuedText = stringResource(R.string.enqueued_message)
    val enqueueFailedText = stringResource(R.string.enqueue_failed)

    // Check the clipboard whenever the app gets focus (Android 10+ only allows reading it then).
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            viewModel.onClipboardChecked(text = null, looksLikeLink = clipboardLooksLikeLink(context))
        } else {
            viewModel.onClipboardChecked(text = readClipboard(context), looksLikeLink = false)
        }
    }
    LaunchedEffect(sharedUrl) {
        if (sharedUrl != null) {
            viewModel.onSharedUrl(sharedUrl)
            onSharedUrlShown()
        }
    }
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                HomeEvent.Enqueued -> snackbar.showSnackbar(enqueuedText)
                is HomeEvent.PlaylistEnqueued ->
                    snackbar.showSnackbar(resources.getQuantityString(R.plurals.playlist_enqueued, event.count, event.count))
                is HomeEvent.EnqueueFailed -> snackbar.showSnackbar(enqueueFailedText)
            }
        }
    }

    // Asked once, at the first download: without it Android hides download progress (API 33+).
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun askForNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    HomeScreen(
        state = state,
        recent = recent,
        snackbar = snackbar,
        onUrlChange = viewModel::onUrlChange,
        onPaste = { readClipboard(context)?.let(viewModel::onUrlPasted) },
        onClear = { viewModel.onUrlChange("") },
        onFetch = viewModel::openPicker,
        onUseClipboardLink = { viewModel.onClipboardLinkUsed(readClipboard(context)) },
        onDismissClipboardLink = viewModel::dismissClipboardLink,
        onOpenSettings = onOpenSettings,
    )

    if (state.picker != PickerState.Hidden) {
        FormatPickerSheet(
            picker = state.picker,
            isEnqueueing = state.isEnqueueing,
            onDismiss = viewModel::closePicker,
            onRetry = viewModel::openPicker,
            onDownload = { choice ->
                askForNotificationsIfNeeded()
                viewModel.download(choice)
            },
            onDownloadPlaylist = { indexes, choice ->
                askForNotificationsIfNeeded()
                viewModel.downloadPlaylist(indexes, choice)
            },
            onAddCookies = { site ->
                viewModel.closePicker()
                onAddCookies(site)
            },
            vaultAvailable = state.vaultAvailable,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    recent: List<RecentDownload>,
    snackbar: SnackbarHostState,
    onUrlChange: (String) -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onFetch: () -> Unit,
    onUseClipboardLink: () -> Unit,
    onDismissClipboardLink: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val dimens = UfuqTheme.dimens
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall) },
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
        // Layout from design/screens/01-home: 24 dp between sections, 12 dp inside them.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = dimens.spaceL)
                .padding(top = dimens.spaceM, bottom = dimens.spaceXl),
            verticalArrangement = Arrangement.spacedBy(dimens.spaceXl),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
                UrlField(state, onUrlChange, onPaste, onClear, onFetch)
                if (state.clipboardLink != null) {
                    ClipboardChip(onUseClipboardLink, onDismissClipboardLink)
                }
                Button(
                    onClick = onFetch,
                    enabled = state.isValidUrl,
                    modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget),
                ) {
                    Text(stringResource(R.string.action_fetch))
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
                Text(text = stringResource(R.string.recent_downloads), style = MaterialTheme.typography.titleMedium)
                if (recent.isEmpty()) {
                    Text(
                        text = stringResource(R.string.recent_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    recent.forEach { RecentDownloadItem(it) }
                }
            }
        }
    }
}

@Composable
private fun UrlField(
    state: HomeUiState,
    onUrlChange: (String) -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onFetch: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = state.url,
        onValueChange = onUrlChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.url_label)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_link), contentDescription = null) },
        trailingIcon = {
            Row {
                IconButton(onClick = onPaste) {
                    Icon(painterResource(R.drawable.ic_content_paste), contentDescription = stringResource(R.string.action_paste))
                }
                if (state.url.isNotEmpty()) {
                    IconButton(onClick = onClear) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_clear))
                    }
                }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerLowest,
            unfocusedContainerColor = colors.surfaceContainerLowest,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { if (state.isValidUrl) onFetch() }),
    )
}

@Composable
private fun ClipboardChip(onUse: () -> Unit, onDismiss: () -> Unit) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    InputChip(
        selected = false,
        onClick = onUse,
        label = { Text(stringResource(R.string.clipboard_link_found), maxLines = 2) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_content_paste), contentDescription = null, Modifier.size(InputChipDefaults.IconSize)) },
        trailingIcon = {
            IconButton(onClick = onDismiss, modifier = Modifier.size(dimens.minTouchTarget)) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.action_dismiss),
                    modifier = Modifier.size(InputChipDefaults.IconSize),
                )
            }
        },
        shape = MaterialTheme.shapes.medium,
        colors = InputChipDefaults.inputChipColors(
            containerColor = colors.primaryContainer,
            labelColor = colors.onPrimaryContainer,
            leadingIconColor = colors.primary,
            trailingIconColor = colors.onPrimaryContainer,
        ),
        border = InputChipDefaults.inputChipBorder(enabled = true, selected = false, borderColor = colors.outlineVariant),
        modifier = Modifier.heightIn(min = dimens.minTouchTarget),
    )
}

/** A card per download (design/screens/01-home): thumbnail, title, status line, progress. */
@Composable
private fun RecentDownloadItem(item: RecentDownload) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    val status = item.task.status
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(dimens.spaceM),
            horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RemoteImage(
                url = item.task.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier
                    .width(dimens.listThumbnailWidth)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(dimens.thumbnailCorner))
                    .background(colors.surfaceContainerHigh),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
                Text(
                    item.task.title.ifBlank { stringResource(R.string.download_untitled) },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    statusLabel(status, item.progress, item.task.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = when (status) {
                        DownloadStatus.FAILED -> colors.error
                        in DownloadStatus.RUNNABLE -> colors.primary
                        else -> colors.onSurfaceVariant
                    },
                )
                if (status in DownloadStatus.RUNNABLE) {
                    val fraction = item.progress?.fraction
                    val barModifier = Modifier.fillMaxWidth().height(dimens.progressHeight)
                    // Primary, not dusk orange: #E8743B on the track is below 3:1 (design/NOTES.md).
                    if (fraction != null) {
                        LinearProgressIndicator(progress = { fraction }, modifier = barModifier, trackColor = colors.surfaceContainerHighest)
                    } else {
                        LinearProgressIndicator(modifier = barModifier, trackColor = colors.surfaceContainerHighest)
                    }
                }
            }
        }
    }
}

private fun readClipboard(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}

// API 31+: asks Android's text classifier whether the clipboard holds a link, without reading it,
// so the system's "pasted from your clipboard" notice appears only when the user taps the chip.
private fun clipboardLooksLikeLink(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val description = context.getSystemService(ClipboardManager::class.java)?.primaryClipDescription ?: return false
    if (!description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) return false
    return runCatching { description.getConfidenceScore(TextClassifier.TYPE_URL) >= LINK_CONFIDENCE }.getOrDefault(false)
}

private const val LINK_CONFIDENCE = 0.5f

// Previews: light, dark and Arabic RTL (DESIGN_BRIEF §7E).
private val previewRecent = listOf(
    RecentDownload(
        DownloadTask("1", "https://example.com", "Big Buck Bunny", null, "b", null, DownloadStatus.DOWNLOADING, 0, 0, null, null, null, null),
        DownloadProgress(DownloadPhase.DOWNLOADING_VIDEO, 30_000_000, 100_000_000, 2_400_000.0, 30),
    ),
    RecentDownload(
        DownloadTask("2", "https://example.com", "Sintel trailer", null, "b", null, DownloadStatus.COMPLETED, 0, 0, "content://x", "Sintel.mp4", 4_372_373, null),
        null,
    ),
)

@Composable
private fun HomePreviewContent() {
    UfuqTheme {
        HomeScreen(
            state = HomeUiState(url = "https://www.youtube.com/watch?v=aqz-KE-bpKQ", isValidUrl = true, clipboardLink = ""),
            recent = previewRecent,
            snackbar = SnackbarHostState(),
            onUrlChange = {}, onPaste = {}, onClear = {}, onFetch = {},
            onUseClipboardLink = {}, onDismissClipboardLink = {}, onOpenSettings = {},
        )
    }
}

@Preview(name = "Light", showBackground = true)
@Composable
private fun HomeLightPreview() = HomePreviewContent()

@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeDarkPreview() = HomePreviewContent()

@Preview(name = "Arabic RTL", showBackground = true, locale = "ar")
@Composable
private fun HomeRtlPreview() = HomePreviewContent()
