package io.github.nawat_org.ufuq.domain.repository

import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaUrl

interface MediaInfoRepository {
    /**
     * Starts extracting [url] in the background as soon as it arrives (§6I.2), so [fetch] can
     * return at once later. Does nothing if it is already cached or running.
     */
    fun prefetch(url: MediaUrl)

    /**
     * Returns the cached or running extraction of [url], or starts one.
     *
     * @throws io.github.nawat_org.ufuq.domain.model.MediaExtractionException if extraction fails.
     */
    suspend fun fetch(url: MediaUrl): ExtractedMedia
}
