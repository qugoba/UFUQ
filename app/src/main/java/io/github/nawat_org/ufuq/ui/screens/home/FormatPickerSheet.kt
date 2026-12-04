package io.github.nawat_org.ufuq.ui.screens.home

import android.content.res.Configuration
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.domain.model.AudioOption
import io.github.nawat_org.ufuq.domain.model.DownloadOptions
import io.github.nawat_org.ufuq.domain.model.DownloadOptionsBuilder
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.FormatItem
import io.github.nawat_org.ufuq.domain.model.MediaInfo
import io.github.nawat_org.ufuq.domain.model.StreamKind
import io.github.nawat_org.ufuq.domain.model.VideoOption
import io.github.nawat_org.ufuq.ui.components.RemoteImage
import io.github.nawat_org.ufuq.ui.components.size
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

/** The format picker (DESIGN_BRIEF §7C.2). It opens at once and shows progress while extraction runs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormatPickerSheet(
    picker: PickerState,
    isEnqueueing: Boolean,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onDownload: (formatSelector: String, audioFormat: AudioFormat?) -> Unit,
) {
    // Hidden and Expanded only: the sheet opens fully, never half-way.
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        FormatPickerContent(picker, isEnqueueing, onRetry, onDownload)
    }
}

@Composable
private fun FormatPickerContent(
    picker: PickerState,
    isEnqueueing: Boolean,
    onRetry: () -> Unit,
    onDownload: (String, AudioFormat?) -> Unit,
) {
    val dimens = UfuqTheme.dimens
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = dimens.spaceL)
            .padding(bottom = dimens.spaceL),
        verticalArrangement = Arrangement.spacedBy(dimens.spaceM),
    ) {
        when (picker) {
            PickerState.Hidden -> Unit
            PickerState.Loading -> {
                Text(stringResource(R.string.picker_loading_title), style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.picker_loading_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is PickerState.Failed -> {
                Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceS), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_error), contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.picker_error_title), style = MaterialTheme.typography.titleMedium)
                }
                if (picker.details.isNotBlank()) {
                    Text(
                        picker.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = dimens.minTouchTarget)) {
                    Text(stringResource(R.string.action_retry))
                }
            }
            is PickerState.Loaded -> LoadedPicker(picker.media, picker.options, isEnqueueing, onDownload)
        }
    }
}

@Composable
private fun LoadedPicker(media: ExtractedMedia, options: DownloadOptions, isEnqueueing: Boolean, onDownload: (String, AudioFormat?) -> Unit) {
    val dimens = UfuqTheme.dimens
    val info = media.info
    // 0 = video, 1 = audio. Audio-only media starts (and stays) on audio.
    var tab by rememberSaveable { mutableIntStateOf(if (options.video.isEmpty()) 1 else 0) }
    var videoIndex by rememberSaveable { mutableIntStateOf(0) }
    var audioIndex by rememberSaveable { mutableIntStateOf(0) }

    Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
        RemoteImage(
            url = info.thumbnailUrl,
            contentDescription = stringResource(R.string.thumbnail),
            modifier = Modifier.size(dimens.thumbnailWidth, dimens.thumbnailHeight).clip(MaterialTheme.shapes.small),
        )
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

    Button(
        onClick = {
            if (tab == 0) {
                options.video.getOrNull(videoIndex)?.let { onDownload(it.formatSelector, null) }
            } else {
                options.audio.getOrNull(audioIndex)?.let { onDownload(it.formatSelector, it.convertTo) }
            }
        },
        enabled = !isEnqueueing,
        modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget),
    ) {
        Icon(painterResource(R.drawable.ic_download), contentDescription = null)
        Text(stringResource(R.string.action_download), modifier = Modifier.padding(start = dimens.spaceS))
    }
}

@Composable
private fun OptionRow(selected: Boolean, onSelect: () -> Unit, title: String, subtitle: String?) {
    ListItem(
        modifier = Modifier.selectable(selected = selected, onClick = onSelect, role = Role.RadioButton),
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        supportingContent = subtitle?.let { { Text(it) } },
    ) {
        Text(title)
    }
}

@Composable
private fun videoTitle(option: VideoOption): String = listOfNotNull(
    stringResource(R.string.picker_height, option.height),
    option.codec,
    option.fps?.takeIf { it > 30 }?.let { stringResource(R.string.picker_fps, it) },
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
        androidx.compose.material3.Surface {
            FormatPickerContent(picker, isEnqueueing = false, onRetry = {}, onDownload = { _, _ -> })
        }
    }
}

private val loadedPreview = PickerState.Loaded(ExtractedMedia(previewMedia, "{}"), DownloadOptionsBuilder.build(previewMedia))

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
