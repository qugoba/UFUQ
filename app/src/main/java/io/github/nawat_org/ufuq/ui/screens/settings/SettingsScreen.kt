package io.github.nawat_org.ufuq.ui.screens.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nawat_org.ufuq.BuildConfig
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.ui.main.AppLanguage
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.local.prefs.ThemeMode
import io.github.nawat_org.ufuq.data.local.prefs.VaultAutoLock
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.data.vault.VaultUnlockMethod
import io.github.nawat_org.ufuq.ui.components.ConfirmDialog
import io.github.nawat_org.ufuq.ui.screens.vault.NewSecretDialog
import io.github.nawat_org.ufuq.ui.screens.vault.UnlockMethodDialog
import io.github.nawat_org.ufuq.ui.screens.vault.authenticate
import io.github.nawat_org.ufuq.ui.screens.vault.isDeviceSecure
import io.github.nawat_org.ufuq.ui.screens.vault.unlockMethodLabel
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

private const val SOURCE_URL = "https://github.com/qugoba/UFUQ"

@Composable
fun SettingsRoute(onOpenCookies: () -> Unit = {}, onOpenVault: () -> Unit = {}, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val engine by viewModel.engineUiState.collectAsStateWithLifecycle()
    val vault by viewModel.vaultUiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    // Read once: choosing a language recreates the screen.
    val language = remember { AppLanguage.current(context) }
    val snackbar = remember { SnackbarHostState() }
    val messageTexts = mapOf(
        SettingsMessage.UPDATED to stringResource(R.string.settings_engine_updated),
        SettingsMessage.UP_TO_DATE to stringResource(R.string.settings_engine_up_to_date),
        SettingsMessage.FAILED to stringResource(R.string.settings_engine_update_failed),
        SettingsMessage.HISTORY_CLEARED to stringResource(R.string.settings_history_cleared),
        SettingsMessage.VAULT_METHOD_CHANGED to stringResource(R.string.vault_method_changed),
        SettingsMessage.VAULT_METHOD_FAILED to stringResource(R.string.vault_method_change_failed),
    )
    LaunchedEffect(Unit) {
        viewModel.messageFlow.collect { snackbar.showSnackbar(messageTexts.getValue(it)) }
    }
    // Switching the vault to the biometric method: the auth-bound key needs the user first (§6H.3).
    val promptTitle = stringResource(R.string.vault_prompt_title)
    val promptSubtitle = stringResource(R.string.vault_prompt_subtitle)
    LaunchedEffect(Unit) {
        viewModel.vaultAuthenticationFlow.collect {
            val host = activity as? FragmentActivity ?: return@collect
            authenticate(host, promptTitle, promptSubtitle, onSuccess = viewModel::finishVaultBiometric, onError = { message ->
                message?.let { launch { snackbar.showSnackbar(it.toString()) } }
            })
        }
    }

    // Notifications (API 33+): shown until granted, so a user who said no can still allow them.
    fun notificationsGranted() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    var notificationsAllowed by remember { mutableStateOf(notificationsGranted()) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsAllowed = granted
        // After two refusals Android stops asking; then only the system settings can allow them.
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startActivitySafely(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }
    }

    SettingsScreen(
        state = state,
        engine = engine,
        vault = vault,
        deviceSecure = isDeviceSecure(context),
        language = language,
        snackbar = snackbar,
        showNotificationsRow = !notificationsAllowed,
        actions = SettingsActions(
            onDefaultHeight = viewModel::setDefaultHeight,
            onDefaultAudio = viewModel::setDefaultAudio,
            onConcurrentDownloads = viewModel::setConcurrentDownloads,
            onAllowNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            onUpdateEngine = viewModel::updateEngine,
            onAutoUpdate = viewModel::setAutoUpdateEngine,
            onAria2c = viewModel::setUseAria2c,
            onParallel = viewModel::setParallelStreams,
            onOpenCookies = onOpenCookies,
            onThemeMode = viewModel::setThemeMode,
            onDynamicColor = viewModel::setDynamicColor,
            onHistoryEnabled = viewModel::setHistoryEnabled,
            onClearHistory = viewModel::clearHistory,
            onVaultAutoLock = viewModel::setVaultAutoLock,
            onOpenVault = onOpenVault,
            onVaultSecret = viewModel::changeVaultToSecret,
            onVaultBiometric = viewModel::startVaultBiometric,
            onLanguage = { language -> activity?.let { AppLanguage.set(it, language) } },
            onSourceCode = { context.startActivitySafely(Intent(Intent.ACTION_VIEW, SOURCE_URL.toUri())) },
        ),
    )
}

private fun android.content.Context.startActivitySafely(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Nothing to open it with: the row simply does nothing.
    }
}

data class SettingsActions(
    val onDefaultHeight: (Int?) -> Unit = {},
    val onDefaultAudio: (AudioFormat?) -> Unit = {},
    val onConcurrentDownloads: (Int) -> Unit = {},
    val onAllowNotifications: () -> Unit = {},
    val onUpdateEngine: () -> Unit = {},
    val onAutoUpdate: (Boolean) -> Unit = {},
    val onAria2c: (Boolean) -> Unit = {},
    val onParallel: (Boolean) -> Unit = {},
    val onOpenCookies: () -> Unit = {},
    val onThemeMode: (ThemeMode) -> Unit = {},
    val onDynamicColor: (Boolean) -> Unit = {},
    val onHistoryEnabled: (enabled: Boolean, clearExisting: Boolean) -> Unit = { _, _ -> },
    val onClearHistory: (deleteFiles: Boolean) -> Unit = {},
    val onVaultAutoLock: (VaultAutoLock) -> Unit = {},
    val onOpenVault: () -> Unit = {},
    val onVaultSecret: (VaultUnlockMethod, String) -> Unit = { _, _ -> },
    val onVaultBiometric: () -> Unit = {},
    val onLanguage: (AppLanguage) -> Unit = {},
    val onSourceCode: () -> Unit = {},
)

/** Layout from design/screens/06-settings. A bottom-bar tab; the vault opens from here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    engine: EngineState,
    vault: VaultSettings,
    deviceSecure: Boolean,
    language: AppLanguage,
    snackbar: SnackbarHostState,
    showNotificationsRow: Boolean,
    actions: SettingsActions,
) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    var dialog by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }
    var newSecretFor by rememberSaveable { mutableStateOf<VaultUnlockMethod?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.headlineSmall) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        // The app's bottom bar already covers the navigation bar inset.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = dimens.spaceL, vertical = dimens.spaceL),
            verticalArrangement = Arrangement.spacedBy(dimens.spaceXl),
        ) {
            Section(R.string.settings_downloads) {
                ValueRow(R.string.settings_default_quality, heightLabel(state.defaultHeight)) { dialog = SettingsDialog.QUALITY }
                ValueRow(R.string.settings_audio_format, audioLabel(state.defaultAudio)) { dialog = SettingsDialog.AUDIO }
                SettingRow(title = stringResource(R.string.settings_concurrent)) {
                    SingleChoiceSegmentedButtonRow {
                        val counts = 1..SettingsStore.MAX_CONCURRENT_DOWNLOADS_LIMIT
                        counts.forEach { count ->
                            SegmentedButton(
                                selected = state.concurrentDownloads == count,
                                onClick = { actions.onConcurrentDownloads(count) },
                                shape = SegmentedButtonDefaults.itemShape(count - 1, counts.last),
                                icon = {},
                            ) { Text(count.toString()) }
                        }
                    }
                }
                // Fixed by design: the MediaStore copy to Download/Ufuq is the only export path.
                SettingRow(title = stringResource(R.string.settings_folder), summary = stringResource(R.string.settings_folder_path)) {
                    Icon(painterResource(R.drawable.ic_folder_open), contentDescription = null, tint = colors.onSurfaceVariant)
                }
                if (showNotificationsRow) {
                    SettingRow(
                        title = stringResource(R.string.settings_notifications),
                        summary = stringResource(R.string.settings_notifications_summary),
                        onClick = actions.onAllowNotifications,
                    ) {
                        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.onSurfaceVariant)
                    }
                }
            }

            Section(R.string.settings_engine) {
                SettingRow(title = stringResource(R.string.settings_ytdlp_version)) {
                    Text(engine.version ?: "…", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                SettingRow(
                    title = stringResource(R.string.settings_update_engine),
                    titleColor = colors.primary,
                    onClick = actions.onUpdateEngine.takeUnless { engine.isUpdating },
                ) {
                    if (engine.isUpdating) {
                        CircularProgressIndicator(modifier = Modifier.size(dimens.spaceXl))
                    } else {
                        Icon(painterResource(R.drawable.ic_system_update), contentDescription = null, tint = colors.primary)
                    }
                }
                SwitchRow(R.string.settings_auto_update, R.string.settings_auto_update_summary, state.autoUpdateEngine, actions.onAutoUpdate)
                SwitchRow(R.string.settings_aria2c, R.string.settings_aria2c_summary, state.useAria2c, actions.onAria2c)
                SwitchRow(R.string.settings_parallel, R.string.settings_parallel_summary, state.parallelStreams, actions.onParallel)
            }

            Section(R.string.settings_privacy) {
                SettingRow(
                    title = stringResource(R.string.settings_save_history),
                    summary = stringResource(R.string.settings_save_history_summary),
                    modifier = Modifier.toggleable(
                        value = state.historyEnabled,
                        role = Role.Switch,
                        // Turning it off asks whether to clear what is kept (SPEC §6G).
                        onValueChange = { on -> if (on) actions.onHistoryEnabled(true, false) else dialog = SettingsDialog.HISTORY_OFF },
                    ),
                ) {
                    Switch(checked = state.historyEnabled, onCheckedChange = null)
                }
                SettingRow(title = stringResource(R.string.settings_clear_history), titleColor = colors.error, onClick = { dialog = SettingsDialog.CLEAR_HISTORY }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = colors.error)
                }
            }

            Section(R.string.settings_vault) {
                SettingRow(title = stringResource(R.string.vault_open), summary = stringResource(vaultStateLabel(vault.state)), onClick = actions.onOpenVault) {
                    Icon(painterResource(R.drawable.ic_lock), contentDescription = null, tint = colors.primary)
                }
                val method = vault.method
                if (method != null && vault.state != VaultState.NOT_SET_UP && vault.state != VaultState.KEY_LOST) {
                    val unlocked = vault.state == VaultState.UNLOCKED
                    val label = stringResource(unlockMethodLabel(method))
                    SettingRow(
                        title = stringResource(R.string.settings_vault_method),
                        summary = if (unlocked) label else stringResource(R.string.settings_vault_method_locked, label),
                        onClick = (if (unlocked) ({ dialog = SettingsDialog.VAULT_METHOD }) else actions.onOpenVault).takeUnless { vault.isChanging },
                    ) {
                        if (vault.isChanging) {
                            CircularProgressIndicator(modifier = Modifier.size(dimens.spaceXl))
                        } else {
                            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = colors.onSurfaceVariant)
                        }
                    }
                }
                ValueRow(R.string.settings_vault_auto_lock, stringResource(autoLockLabel(state.vaultAutoLock))) { dialog = SettingsDialog.AUTO_LOCK }
            }

            Section(R.string.settings_cookies) {
                ValueRow(
                    R.string.settings_cookies,
                    if (state.cookieSites == 0) {
                        stringResource(R.string.settings_cookies_none)
                    } else {
                        pluralStringResource(R.plurals.cookies_sites, state.cookieSites, state.cookieSites)
                    },
                    onClick = actions.onOpenCookies,
                )
            }

            Section(R.string.settings_appearance) {
                ValueRow(R.string.settings_theme, stringResource(themeLabel(state.themeMode))) { dialog = SettingsDialog.THEME }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SwitchRow(R.string.settings_dynamic_color, R.string.settings_dynamic_color_summary, state.dynamicColor, actions.onDynamicColor)
                }
                ValueRow(R.string.settings_language, stringResource(languageLabel(language))) { dialog = SettingsDialog.LANGUAGE }
            }

            Section(R.string.settings_about) {
                SettingRow(title = stringResource(R.string.settings_version)) {
                    Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                SettingRow(title = stringResource(R.string.settings_license)) {
                    Text(stringResource(R.string.settings_license_name), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                SettingRow(title = stringResource(R.string.settings_source), onClick = actions.onSourceCode) {
                    Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, tint = colors.onSurfaceVariant)
                }
                Text(
                    stringResource(R.string.publisher),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = dimens.spaceL, vertical = dimens.spaceS),
                )
            }
        }
    }

    when (dialog) {
        SettingsDialog.QUALITY -> ChoiceDialog(
            title = R.string.settings_default_quality,
            options = SettingsViewModel.HEIGHTS,
            selected = state.defaultHeight,
            label = { heightLabel(it) },
            onSelect = actions.onDefaultHeight,
            onDismiss = { dialog = null },
        )
        SettingsDialog.AUDIO -> ChoiceDialog(
            title = R.string.settings_audio_format,
            options = SettingsViewModel.AUDIO_FORMATS,
            selected = state.defaultAudio,
            label = { audioLabel(it) },
            onSelect = actions.onDefaultAudio,
            onDismiss = { dialog = null },
        )
        SettingsDialog.THEME -> ChoiceDialog(
            title = R.string.settings_theme,
            options = ThemeMode.entries,
            selected = state.themeMode,
            label = { stringResource(themeLabel(it)) },
            onSelect = actions.onThemeMode,
            onDismiss = { dialog = null },
        )
        SettingsDialog.HISTORY_OFF -> ConfirmDialog(
            title = stringResource(R.string.settings_history_off_title),
            text = stringResource(R.string.settings_history_off_body),
            confirmLabel = stringResource(R.string.settings_history_off_confirm),
            checkboxLabel = stringResource(R.string.settings_history_off_clear),
            onConfirm = { clear ->
                actions.onHistoryEnabled(false, clear)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.CLEAR_HISTORY -> ConfirmDialog(
            title = stringResource(R.string.settings_clear_history_title),
            text = stringResource(R.string.settings_clear_history_body),
            confirmLabel = stringResource(R.string.settings_clear_history_confirm),
            checkboxLabel = stringResource(R.string.settings_clear_history_files),
            destructive = true,
            onConfirm = { deleteFiles ->
                actions.onClearHistory(deleteFiles)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.LANGUAGE -> ChoiceDialog(
            title = R.string.settings_language,
            options = AppLanguage.entries,
            selected = language,
            label = { stringResource(languageLabel(it)) },
            onSelect = { if (it != language) actions.onLanguage(it) },
            onDismiss = { dialog = null },
        )
        SettingsDialog.VAULT_METHOD -> UnlockMethodDialog(
            current = vault.method,
            deviceSecure = deviceSecure,
            onSelect = { method -> if (method.usesSecret) newSecretFor = method else actions.onVaultBiometric() },
            onDismiss = { dialog = null },
        )
        SettingsDialog.AUTO_LOCK -> ChoiceDialog(
            title = R.string.settings_vault_auto_lock,
            options = VaultAutoLock.entries,
            selected = state.vaultAutoLock,
            label = { stringResource(autoLockLabel(it)) },
            onSelect = actions.onVaultAutoLock,
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
    newSecretFor?.let { method ->
        NewSecretDialog(
            method = method,
            onConfirm = { secret ->
                newSecretFor = null
                actions.onVaultSecret(method, secret)
            },
            onDismiss = { newSecretFor = null },
        )
    }
}

private enum class SettingsDialog { QUALITY, AUDIO, THEME, HISTORY_OFF, CLEAR_HISTORY, AUTO_LOCK, LANGUAGE, VAULT_METHOD }

private fun vaultStateLabel(state: VaultState) = when (state) {
    VaultState.NOT_SET_UP -> R.string.settings_vault_not_set_up
    VaultState.LOCKED -> R.string.settings_vault_locked
    VaultState.UNLOCKED -> R.string.settings_vault_unlocked
    VaultState.KEY_LOST -> R.string.settings_vault_key_lost
}

@StringRes
private fun languageLabel(language: AppLanguage): Int = when (language) {
    AppLanguage.SYSTEM -> R.string.settings_language_system
    AppLanguage.ARABIC -> R.string.language_arabic
    AppLanguage.ENGLISH -> R.string.language_english
}

private fun autoLockLabel(policy: VaultAutoLock) = when (policy) {
    VaultAutoLock.IMMEDIATELY -> R.string.settings_auto_lock_immediately
    VaultAutoLock.ONE_MINUTE -> R.string.settings_auto_lock_one_minute
    VaultAutoLock.FIVE_MINUTES -> R.string.settings_auto_lock_five_minutes
}

@Composable
private fun Section(@StringRes title: Int, content: @Composable () -> Unit) {
    val dimens = UfuqTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = dimens.spaceXs),
        )
        content()
    }
}

/** One settings row: title and optional summary at the start, [trailing] at the end. */
@Composable
private fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val dimens = UfuqTheme.dimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.minTouchTarget)
            .clip(MaterialTheme.shapes.medium)
            .then(modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = dimens.spaceL, vertical = dimens.spaceM),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dimens.spaceXs / 2)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }
}

/** A row that opens a choice: the current value under the title and a chevron at the end. */
@Composable
private fun ValueRow(@StringRes title: Int, value: String, onClick: () -> Unit) {
    SettingRow(title = stringResource(title), summary = value, onClick = onClick) {
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchRow(@StringRes title: Int, @StringRes summary: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row toggles, so the touch target is the row; the switch only shows the state.
    SettingRow(
        title = stringResource(title),
        summary = stringResource(summary),
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    ) {
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> ChoiceDialog(
    @StringRes title: Int,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val dimens = UfuqTheme.dimens
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = dimens.minTouchTarget)
                            .clip(MaterialTheme.shapes.medium)
                            .selectable(selected = option == selected, role = Role.RadioButton) {
                                onSelect(option)
                                onDismiss()
                            }
                            .padding(horizontal = dimens.spaceS),
                        horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        Text(label(option), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun heightLabel(height: Int?): String =
    height?.let { stringResource(R.string.picker_height, it) } ?: stringResource(R.string.settings_quality_best)

@Composable
private fun audioLabel(format: AudioFormat?): String =
    format?.ytDlpName?.uppercase() ?: stringResource(R.string.settings_audio_original)

private fun themeLabel(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

// Previews: light, dark and Arabic RTL.
@Composable
private fun SettingsPreview() {
    UfuqTheme {
        SettingsScreen(
            state = SettingsUiState(defaultHeight = 720),
            engine = EngineState(version = "2026.11.23"),
            vault = VaultSettings(VaultState.LOCKED, VaultUnlockMethod.PIN),
            deviceSecure = true,
            language = AppLanguage.SYSTEM,
            snackbar = remember { SnackbarHostState() },
            showNotificationsRow = true,
            actions = SettingsActions(),
        )
    }
}

@Preview(name = "Settings", showBackground = true, heightDp = 1400)
@Composable
private fun SettingsLightPreview() = SettingsPreview()

@Preview(name = "Settings dark", showBackground = true, heightDp = 1400, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsDarkPreview() = SettingsPreview()

@Preview(name = "Settings Arabic RTL", showBackground = true, heightDp = 1400, locale = "ar")
@Composable
private fun SettingsRtlPreview() = SettingsPreview()
