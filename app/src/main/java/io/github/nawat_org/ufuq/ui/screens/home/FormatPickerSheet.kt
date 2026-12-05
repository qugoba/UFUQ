package io.github.nawat_org.ufuq.ui.screens.home

import android.content.res.Configuration
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.domain.model.AudioOption
import io.github.nawat_org.ufuq.domain.model.DownloadOptionsBuilder
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.FormatItem
import io.github.nawat_org.ufuq.domain.model.MediaInfo
import io.github.nawat_org.ufuq.domain.model.StreamKind
import io.github.nawat_org.ufuq.domain.model.VideoOption
import io.github.nawat_org.ufuq.ui.components.RemoteImage
import io.github.nawat_org.ufuq.ui.components.size
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

/**
 * The format picker (DESIGN_BRIEF §7C.2). It opens at once and shows progress while extraction runs.
 * The share sheet (§7C.3) adds a [header] above it and a [footer] below it. [vaultAvailable] shows
 * "Save to encrypted vault" (SPEC §6H.1) once the vault is set up. A playlist link shows the
 * playlist picker instead; a login error offers [onAddCookies] for the site (SPEC §6F.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormatPickerSheet(
    picker: PickerState,
    isEnqueueing: Boolean,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onDownload: (DownloadChoice) -> Unit,
    onDownloadPlaylist: (indexes: List<Int>, choice: DownloadChoice) -> Unit = { _, _ -> },
    onAddCookies: (site: String) -> Unit = {},
    vaultAvailable: Boolean = false,
    header: @Composable ColumnScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    // Hidden and Expanded only: the sheet opens fully, never half-way.
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FormatPickerContent(picker, isEnqueueing, onRetry, onDownload, onDownloadPlaylist, onAddCookies, onDismiss, vaultAvailable, header, footer)
    }
}

@Composable
private fun FormatPickerContent(
    picker: PickerState,
    isEnqueueing: Boolean,
    onRetry: () -> Unit,
    onDownload: (DownloadChoice) -> Unit,
    onDownloadPlaylist: (List<Int>, DownloadChoice) -> Unit = { _, _ -> },
    onAddCookies: (String) -> Unit = {},
    onDismiss: () -> Unit = {},
    vaultAvailable: Boolean = false,
    header: @Composable ColumnScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    val dimens = UfuqTheme.dimens
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = dimens.spaceL)
            .padding(bottom = dimens.spaceXl),
        verticalArrangement = Arrangement.spacedBy(dimens.spaceL),
    ) {
        header()
        when (picker) {
            PickerState.Hidden -> Unit
            PickerState.Loading -> LoadingPicker()
            is PickerState.Failed -> if (picker.loginSite != null) {
                LoginRequiredPicker(onAddCookies = { onAddCookies(picker.loginSite) }, onCancel = onDismiss)
            } else {
                FailedPicker(picker.details, onRetry)
            }
            is PickerState.Loaded -> LoadedPicker(picker, isEnqueueing, vaultAvailable, onDownload)
            is PickerState.Playlist -> PlaylistPicker(picker, isEnqueueing, vaultAvailable, onDownloadPlaylist)
        }
        footer()
    }
}

/** Stitch 02-format-picker-loading: placeholders where the thumbnail and title will be. */
@Composable
private fun LoadingPicker() {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    val lineShape = MaterialTheme.shapes.extraSmall
    Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
        Thumbnail(url = null, placeholderColor = colors.surfaceContainerHighest)
        Column(
            modifier = Modifier.weight(1f).padding(top = dimens.spaceXs),
            verticalArrangement = Arrangement.spacedBy(dimens.spaceS),
        ) {
            Box(Modifier.fillMaxWidth().height(dimens.spaceL).clip(lineShape).background(colors.surfaceContainerHighest))
            Box(Modifier.fillMaxWidth(0.8f).height(dimens.spaceL).clip(lineShape).background(colors.surfaceContainerHighest))
            Box(Modifier.fillMaxWidth(0.4f).height(dimens.spaceM).clip(lineShape).background(colors.surfaceContainerHigh))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(dimens.progressHeight),
            trackColor = colors.surfaceContainerHighest,
        )
        Text(stringResource(R.string.picker_loading_title), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Text(stringResource(R.string.picker_loading_note), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** Stitch 02-format-picker-loading, error state: an error-container card with "Try again". */
@Composable
private fun FailedPicker(details: String, onRetry: () -> Unit) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = colors.errorContainer, contentColor = colors.onErrorContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(dimens.spaceM),
            horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_error), contentDescription = null, tint = colors.error)
            Text(stringResource(R.string.picker_error_title), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = onRetry, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
    if (details.isNotBlank()) {
        Text(
            details,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Stitch 02-format-picker-login-required: the site wants a signed-in account. */
@Composable
private fun LoginRequiredPicker(onAddCookies: () -> Unit, onCancel: () -> Unit) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = dimens.spaceS),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(dimens.spaceM),
    ) {
        Box(
            modifier = Modifier.size(dimens.emptyIcon).clip(CircleShape).background(colors.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_lock), contentDescription = null, tint = colors.onSecondaryContainer)
        }
        Text(stringResource(R.string.login_required_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.login_required_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAddCookies, modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget)) {
            Text(stringResource(R.string.login_required_action))
        }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget)) {
            Text(stringResource(R.string.action_cancel))
        }
    }
}

/** 16:9 thumbnail with 12 dp corners, as in the Home cards. */
@Composable
internal fun Thumbnail(url: String?, placeholderColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    val dimens = UfuqTheme.dimens
    val modifier = Modifier
        .width(dimens.listThumbnailWidth)
        .aspectRatio(16f / 9f)
        .clip(RoundedCornerShape(dimens.thumbnailCorner))
        .background(placeholderColor)
    if (url == null) {
        Box(modifier)
    } else {
        RemoteImage(url = url, contentDescription = stringResource(R.string.thumbnail), modifier = modifier)
    }
}

@Composable
private fun LoadedPicker(
    picker: PickerState.Loaded,
    isEnqueueing: Boolean,
    vaultAvailable: Boolean,
    onDownload: (DownloadChoice) -> Unit,
) {
    val dimens = UfuqTheme.dimens
    val options = picker.options
    val info = picker.media.info
    // 0 = video, 1 = audio. Audio-only media starts (and stays) on audio.
    var tab by rememberSaveable { mutableIntStateOf(if (options.video.isEmpty()) 1 else 0) }
    var videoIndex by rememberSaveable { mutableIntStateOf(picker.videoIndex) }
    var audioIndex by rememberSaveable { mutableIntStateOf(picker.audioIndex) }
    var toVault by rememberSaveable { mutableStateOf(false) }
    var sponsorBlock by rememberSaveable { mutableStateOf(picker.sponsorBlock) }

    Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
        Thumbnail(url = info.thumbnailUrl)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
            Text(
                info.title.ifBlank { stringResource(R.string.download_untitled) },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val details = listOfNotNull(info.uploader, info.durationSeconds?.let { DateUtils.formatElapsedTime(it.toLong()) })
            if (details.isNotEmpty()) {
                Text(
                    details.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = tab == 0,
            onClick = { tab = 0 },
            enabled = options.video.isNotEmpty(),
            shape = SegmentedButtonDefaults.itemShape(0, 2),
            icon = { Icon(painterResource(R.drawable.ic_movie), contentDescription = null) },
        ) { Text(stringResource(R.string.picker_tab_video)) }
        SegmentedButton(
            selected = tab == 1,
            onClick = { tab = 1 },
            enabled = options.audio.isNotEmpty(),
            shape = SegmentedButtonDefaults.itemShape(1, 2),
            icon = { Icon(painterResource(R.drawable.ic_music_note), contentDescription = null) },
        ) { Text(stringResource(R.string.picker_tab_audio)) }
    }

    Column(
        modifier = Modifier
            .heightIn(max = dimens.spaceXxl * 10)
            .verticalScroll(rememberScrollState())
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(dimens.spaceXs),
    ) {
        if (tab == 0) {
            options.video.forEachIndexed { index, option ->
                OptionRow(selected = index == videoIndex, onSelect = { videoIndex = index }, title = videoTitle(option), subtitle = sizeText(option.sizeBytes, option.isSizeEstimated))
            }
        } else {
            options.audio.forEachIndexed { index, option ->
                OptionRow(selected = index == audioIndex, onSelect = { audioIndex = index }, title = audioTitle(option), subtitle = audioSubtitle(option))
            }
        }
    }

    if (picker.offerSponsorBlock) SponsorBlockToggle(checked = sponsorBlock, onCheckedChange = { sponsorBlock = it })
    if (vaultAvailable) VaultToggle(checked = toVault, onCheckedChange = { toVault = it })

    Button(
        onClick = {
            val vault = vaultAvailable && toVault
            val skip = picker.offerSponsorBlock && sponsorBlock
            if (tab == 0) {
                options.video.getOrNull(videoIndex)?.let { onDownload(DownloadChoice(it.formatSelector, null, vault, skip)) }
            } else {
                options.audio.getOrNull(audioIndex)?.let { onDownload(DownloadChoice(it.formatSelector, it.convertTo, vault, skip)) }
            }
        },
        enabled = !isEnqueueing,
        modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget),
    ) {
        Icon(painterResource(R.drawable.ic_download), contentDescription = null)
        Text(stringResource(R.string.action_download), modifier = Modifier.padding(start = dimens.spaceS))
    }
}

/** "Save to encrypted vault": the file skips Downloads and goes into the vault (SPEC §6H.5). */
@Composable
internal fun VaultToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) =
    PickerSwitchRow(R.drawable.ic_lock, R.string.picker_save_to_vault, R.string.picker_save_to_vault_note, checked, onCheckedChange)

/** "Skip sponsors": SponsorBlock cuts sponsor segments (YouTube only, Phase 5). */
@Composable
internal fun SponsorBlockToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) =
    PickerSwitchRow(R.drawable.ic_movie, R.string.picker_sponsorblock, R.string.picker_sponsorblock_note, checked, onCheckedChange)

@Composable
private fun PickerSwitchRow(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes note: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val dimens = UfuqTheme.dimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.minTouchTarget)
            .clip(MaterialTheme.shapes.medium)
            .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Switch)
            .padding(horizontal = dimens.spaceM),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Stitch quality row: a rounded row whose background turns primary-container when selected. */
@Composable
internal fun OptionRow(selected: Boolean, onSelect: () -> Unit, title: String, subtitle: String?) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.minTouchTarget)
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) colors.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(horizontal = dimens.spaceM, vertical = dimens.spaceS),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
    }
}

/** "1080p60 · H.264": the frame rate is shown only above 30 fps. */
@Composable
private fun videoTitle(option: VideoOption): String = listOfNotNull(
    option.fps?.takeIf { it > 30 }?.let { stringResource(R.string.picker_height_fps, option.height, it) }
        ?: stringResource(R.string.picker_height, option.height),
    option.codec,
).joinToString(" · ")

@Composable
private fun audioTitle(option: AudioOption): String = option.convertTo?.let {
    stringResource(R.string.picker_convert_to, it.ytDlpName.uppercase())
} ?: stringResource(R.string.picker_original_audio)

@Composable
private fun audioSubtitle(option: AudioOption): String? = if (option.convertTo == null) {
    listOfNotNull(
        option.bitrateKbps?.let { stringResource(R.string.picker_kbps, it.toInt()) },
        sizeText(option.sizeBytes, estimated = true),
    ).joinToString(" · ").ifEmpty { null }
} else {
    stringResource(R.string.picker_convert_note)
}

@Composable
private fun sizeText(bytes: Long?, estimated: Boolean): String? {
    val text = size(LocalContext.current, bytes ?: return null)
    return if (estimated) stringResource(R.string.picker_size_about, text) else text
}

// Previews: light, dark and Arabic RTL.
private val previewMedia = MediaInfo(
    id = "aqz-KE-bpKQ",
    title = "Big Buck Bunny 60fps 4K - Official Blender Foundation Short Film",
    uploader = "Blender",
    thumbnailUrl = null,
    durationSeconds = 635.0,
    webpageUrl = "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
    extractor = "Youtube",
    isLive = false,
    formats = listOf(
        FormatItem("140", StreamKind.AUDIO_ONLY, "m4a", "https", null, "mp4a.40.2", null, null, null, 129.0, 10_300_000, false),
        FormatItem("299", StreamKind.VIDEO_ONLY, "mp4", "https", "avc1.64002a", null, 1920, 1080, 60.0, 4500.0, 360_000_000, false),
        FormatItem("136", StreamKind.VIDEO_ONLY, "mp4", "https", "avc1.4d401f", null, 1280, 720, 30.0, 1500.0, 120_000_000, true),
        FormatItem("401", StreamKind.VIDEO_ONLY, "mp4", "https", "av01.0.12M.08", null, 3840, 2160, 60.0, 18000.0, 1_400_000_000, false),
    ),
)

@Composable
private fun PickerPreview(picker: PickerState) {
    UfuqTheme {
        Surface {
            FormatPickerContent(picker, isEnqueueing = false, onRetry = {}, onDownload = {}, vaultAvailable = true)
        }
    }
}

private val loadedPreview = PickerState.Loaded(
    ExtractedMedia(previewMedia, "{}"),
    DownloadOptionsBuilder.build(previewMedia),
    offerSponsorBlock = true,
)

@Preview(name = "Loaded", showBackground = true)
@Composable
private fun PickerLoadedPreview() = PickerPreview(loadedPreview)

@Preview(name = "Loaded dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PickerDarkPreview() = PickerPreview(loadedPreview)

@Preview(name = "Loaded Arabic RTL", showBackground = true, locale = "ar")
@Composable
private fun PickerRtlPreview() = PickerPreview(loadedPreview)

@Preview(name = "Loading", showBackground = true)
@Composable
private fun PickerLoadingPreview() = PickerPreview(PickerState.Loading)

@Preview(name = "Error", showBackground = true, locale = "ar")
@Composable
private fun PickerErrorPreview() = PickerPreview(PickerState.Failed("ERROR: [youtube] abc: Video unavailable"))

@Preview(name = "Login required", showBackground = true)
@Composable
private fun PickerLoginPreview() = PickerPreview(PickerState.Failed("ERROR: Sign in to confirm your age", loginSite = "youtube.com"))
