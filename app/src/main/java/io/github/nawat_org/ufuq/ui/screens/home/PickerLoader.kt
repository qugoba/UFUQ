package io.github.nawat_org.ufuq.ui.screens.home

import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.domain.model.DownloadOptionsBuilder
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.usecase.FetchMediaInfoUseCase
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** Fills the format picker for Home and the share sheet, with the default quality and audio format selected. */
class PickerLoader @Inject constructor(
    private val fetchMediaInfo: FetchMediaInfoUseCase,
    private val settings: SettingsStore,
) {
    suspend fun load(url: MediaUrl): PickerState = try {
        val media = fetchMediaInfo(url.value)
        val options = DownloadOptionsBuilder.build(media.info)
        PickerState.Loaded(
            media = media,
            options = options,
            videoIndex = options.defaultVideoIndex(settings.defaultVideoHeight.first()),
            audioIndex = options.defaultAudioIndex(settings.defaultAudioFormat.first()),
        )
    } catch (e: MediaExtractionException) {
        PickerState.Failed(e.message.orEmpty())
    }
}
