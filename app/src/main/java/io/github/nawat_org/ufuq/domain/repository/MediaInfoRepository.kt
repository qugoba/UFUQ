package io.github.nawat_org.ufuq.domain.repository

import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaUrl

interface MediaInfoRepository {
    /** @throws io.github.nawat_org.ufuq.domain.model.MediaExtractionException if extraction fails. */
    suspend fun fetch(url: MediaUrl): ExtractedMedia
}
