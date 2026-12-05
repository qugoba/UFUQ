package io.github.nawat_org.ufuq.domain.usecase

import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.domain.model.DownloadRequest
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.model.PlaylistEntry
import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import javax.inject.Inject

class EnqueueDownloadUseCase @Inject constructor(
    private val repository: DownloadRepository,
) {
    /**
     * Queues [media] with a yt-dlp format selector such as `bv*[height<=1080]+ba/b[height<=1080]`.
     * Reuses the extraction's JSON, so the download doesn't extract again. With [toVault] the file
     * goes into the encrypted vault instead of Downloads (§6H.5).
     *
     * @return the new task's id.
     */
    suspend operator fun invoke(
        media: ExtractedMedia,
        formatSelector: String,
        audioFormat: AudioFormat? = null,
        toVault: Boolean = false,
        sponsorBlock: Boolean = false,
    ): String {
        val url = media.info.webpageUrl?.let(MediaUrl::parse)
            ?: throw MediaExtractionException("The media has no web page URL to download from")
        return repository.enqueue(
            DownloadRequest(
                url = url,
                title = media.info.title,
                thumbnailUrl = media.info.thumbnailUrl,
                formatSelector = formatSelector,
                audioFormat = audioFormat,
                infoJson = media.rawInfoJson,
                infoJsonExtractedAtMillis = media.extractedAtMillis,
                toVault = toVault,
                sponsorBlock = sponsorBlock,
            ),
        )
    }

    /**
     * Queues the chosen [entries] of a playlist, each as its own task. Entries yt-dlp already
     * extracted reuse their JSON; the others are extracted by their own download.
     *
     * @return how many were queued.
     */
    suspend fun playlist(
        media: ExtractedMedia,
        entries: List<PlaylistEntry>,
        formatSelector: String,
        audioFormat: AudioFormat?,
        toVault: Boolean,
        sponsorBlock: Boolean,
    ): Int {
        val playlistUrl = media.info.webpageUrl?.let(MediaUrl::parse)
        var queued = 0
        entries.forEach { entry ->
            // Without its own page, an entry with its own JSON still needs some address for the task.
            val url = entry.url?.let(MediaUrl::parse) ?: playlistUrl.takeIf { entry.infoJson != null } ?: return@forEach
            repository.enqueue(
                DownloadRequest(
                    url = url,
                    title = entry.title,
                    thumbnailUrl = entry.thumbnailUrl,
                    formatSelector = formatSelector,
                    audioFormat = audioFormat,
                    infoJson = entry.infoJson,
                    infoJsonExtractedAtMillis = entry.infoJson?.let { media.extractedAtMillis },
                    toVault = toVault,
                    sponsorBlock = sponsorBlock,
                ),
            )
            queued++
        }
        return queued
    }
}
