package io.github.nawat_org.ufuq.ui.screens.cookies

import android.content.res.Configuration
import android.text.format.DateUtils
import android.webkit.CookieManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.cookies.CookieProfile
import io.github.nawat_org.ufuq.ui.components.ConfirmDialog
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

/**
 * Settings → Cookies (SPEC §6F.4, Stitch 07). [suggestedSite] comes from a "Login required" error
 * and offers to log in to that site at once; [savedSite] is set by the login screen when it saved.
 */
@Composable
fun CookiesRoute(
    onBack: () -> Unit,
    onLogin: (LoginSite) -> Unit,
    suggestedSite: String? = null,
    savedSite: String? = null,
    onSavedShown: () -> Unit = {},
    viewModel: CookiesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::import)
    }

    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            val text = when (event) {
                is CookiesEvent.Imported -> resources.getQuantityString(R.plurals.cookies_imported, event.sites, event.sites)
                CookiesEvent.ImportFailed -> resources.getString(R.string.cookies_import_failed)
                is CookiesEvent.Saved -> resources.getString(R.string.cookies_saved, event.site)
                CookiesEvent.Cleared -> resources.getString(R.string.cookies_cleared)
            }
            snackbar.showSnackbar(text)
        }
    }
    LaunchedEffect(savedSite) {
        if (savedSite != null) {
            snackbar.showSnackbar(resources.getString(R.string.cookies_saved, savedSite))
            onSavedShown()
        }
    }

    CookiesScreen(
        state = state,
        snackbar = snackbar,
        suggestedSite = suggestedSite?.takeIf { site -> state.profiles.none { it.site == site && it.enabled } },
        actions = CookiesActions(
            onBack = onBack,
            onAcceptWarning = viewModel::acceptWarning,
            onLogin = onLogin,
            // Cookie exports are plain text; some file managers call them octet-stream.
            onImport = { importLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) },
            onToggle = viewModel::setEnabled,
            onRemove = viewModel::remove,
            onClearAll = {
                viewModel.clearAll()
                // The login WebView's own sign-ins go too (§6F.4).
                CookieManager.getInstance().apply {
                    removeAllCookies(null)
                    flush()
                }
            },
        ),
    )
}

data class CookiesActions(
    val onBack: () -> Unit = {},
    val onAcceptWarning: () -> Unit = {},
    val onLogin: (LoginSite) -> Unit = {},
    val onImport: () -> Unit = {},
    val onToggle: (site: String, enabled: Boolean) -> Unit = { _, _ -> },
    val onRemove: (site: String) -> Unit = {},
    val onClearAll: () -> Unit = {},
)

private enum class CookiesDialog { WARNING_FOR_LOGIN, WARNING_FOR_IMPORT, CHOOSE_SITE, OTHER_SITE, CLEAR_ALL }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CookiesScreen(
    state: CookiesUiState,
    snackbar: SnackbarHostState,
    actions: CookiesActions,
    suggestedSite: String? = null,
) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    var dialog by rememberSaveable { mutableStateOf<CookiesDialog?>(null) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }

    // The one-time warning (§6F.5) comes before the first login or import.
    fun startLogin() {
        dialog = if (state.warningAccepted) CookiesDialog.CHOOSE_SITE else CookiesDialog.WARNING_FOR_LOGIN
    }

    fun startImport() {
        if (state.warningAccepted) actions.onImport() else dialog = CookiesDialog.WARNING_FOR_IMPORT
    }

    var pendingSite by remember { mutableStateOf<LoginSite?>(null) }
    fun login(site: LoginSite) {
        if (state.warningAccepted) {
            actions.onLogin(site)
        } else {
            pendingSite = site
            dialog = CookiesDialog.WARNING_FOR_LOGIN
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.cookies_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Box {
                ExtendedFloatingActionButton(
                    onClick = { menuOpen = true },
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text(stringResource(R.string.cookies_add)) },
                    containerColor = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                    modifier = Modifier.navigationBarsPadding(),
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cookies_login)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            startLogin()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cookies_import)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_folder_open), contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            startImport()
                        },
                    )
                }
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = dimens.spaceL,
                end = dimens.spaceL,
                top = dimens.spaceL,
                // Room for the FAB and the navigation bar.
                bottom = dimens.spaceXxl * 4,
            ),
            verticalArrangement = Arrangement.spacedBy(dimens.spaceM),
        ) {
            suggestedSite?.let { site ->
                item(key = "suggested") {
                    SuggestedSiteCard(site, onLogin = { LoginSite.forSite(site)?.let(::login) })
                }
            }
            if (state.profiles.isEmpty()) {
                item(key = "empty") { EmptyCookies() }
            } else {
                items(state.profiles, key = { it.site }) { profile ->
                    ProfileCard(
                        profile = profile,
                        onToggle = { actions.onToggle(profile.site, it) },
                        onLongPress = { removing = profile.site },
                        modifier = Modifier.animateItem(),
                    )
                }
                item(key = "hint") {
                    Text(
                        stringResource(R.string.cookies_remove_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = dimens.spaceXs),
                    )
                }
                item(key = "clear") {
                    OutlinedButton(
                        onClick = { dialog = CookiesDialog.CLEAR_ALL },
                        modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget).padding(top = dimens.spaceS),
                    ) { Text(stringResource(R.string.cookies_clear_all), color = colors.error) }
                }
            }
        }
    }

    when (dialog) {
        CookiesDialog.WARNING_FOR_LOGIN, CookiesDialog.WARNING_FOR_IMPORT -> {
            val forImport = dialog == CookiesDialog.WARNING_FOR_IMPORT
            CookieWarningDialog(
                onAccept = {
                    actions.onAcceptWarning()
                    dialog = null
                    val site = pendingSite
                    pendingSite = null
                    when {
                        forImport -> actions.onImport()
                        site != null -> actions.onLogin(site)
                        else -> dialog = CookiesDialog.CHOOSE_SITE
                    }
                },
                onDismiss = {
                    pendingSite = null
                    dialog = null
                },
            )
        }
        CookiesDialog.CHOOSE_SITE -> ChooseSiteDialog(
            onChoose = { site ->
                dialog = null
                actions.onLogin(site)
            },
            onOther = { dialog = CookiesDialog.OTHER_SITE },
            onDismiss = { dialog = null },
        )
        CookiesDialog.OTHER_SITE -> OtherSiteDialog(
            onConfirm = { site ->
                dialog = null
                actions.onLogin(site)
            },
            onDismiss = { dialog = null },
        )
        CookiesDialog.CLEAR_ALL -> ConfirmDialog(
            title = stringResource(R.string.cookies_clear_all_title),
            text = stringResource(R.string.cookies_clear_all_body),
            confirmLabel = stringResource(R.string.cookies_clear_all),
            onConfirm = {
                dialog = null
                actions.onClearAll()
            },
            onDismiss = { dialog = null },
            destructive = true,
        )
        null -> Unit
    }

    removing?.let { site ->
        ConfirmDialog(
            title = stringResource(R.string.cookies_remove_title, site),
            text = stringResource(R.string.cookies_remove_body),
            confirmLabel = stringResource(R.string.action_remove),
            onConfirm = {
                removing = null
                actions.onRemove(site)
            },
            onDismiss = { removing = null },
            destructive = true,
        )
    }
}

/** Stitch 07 profile card: letter avatar, site, "14 cookies · imported Dec 4", switch. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProfileCard(profile: CookieProfile, onToggle: (Boolean) -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    val count = pluralStringResource(R.plurals.cookies_count, profile.cookieCount, profile.cookieCount)
    val date = DateUtils.getRelativeTimeSpanString(profile.importedAt, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(colors.surfaceContainerLow)
            .combinedClickable(
                role = Role.Switch,
                onClick = { onToggle(!profile.enabled) },
                onLongClick = onLongPress,
            )
            .padding(dimens.spaceL),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(dimens.spaceXxl + dimens.spaceS).clip(CircleShape).background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(profile.site.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(profile.site, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.cookies_profile_details, count, date),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Switch(checked = profile.enabled, onCheckedChange = null)
    }
}

/** Shown when a download failed for lack of a login on [site] (Stitch 02-login-required). */
@Composable
private fun SuggestedSiteCard(site: String, onLogin: () -> Unit) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Column(modifier = Modifier.fillMaxWidth().padding(dimens.spaceL), verticalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
            Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_lock), contentDescription = null)
                Text(stringResource(R.string.cookies_suggested, site), style = MaterialTheme.typography.titleSmall)
            }
            FilledTonalButton(onClick = onLogin, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
                Text(stringResource(R.string.cookies_suggested_action, site))
            }
        }
    }
}

@Composable
private fun EmptyCookies() {
    val dimens = UfuqTheme.dimens
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = dimens.spaceXxl, horizontal = dimens.spaceL),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(dimens.spaceS),
    ) {
        Icon(
            painterResource(R.drawable.ic_lock),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(dimens.emptyIcon),
        )
        Spacer(Modifier.size(dimens.spaceS))
        Text(stringResource(R.string.cookies_empty_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.cookies_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Stitch 07's one-time dialog, with the extra points of SPEC §6F.5. */
@Composable
private fun CookieWarningDialog(onAccept: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null) },
        title = { Text(stringResource(R.string.cookies_warning_title)) },
        text = { Text(stringResource(R.string.cookies_warning_body)) },
        confirmButton = { TextButton(onClick = onAccept) { Text(stringResource(R.string.cookies_warning_accept)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ChooseSiteDialog(onChoose: (LoginSite) -> Unit, onOther: () -> Unit, onDismiss: () -> Unit) {
    val dimens = UfuqTheme.dimens
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cookies_choose_site)) },
        text = {
            Column {
                LoginSite.KNOWN.forEach { site ->
                    SiteRow(site.label, onClick = { onChoose(site) })
                }
                SiteRow(stringResource(R.string.cookies_other_site), onClick = onOther)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        modifier = Modifier.padding(vertical = dimens.spaceS),
    )
}

@Composable
private fun SiteRow(label: String, onClick: () -> Unit) {
    val dimens = UfuqTheme.dimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.minTouchTarget)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = dimens.spaceS),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = false, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun OtherSiteDialog(onConfirm: (LoginSite) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val site = LoginSite.fromInput(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cookies_other_site_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.cookies_other_site_hint)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { site?.let(onConfirm) }, enabled = site != null) { Text(stringResource(R.string.cookies_login)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

// Previews: light, dark and Arabic RTL.
private val previewState = CookiesUiState(
    profiles = listOf(
        CookieProfile("youtube.com", 14, System.currentTimeMillis() - DateUtils.DAY_IN_MILLIS, enabled = true),
        CookieProfile("example.org", 8, System.currentTimeMillis() - 7 * DateUtils.DAY_IN_MILLIS, enabled = false),
    ),
    warningAccepted = true,
)

@Composable
private fun CookiesPreview(state: CookiesUiState = previewState, suggested: String? = null) {
    UfuqTheme { CookiesScreen(state, remember { SnackbarHostState() }, CookiesActions(), suggested) }
}

@Preview(name = "Cookies", showBackground = true)
@Composable
private fun CookiesLightPreview() = CookiesPreview()

@Preview(name = "Cookies dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CookiesDarkPreview() = CookiesPreview()

@Preview(name = "Cookies Arabic RTL, suggested site", showBackground = true, locale = "ar")
@Composable
private fun CookiesRtlPreview() = CookiesPreview(suggested = "example.org")

@Preview(name = "Cookies empty", showBackground = true)
@Composable
private fun CookiesEmptyPreview() = CookiesPreview(CookiesUiState())
