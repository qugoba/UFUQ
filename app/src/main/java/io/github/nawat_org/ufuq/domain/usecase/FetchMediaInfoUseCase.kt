package io.github.nawat_org.ufuq.domain.usecase

import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.repository.MediaInfoRepository
import javax.inject.Inject

class FetchMediaInfoUseCase @Inject constructor(
    private val repository: MediaInfoRepository,
) {
    /** @throws MediaExtractionException if [input] is not an http(s) URL or extraction fails. */
    suspend operator fun invoke(input: String): ExtractedMedia {
        val url = MediaUrl.parse(input) ?: throw MediaExtractionException("Not a valid http(s) URL")
        return repository.fetch(url)
    }
}
