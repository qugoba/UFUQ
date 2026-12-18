package io.github.nawat_org.ufuq.domain.model

/** The URL was rejected, or the engine could not start or read the media. */
class MediaExtractionException(message: String, cause: Throwable? = null) : Exception(message, cause)
