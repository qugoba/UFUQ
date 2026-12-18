package io.github.nawat_org.ufuq.ui.share

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.ui.main.AppLanguage
import io.github.nawat_org.ufuq.ui.main.MainActivity
import io.github.nawat_org.ufuq.ui.main.SettingsTheme
import io.github.nawat_org.ufuq.ui.screens.home.FormatPickerPopup
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme
import javax.inject.Inject

/**
 * The share interceptor (Phase 4, DESIGN_BRIEF §7C.3): a transparent activity that shows the format
 * picker in a small animated popup over the app the link was shared from. Extraction starts the moment the link arrives; the
 * download runs in the background (WorkManager) after the sheet closes.
 */
@AndroidEntryPoint
class ShareActivity : ComponentActivity() {
    @Inject
    lateinit var settings: SettingsStore

    private val viewModel: ShareViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLanguage.applyLayoutDirection(this)
        val sharedText = extractSharedText(intent)
        if (!viewModel.start(sharedText)) {
            Toast.makeText(this, R.string.share_no_link, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            SettingsTheme(settings) {
                ShareRoute(
                    viewModel = viewModel,
                    onOpenApp = ::openApp,
                    onAddCookies = ::openCookies,
                    onClose = ::finish,
                )
            }
        }
    }

    /** "Open app": Home shows the same link and picker, from the extraction already running. */
    private fun openApp() {
        viewModel.url?.let { startActivity(MainActivity.intentWithUrl(this, it.value)) }
        finish()
    }

    /** "Add cookies" after a login error: the app's Cookies screen, ready to log in to [site]. */
    private fun openCookies(site: String) {
        startActivity(MainActivity.intentForCookies(this, site))
        finish()
    }

    /** Browsers usually send links in EXTRA_TEXT, but some apps use ClipData or EXTRA_SUBJECT. */
    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val candidates = listOfNotNull(
            intent.getStringExtra(Intent.EXTRA_TEXT),
            intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString(),
            intent.getStringExtra(Intent.EXTRA_SUBJECT),
        )
        return candidates.firstOrNull { it.contains("http://", ignoreCase = true) || it.contains("https://", ignoreCase = true) }
            ?: candidates.firstOrNull()
    }
}

@Composable
private fun ShareRoute(viewModel: ShareViewModel, onOpenApp: () -> Unit, onAddCookies: (String) -> Unit, onClose: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    // The popup animates in at once and out before the activity finishes.
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    val close = { visible.targetState = false }

    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                ShareEvent.Enqueued -> {
                    Toast.makeText(context, R.string.enqueued_message, Toast.LENGTH_SHORT).show()
                    close()
                }
                is ShareEvent.PlaylistEnqueued -> {
                    val text = resources.getQuantityString(R.plurals.playlist_enqueued, event.count, event.count)
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                    close()
                }
                ShareEvent.EnqueueFailed -> Toast.makeText(context, R.string.enqueue_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    // Without it Android hides download progress (API 33+). The download waits for the answer, so
    // the sheet doesn't close under the permission dialog.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.pendingDownload?.let(viewModel::download)
        viewModel.pendingDownload = null
    }

    fun startDownload(pending: PendingDownload) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.pendingDownload = pending
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.download(pending)
        }
    }

    FormatPickerPopup(
        visible = visible,
        onDismissed = onClose,
        picker = state.picker,
        isEnqueueing = state.isEnqueueing,
        onRetry = viewModel::retry,
        onDownload = { choice -> startDownload(PendingDownload(choice)) },
        onDownloadPlaylist = { indexes, choice -> startDownload(PendingDownload(choice, indexes)) },
        onAddCookies = onAddCookies,
        vaultAvailable = state.vaultAvailable,
        header = { ShareHeader() },
        footer = {
            TextButton(onClick = onOpenApp, modifier = Modifier.fillMaxWidth().heightIn(min = UfuqTheme.dimens.minTouchTarget)) {
                Text(stringResource(R.string.share_open_app))
            }
        },
    )
}

/** Stitch 03-share-sheet: the logo, "Ufuq" and "Quick download". */
@Composable
private fun ShareHeader() {
    val dimens = UfuqTheme.dimens
    Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceS), verticalAlignment = Alignment.CenterVertically) {
        // The launcher icon's layers; the foreground is drawn 1.5× so its 72 dp safe zone fills the box.
        Box(Modifier.size(dimens.shareLogo).clip(MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(dimens.shareLogo * 1.5f))
        }
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.share_quick_download),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(name = "Header", showBackground = true)
@Preview(name = "Header Arabic dark", showBackground = true, locale = "ar", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ShareHeaderPreview() {
    UfuqTheme {
        Surface { ShareHeader() }
    }
}
