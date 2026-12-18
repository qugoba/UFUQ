package io.github.nawat_org.ufuq.domain.usecase

import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.repository.MediaInfoRepository
import javax.inject.Inject

/**
 * Call the moment a URL arrives (paste, clipboard, share intent), before the user taps anything
 * (§6I.2). Extraction takes 13–22 s on a real phone, so starting early hides most of it.
 */
class PrefetchMediaInfoUseCase @Inject constructor(
    private val repository: MediaInfoRepository,
) {
    /** Returns the validated URL, or null (and starts nothing) if [input] contains no http(s) URL. */
    operator fun invoke(input: String): MediaUrl? =
        MediaUrl.find(input)?.also(repository::prefetch)
}
