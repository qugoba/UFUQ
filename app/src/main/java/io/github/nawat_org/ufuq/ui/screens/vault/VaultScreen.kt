package io.github.nawat_org.ufuq.ui.screens.vault

import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.vault.VaultItem
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.data.vault.VaultUnlockMethod
import io.github.nawat_org.ufuq.ui.components.ConfirmDialog
import io.github.nawat_org.ufuq.ui.components.SecureWindow
import io.github.nawat_org.ufuq.ui.components.size
import io.github.nawat_org.ufuq.ui.screens.history.HistoryFilter
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme
import kotlinx.coroutines.launch

@Composable
fun VaultRoute(onBack: () -> Unit, onPlay: (VaultItem) -> Unit, viewModel: VaultViewModel = hiltViewModel()) {
    // Every vault screen blocks screenshots and the Recents preview (§6H.4).
    SecureWindow()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val thumbnails by viewModel.thumbnails.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current as? FragmentActivity
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val promptTitle = stringResource(R.string.vault_prompt_title)
    val promptSubtitle = stringResource(R.string.vault_prompt_subtitle)
    val messages = VaultMessage.entries.associateWith { stringResource(messageRes(it)) }
    val resources = LocalResources.current

    fun authenticateThen(action: () -> Unit) {
        val host = activity ?: return
        // A prompt error (e.g. too many attempts) goes to the snackbar; cancelling says nothing.
        authenticate(host, promptTitle, promptSubtitle, onSuccess = action, onError = { message ->
            message?.let { scope.launch { snackbar.showSnackbar(it.toString()) } }
        })
    }

    // Android asks before deleting a moved file the app doesn't own (API 30+, §6H.6).
    val deleteOriginal = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {}
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                VaultEvent.Authenticate -> authenticateThen(viewModel::finishSetUp)
                is VaultEvent.Message -> snackbar.showSnackbar(messages.getValue(event.message))
                is VaultEvent.AskToDeleteOriginal -> deleteOriginal.launch(IntentSenderRequest.Builder(event.request).build())
                is VaultEvent.Wait -> snackbar.showSnackbar(resources.getString(R.string.vault_too_many_attempts, DateUtils.formatElapsedTime(event.seconds)))
                is VaultEvent.TakenOut -> snackbar.showSnackbar(resources.getString(R.string.vault_taken_out, event.folder.trimEnd('/')))
            }
        }
    }

    var releaseHold by remember { mutableStateOf<(() -> Unit)?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            releaseHold?.invoke()
            releaseHold = null
        }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        releaseHold?.invoke()
        releaseHold = null
        uri?.let(viewModel::moveIn)
    }

    VaultScreen(
        state = state,
        thumbnails = thumbnails,
        snackbar = snackbar,
        deviceSecure = isDeviceSecure(context),
        actions = VaultActions(
            onBack = onBack,
            onSetUp = viewModel::startSetUp,
            onSetUpWithSecret = viewModel::setUpWithSecret,
            onOpenSecuritySettings = {
                runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
            },
            onUnlock = { authenticateThen(viewModel::unlock) },
            onUnlockWithSecret = viewModel::unlockWithSecret,
            onLock = viewModel::lock,
            onReset = viewModel::reset,
            onFilterChange = viewModel::onFilterChange,
            onMoveIn = {
                releaseHold?.invoke()
                val release = viewModel.holdOpen()
                releaseHold = release
                try {
                    pickFile.launch(arrayOf("video/*", "audio/*"))
                } catch (_: Exception) {
                    release()
                    releaseHold = null
                }
            },
            onPlay = onPlay,
            onExport = viewModel::export,
            onTakeOut = viewModel::takeOut,
            onDelete = viewModel::delete,
            onNeedThumbnail = viewModel::loadThumbnail,
        ),
    )
}

class VaultActions(
    val onBack: () -> Unit = {},
    val onSetUp: () -> Unit = {},
    val onSetUpWithSecret: (VaultUnlockMethod, String) -> Unit = { _, _ -> },
    val onOpenSecuritySettings: () -> Unit = {},
    val onUnlock: () -> Unit = {},
    val onUnlockWithSecret: (String) -> Unit = {},
    val onLock: () -> Unit = {},
    val onReset: () -> Unit = {},
    val onFilterChange: (HistoryFilter) -> Unit = {},
    val onMoveIn: () -> Unit = {},
    val onPlay: (VaultItem) -> Unit = {},
    val onExport: (VaultItem) -> Unit = {},
    val onTakeOut: (VaultItem) -> Unit = {},
    val onDelete: (VaultItem) -> Unit = {},
    val onNeedThumbnail: (VaultItem) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    state: VaultUiState,
    thumbnails: Map<String, ImageBitmap>,
    snackbar: SnackbarHostState,
    deviceSecure: Boolean,
    actions: VaultActions,
) {
    val unlocked = state.state == VaultState.UNLOCKED
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_vault), style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (unlocked) {
                        TextButton(onClick = actions.onLock, modifier = Modifier.heightIn(min = UfuqTheme.dimens.minTouchTarget)) {
                            Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            Text(stringResource(R.string.vault_lock_now), modifier = Modifier.padding(start = UfuqTheme.dimens.spaceXs))
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (unlocked) {
                ExtendedFloatingActionButton(
                    onClick = actions.onMoveIn,
                    icon = { Icon(painterResource(R.drawable.ic_folder_open), contentDescription = null) },
                    text = { Text(stringResource(R.string.vault_move_in)) },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        // A full screen (no bottom bar, opened from Settings): the default insets keep clear of the navigation bar.
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (state.state) {
            VaultState.NOT_SET_UP -> SetUpVault(deviceSecure, state.isBusy, actions, modifier)
            VaultState.LOCKED -> LockedVault(state.method ?: VaultUnlockMethod.BIOMETRIC, state.pendingCount, state.isBusy, actions, modifier)
            VaultState.KEY_LOST -> KeyLost(actions.onReset, modifier)
            VaultState.UNLOCKED -> UnlockedVault(state, thumbnails, actions, modifier)
        }
    }
}

/** A centered page: an icon in a rounded box, a title, text and buttons (Stitch 08's layout). */
@Composable
private fun CenteredPage(icon: Int, title: String, body: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = dimens.spaceL, vertical = dimens.spaceXl),
        verticalArrangement = Arrangement.spacedBy(dimens.spaceL, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(dimens.emptyIllustration).clip(MaterialTheme.shapes.large).background(colors.surfaceContainerLow),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = colors.primary, modifier = Modifier.size(dimens.emptyIcon))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        content()
    }
}

/**
 * Not in Stitch: what the vault is, its warnings (§6H.9), how it will open (§6H.4) and "Set up".
 * The fingerprint method needs a secure lock screen (§6H.3); a PIN or password of its own doesn't.
 */
@Composable
private fun SetUpVault(deviceSecure: Boolean, busy: Boolean, actions: VaultActions, modifier: Modifier) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    var method by rememberSaveable { mutableStateOf(if (deviceSecure) VaultUnlockMethod.BIOMETRIC else VaultUnlockMethod.PIN) }
    var askingSecret by rememberSaveable { mutableStateOf(false) }
    CenteredPage(R.drawable.ic_lock, stringResource(R.string.vault_setup_title), stringResource(R.string.vault_setup_body), modifier) {
        Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(dimens.spaceL), verticalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
                Text(stringResource(R.string.vault_warning_no_recovery), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.vault_warning_root), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
            Text(stringResource(R.string.vault_method_title), style = MaterialTheme.typography.labelMedium, color = colors.primary)
            UnlockMethodChoice(method, deviceSecure, onSelect = { method = it })
        }
        Button(
            onClick = { if (method.usesSecret) askingSecret = true else actions.onSetUp() },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget),
        ) {
            Text(stringResource(R.string.vault_setup_action))
        }
        if (!deviceSecure) {
            TextButton(onClick = actions.onOpenSecuritySettings, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
                Text(stringResource(R.string.vault_open_security_settings))
            }
        }
    }
    if (askingSecret) {
        NewSecretDialog(
            method = method,
            onConfirm = { secret ->
                askingSecret = false
                actions.onSetUpWithSecret(method, secret)
            },
            onDismiss = { askingSecret = false },
        )
    }
}

/**
 * Stitch 08-vault-locked. Biometric: one button, the system prompt itself offers the fingerprint and
 * the phone's PIN. PIN or password: the field and the button.
 */
@Composable
private fun LockedVault(method: VaultUnlockMethod, pendingCount: Int, busy: Boolean, actions: VaultActions, modifier: Modifier) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    // Not saveable: a typed PIN shouldn't outlive the screen.
    var secret by remember { mutableStateOf("") }
    val onUnlock = {
        if (!method.usesSecret) {
            actions.onUnlock()
        } else if (secret.isNotEmpty()) {
            actions.onUnlockWithSecret(secret)
            secret = ""
        }
    }
    CenteredPage(R.drawable.ic_lock, stringResource(R.string.vault_locked_title), stringResource(R.string.vault_locked_body), modifier) {
        if (pendingCount > 0) {
            Text(
                pluralStringResource(R.plurals.vault_pending, pendingCount, pendingCount),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.primary,
                textAlign = TextAlign.Center,
            )
        }
        if (method.usesSecret) {
            SecretField(
                method = method,
                value = secret,
                onValueChange = { secret = it },
                label = if (method == VaultUnlockMethod.PIN) R.string.vault_field_pin else R.string.vault_field_password,
                onDone = onUnlock,
            )
        }
        Button(onClick = onUnlock, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget)) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(ButtonDefaults.IconSize), color = colors.onPrimary)
            } else {
                Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            }
            Text(stringResource(R.string.vault_unlock), modifier = Modifier.padding(start = dimens.spaceS))
        }
        Text(stringResource(R.string.vault_security_note), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

/** §6H.4: the Keystore key was invalidated, so the files can't be decrypted any more. */
@Composable
private fun KeyLost(onReset: () -> Unit, modifier: Modifier) {
    val dimens = UfuqTheme.dimens
    var confirming by rememberSaveable { mutableStateOf(false) }
    CenteredPage(R.drawable.ic_error, stringResource(R.string.vault_key_lost_title), stringResource(R.string.vault_key_lost_body), modifier) {
        OutlinedButton(onClick = { confirming = true }, modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget)) {
            Text(stringResource(R.string.vault_reset), color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirming) {
        ConfirmDialog(
            title = stringResource(R.string.vault_reset_title),
            text = stringResource(R.string.vault_reset_body),
            confirmLabel = stringResource(R.string.vault_reset),
            destructive = true,
            onConfirm = {
                confirming = false
                onReset()
            },
            onDismiss = { confirming = false },
        )
    }
}

/** Stitch 09-vault-unlocked: banner, filters and a 2-column grid. */
@Composable
private fun UnlockedVault(state: VaultUiState, thumbnails: Map<String, ImageBitmap>, actions: VaultActions, modifier: Modifier) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    var exporting by remember { mutableStateOf<VaultItem?>(null) }
    var takingOut by remember { mutableStateOf<VaultItem?>(null) }
    var deleting by remember { mutableStateOf<VaultItem?>(null) }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxSize(),
        // Room at the bottom for the extended FAB.
        contentPadding = PaddingValues(start = dimens.spaceL, end = dimens.spaceL, top = dimens.spaceXs, bottom = dimens.emptyIllustration),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
        verticalArrangement = Arrangement.spacedBy(dimens.spaceM),
    ) {
        item(key = "banner", span = { GridItemSpan(maxLineSpan) }) {
            Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow) {
                Row(Modifier.padding(dimens.spaceM), horizontalArrangement = Arrangement.spacedBy(dimens.spaceM), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_lock), contentDescription = null, tint = colors.primary)
                    Text(stringResource(R.string.vault_banner), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        if (state.pendingCount > 0) {
            item(key = "pending", span = { GridItemSpan(maxLineSpan) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(dimens.spaceL))
                    Text(pluralStringResource(R.plurals.vault_saving, state.pendingCount, state.pendingCount), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
                HistoryFilter.entries.forEach { option ->
                    FilterChip(
                        selected = state.filter == option,
                        onClick = { actions.onFilterChange(option) },
                        label = { Text(stringResource(filterLabel(option))) },
                        leadingIcon = if (state.filter == option) {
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
        if (state.items.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(if (state.hasAny) R.string.history_no_results else R.string.vault_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = dimens.spaceXl),
                )
            }
        }
        items(state.items, key = { it.id }) { item ->
            LaunchedEffect(item.id) { actions.onNeedThumbnail(item) }
            VaultTile(
                item = item,
                thumbnail = thumbnails[item.id],
                onPlay = { actions.onPlay(item) },
                onExport = { exporting = item },
                onTakeOut = { takingOut = item },
                onDelete = { deleting = item },
                modifier = Modifier.animateItem(),
            )
        }
    }
    exporting?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.vault_export_title),
            text = stringResource(R.string.vault_export_body),
            confirmLabel = stringResource(R.string.vault_export),
            onConfirm = {
                actions.onExport(item)
                exporting = null
            },
            onDismiss = { exporting = null },
        )
    }
    takingOut?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.vault_take_out_title),
            text = stringResource(R.string.vault_take_out_body, VaultViewModel.destinationOf(item)),
            confirmLabel = stringResource(R.string.vault_take_out),
            onConfirm = {
                actions.onTakeOut(item)
                takingOut = null
            },
            onDismiss = { takingOut = null },
        )
    }
    deleting?.let { item ->
        ConfirmDialog(
            title = stringResource(R.string.vault_delete_title),
            text = stringResource(R.string.vault_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                actions.onDelete(item)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultTile(
    item: VaultItem,
    thumbnail: ImageBitmap?,
    onPlay: () -> Unit,
    onExport: () -> Unit,
    onTakeOut: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = if (menuOpen) colors.primaryContainer.copy(alpha = 0.5f) else colors.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .combinedClickable(onClick = onPlay, onLongClick = { menuOpen = true }),
        ) {
            Column(Modifier.padding(dimens.spaceS), verticalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(dimens.thumbnailCorner))
                        .background(colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbnail != null) {
                        Image(thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Icon(
                            painterResource(if (item.isAudio) R.drawable.ic_music_note else R.drawable.ic_movie),
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                        )
                    }
                    Surface(shape = MaterialTheme.shapes.extraSmall, color = colors.inverseSurface, modifier = Modifier.align(Alignment.TopStart).padding(dimens.spaceXs)) {
                        Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.padding(dimens.spaceXs / 2).size(dimens.chipIcon))
                    }
                }
                Text(item.title.ifBlank { stringResource(R.string.download_untitled) }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(size(context, item.sizeBytes), item.durationMs?.let { DateUtils.formatElapsedTime(it / 1000) }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.vault_play)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null) },
                onClick = { menuOpen = false; onPlay() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.vault_take_out)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_folder_open), contentDescription = null) },
                onClick = { menuOpen = false; onTakeOut() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.vault_export)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_download), contentDescription = null) },
                onClick = { menuOpen = false; onExport() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_delete), color = colors.error) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = colors.error) },
                onClick = { menuOpen = false; onDelete() },
            )
        }
    }
}

private fun filterLabel(filter: HistoryFilter) = when (filter) {
    HistoryFilter.ALL -> R.string.history_filter_all
    HistoryFilter.VIDEO -> R.string.picker_tab_video
    HistoryFilter.AUDIO -> R.string.picker_tab_audio
}

private fun messageRes(message: VaultMessage) = when (message) {
    VaultMessage.SET_UP_FAILED -> R.string.vault_setup_failed
    VaultMessage.UNLOCK_FAILED -> R.string.vault_unlock_failed
    VaultMessage.USE_DEVICE_CREDENTIAL -> R.string.vault_use_pin
    VaultMessage.EXPORTED -> R.string.vault_exported
    VaultMessage.EXPORT_FAILED -> R.string.vault_export_failed
    VaultMessage.TAKE_OUT_FAILED -> R.string.vault_take_out_failed
    VaultMessage.WRONG_PIN -> R.string.vault_wrong_pin
    VaultMessage.WRONG_PASSWORD -> R.string.vault_wrong_password
    VaultMessage.MOVED_IN -> R.string.history_moved_to_vault
    VaultMessage.ORIGINAL_KEPT -> R.string.history_original_kept
    VaultMessage.MOVE_FAILED -> R.string.history_move_failed
    VaultMessage.DELETE_FAILED -> R.string.vault_delete_failed
}

// Previews: locked (light, dark, Arabic) and unlocked.
@Composable
private fun VaultPreview(state: VaultUiState) {
    UfuqTheme {
        VaultScreen(state, emptyMap(), remember { SnackbarHostState() }, deviceSecure = true, actions = VaultActions())
    }
}

@Preview(name = "Locked", showBackground = true)
@Preview(name = "Locked dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Locked Arabic", showBackground = true, locale = "ar")
@Composable
private fun VaultLockedPreview() = VaultPreview(VaultUiState(state = VaultState.LOCKED, pendingCount = 1))

@Preview(name = "Locked with PIN", showBackground = true)
@Composable
private fun VaultLockedPinPreview() = VaultPreview(VaultUiState(state = VaultState.LOCKED, method = VaultUnlockMethod.PIN))

@Preview(name = "Unlocked", showBackground = true)
@Composable
private fun VaultUnlockedPreview() = VaultPreview(
    VaultUiState(
        state = VaultState.UNLOCKED,
        items = listOf(
            VaultItem("1", "Solar desalination report", "video/mp4", "mp4", 82_000_000, 936_000, false, 0, false),
            VaultItem("2", "Maqam Hijaz — oud session", "audio/mp4", "m4a", 15_000_000, 300_000, true, 0, false),
        ),
        hasAny = true,
    ),
)

@Preview(name = "Set up", showBackground = true)
@Composable
private fun VaultSetUpPreview() = VaultPreview(VaultUiState(state = VaultState.NOT_SET_UP))
