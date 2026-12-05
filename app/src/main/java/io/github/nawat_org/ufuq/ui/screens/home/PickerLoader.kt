package io.github.nawat_org.ufuq.ui.screens.home

import io.github.nawat_org.ufuq.data.cookies.CookieSites
import io.github.nawat_org.ufuq.data.engine.DownloadCommand
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.domain.model.DownloadOptionsBuilder
import io.github.nawat_org.ufuq.domain.model.LoginRequired
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.model.PlaylistFormats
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
        // SponsorBlock only knows YouTube videos.
        val youTube = DownloadCommand.isYouTube(media.info.webpageUrl ?: url.value)
        val sponsorBlock = youTube && settings.sponsorBlock.first()
        val playlist = media.playlist
        if (playlist != null) {
            PickerState.Playlist(
                media = media,
                playlist = playlist,
                heightIndex = PlaylistFormats.defaultHeightIndex(settings.defaultVideoHeight.first()),
                audioIndex = PlaylistFormats.defaultAudioIndex(settings.defaultAudioFormat.first()),
                offerSponsorBlock = youTube,
                sponsorBlock = sponsorBlock,
            )
        } else {
            val options = DownloadOptionsBuilder.build(media.info)
            PickerState.Loaded(
                media = media,
                options = options,
                videoIndex = options.defaultVideoIndex(settings.defaultVideoHeight.first()),
                audioIndex = options.defaultAudioIndex(settings.defaultAudioFormat.first()),
                offerSponsorBlock = youTube,
                sponsorBlock = sponsorBlock,
            )
        }
    } catch (e: MediaExtractionException) {
        val message = e.message.orEmpty()
        PickerState.Failed(message, loginSite = if (LoginRequired.matches(message)) CookieSites.siteOfUrl(url.value) else null)
    }
}
