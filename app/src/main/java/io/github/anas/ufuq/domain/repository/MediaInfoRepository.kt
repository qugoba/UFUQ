package io.github.anas.ufuq.domain.repository

import io.github.anas.ufuq.domain.model.ExtractedMedia
import io.github.anas.ufuq.domain.model.MediaUrl

interface MediaInfoRepository {
    /** @throws io.github.anas.ufuq.domain.model.MediaExtractionException if extraction fails. */
    suspend fun fetch(url: MediaUrl): ExtractedMedia
}
