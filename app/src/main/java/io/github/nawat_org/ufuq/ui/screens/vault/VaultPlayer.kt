package io.github.nawat_org.ufuq.ui.screens.vault

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.vault.VaultDataSource
import io.github.nawat_org.ufuq.data.vault.VaultItem
import io.github.nawat_org.ufuq.data.vault.VaultManager
import io.github.nawat_org.ufuq.data.vault.VaultState
import io.github.nawat_org.ufuq.ui.components.SecureWindow
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class VaultPlayerViewModel @Inject constructor(
    savedState: SavedStateHandle,
    val vault: VaultManager,
) : ViewModel() {
    val itemId: String = savedState.get<String>(ARG_ID).orEmpty()
    val state: StateFlow<VaultState> = vault.state

    fun item(): VaultItem? = vault.items.value.firstOrNull { it.id == itemId }

    companion object {
        const val ARG_ID = "id"
    }
}

/**
 * The vault player (SPEC §6H.7): ExoPlayer on [VaultDataSource]; nothing decrypted touches disk,
 * and there is no "Open with another app". Locking closes it at once.
 */
@OptIn(markerClass = [UnstableApi::class])
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultPlayerRoute(onBack: () -> Unit, viewModel: VaultPlayerViewModel = hiltViewModel()) {
    SecureWindow()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val item = remember { viewModel.item() }
    LaunchedEffect(state, item) {
        if (state != VaultState.UNLOCKED || item == null) onBack()
    }
    if (item == null) return

    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            val source = ProgressiveMediaSource.Factory(VaultDataSource.Factory(viewModel.vault, item))
                // Not a real address: the data source ignores it and reads the vault file.
                .createMediaSource(MediaItem.fromUri("vault://item/${item.id}"))
            setMediaSource(source)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.scrim)) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        this.player = player
                        if (item.isAudio) {
                            // Audio has no picture, so the controls stay visible.
                            controllerShowTimeoutMs = 0
                            controllerHideOnTouch = false
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
