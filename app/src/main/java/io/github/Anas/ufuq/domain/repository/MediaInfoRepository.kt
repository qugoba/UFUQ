package io.github.Anas.ufuq.domain.repository

import io.github.Anas.ufuq.domain.model.ExtractedMedia
import io.github.Anas.ufuq.domain.model.MediaUrl

interface MediaInfoRepository {
    /** @throws io.github.Anas.ufuq.domain.model.MediaExtractionException if extraction fails. */
    suspend fun fetch(url: MediaUrl): ExtractedMedia
}
