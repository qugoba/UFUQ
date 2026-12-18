package io.github.nawat_org.ufuq.ui.screens.home

import android.content.res.Configuration
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaInfo
import io.github.nawat_org.ufuq.domain.model.PlaylistEntry
import io.github.nawat_org.ufuq.domain.model.PlaylistFormats
import io.github.nawat_org.ufuq.domain.model.PlaylistInfo
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

/**
 * Playlist selection (Phase 5): every entry starts selected; one quality or audio format applies to
 * all of them, and each becomes its own download.
 */
@Composable
internal fun ColumnScope.PlaylistPicker(
    picker: PickerState.Playlist,
    isEnqueueing: Boolean,
    vaultAvailable: Boolean,
    onDownload: (indexes: List<Int>, choice: DownloadChoice) -> Unit,
) {
    val dimens = UfuqTheme.dimens
    val colors = MaterialTheme.colorScheme
    val entries = picker.playlist.entries
    // Saved as a list: a Set isn't saveable as it is.
    var unselected by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var heightIndex by rememberSaveable { mutableIntStateOf(picker.heightIndex) }
    var audioIndex by rememberSaveable { mutableIntStateOf(picker.audioIndex) }
    var toVault by rememberSaveable { mutableStateOf(false) }
    var sponsorBlock by rememberSaveable { mutableStateOf(picker.sponsorBlock) }
    val selectedCount = entries.size - unselected.size

    Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceM)) {
        Thumbnail(url = entries.firstNotNullOfOrNull { it.thumbnailUrl } ?: picker.media.info.thumbnailUrl)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
            Text(
                picker.playlist.title.ifBlank { stringResource(R.string.download_untitled) },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val count = pluralStringResource(R.plurals.playlist_count, entries.size, entries.size)
            Text(
                listOfNotNull(picker.playlist.uploader, count).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    // Select all: ticked, empty, or partly (some unticked).
    val allState = when {
        unselected.isEmpty() -> ToggleableState.On
        selectedCount == 0 -> ToggleableState.Off
        else -> ToggleableState.Indeterminate
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.minTouchTarget)
            .clip(MaterialTheme.shapes.medium)
            .toggleable(
                value = allState == ToggleableState.On,
                role = Role.Checkbox,
                onValueChange = { all -> unselected = if (all) emptyList() else entries.indices.toList() },
            )
            .padding(horizontal = dimens.spaceS),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(state = allState, onClick = null)
        Text(stringResource(R.string.playlist_select_all), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(
            pluralStringResource(R.plurals.playlist_selected, selectedCount, selectedCount),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }

    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainer) {
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = dimens.spaceXxl * 8)) {
            itemsIndexed(entries, key = { index, entry -> "${index}_${entry.url}" }) { index, entry ->
                EntryRow(
                    index = index,
                    entry = entry,
                    selected = index !in unselected,
                    onToggle = { selected -> unselected = if (selected) unselected - index else unselected + index },
                )
            }
        }
    }

    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = tab == 0,
            onClick = { tab = 0 },
            shape = SegmentedButtonDefaults.itemShape(0, 2),
            icon = { Icon(painterResource(R.drawable.ic_movie), contentDescription = null) },
        ) { Text(stringResource(R.string.picker_tab_video)) }
        SegmentedButton(
            selected = tab == 1,
            onClick = { tab = 1 },
            shape = SegmentedButtonDefaults.itemShape(1, 2),
            icon = { Icon(painterResource(R.drawable.ic_music_note), contentDescription = null) },
        ) { Text(stringResource(R.string.picker_tab_audio)) }
    }

    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceS),
    ) {
        if (tab == 0) {
            PlaylistFormats.HEIGHTS.forEachIndexed { index, height ->
                FilterChip(
                    selected = index == heightIndex,
                    onClick = { heightIndex = index },
                    label = {
                        Text(height?.let { stringResource(R.string.picker_height, it) } ?: stringResource(R.string.playlist_quality_best))
                    },
                )
            }
        } else {
            PlaylistFormats.AUDIO.forEachIndexed { index, format ->
                FilterChip(
                    selected = index == audioIndex,
                    onClick = { audioIndex = index },
                    label = {
                        Text(format?.let { stringResource(R.string.picker_convert_to, it.ytDlpName.uppercase()) } ?: stringResource(R.string.picker_original_audio))
                    },
                )
            }
        }
    }

    if (picker.offerSponsorBlock) SponsorBlockToggle(checked = sponsorBlock, onCheckedChange = { sponsorBlock = it })
    if (vaultAvailable) VaultToggle(checked = toVault, onCheckedChange = { toVault = it })

    Button(
        onClick = {
            val choice = if (tab == 0) {
                DownloadChoice(PlaylistFormats.videoSelector(PlaylistFormats.HEIGHTS[heightIndex]), null)
            } else {
                DownloadChoice(PlaylistFormats.AUDIO_SELECTOR, PlaylistFormats.AUDIO[audioIndex])
            }.copy(toVault = vaultAvailable && toVault, sponsorBlock = picker.offerSponsorBlock && sponsorBlock)
            onDownload(entries.indices.filter { it !in unselected }, choice)
        },
        enabled = !isEnqueueing && selectedCount > 0,
        modifier = Modifier.fillMaxWidth().heightIn(min = dimens.minTouchTarget),
    ) {
        Icon(painterResource(R.drawable.ic_download), contentDescription = null)
        Text(
            pluralStringResource(R.plurals.playlist_download, selectedCount, selectedCount),
            modifier = Modifier.padding(start = dimens.spaceS),
        )
    }
}

@Composable
private fun EntryRow(index: Int, entry: PlaylistEntry, selected: Boolean, onToggle: (Boolean) -> Unit) {
    val dimens = UfuqTheme.dimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.minTouchTarget)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = onToggle)
            .padding(horizontal = dimens.spaceS, vertical = dimens.spaceXs),
        horizontalArrangement = Arrangement.spacedBy(dimens.spaceS),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = null)
        Text(
            "${index + 1}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            entry.title.ifBlank { stringResource(R.string.playlist_unavailable) },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        entry.durationSeconds?.let {
            Text(
                DateUtils.formatElapsedTime(it.toLong()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// Previews: light, dark and Arabic RTL.
private val previewPlaylist = PlaylistInfo(
    title = "Blender Open Movies",
    uploader = "Blender",
    entries = listOf(
        PlaylistEntry("Big Buck Bunny", "https://www.youtube.com/watch?v=aqz-KE-bpKQ", 635.0, null, null),
        PlaylistEntry("Sintel", "https://www.youtube.com/watch?v=eRsGyueVLvQ", 888.0, null, null),
        PlaylistEntry("Tears of Steel", "https://www.youtube.com/watch?v=R6MlUcmOul8", 734.0, null, null),
    ),
)

private val playlistPreview = PickerState.Playlist(
    media = ExtractedMedia(
        MediaInfo("PL1", "Blender Open Movies", "Blender", null, null, null, "YoutubeTab", false, emptyList()),
        "{}",
        playlist = previewPlaylist,
    ),
    playlist = previewPlaylist,
    heightIndex = 1,
    offerSponsorBlock = true,
)

@Composable
private fun PlaylistPreview() {
    UfuqTheme {
        Surface {
            Column(
                modifier = Modifier.padding(UfuqTheme.dimens.spaceL),
                verticalArrangement = Arrangement.spacedBy(UfuqTheme.dimens.spaceL),
            ) {
                PlaylistPicker(playlistPreview, isEnqueueing = false, vaultAvailable = true, onDownload = { _, _ -> })
            }
        }
    }
}

@Preview(name = "Playlist", showBackground = true)
@Composable
private fun PlaylistLightPreview() = PlaylistPreview()

@Preview(name = "Playlist dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PlaylistDarkPreview() = PlaylistPreview()

@Preview(name = "Playlist Arabic RTL", showBackground = true, locale = "ar")
@Composable
private fun PlaylistRtlPreview() = PlaylistPreview()
