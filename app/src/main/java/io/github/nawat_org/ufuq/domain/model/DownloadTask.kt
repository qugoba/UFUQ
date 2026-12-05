package io.github.nawat_org.ufuq.domain.model

/** Only these are stored in Room (§6E). Live numbers live in [DownloadProgress]. */
enum class DownloadStatus {
    QUEUED,
    FETCHING,
    DOWNLOADING,
    MUXING,
    PAUSED,
    PENDING_VAULT_ENCRYPTION,
    ENCRYPTING,
    COMPLETED,
    FAILED,
    CANCELED,
    ;

    companion object {
        /** A worker may be running or about to run. */
        val RUNNABLE = listOf(QUEUED, FETCHING, DOWNLOADING, MUXING)

        /** The task's working folder must be kept (§6D.3). */
        val KEEPS_FILES = RUNNABLE + listOf(PAUSED, PENDING_VAULT_ENCRYPTION, ENCRYPTING)
    }
}

data class DownloadTask(
    val id: String,
    val url: String,
    val title: String,
    val thumbnailUrl: String?,
    val formatSelector: String,
    /** Audio is converted to this format; null keeps the original stream (§6A). */
    val audioFormat: AudioFormat?,
    val status: DownloadStatus,
    val createdAt: Long,
    val updatedAt: Long,
    /** `content://` URI of the saved file once [status] is [DownloadStatus.COMPLETED]. */
    val outputUri: String?,
    val fileName: String?,
    val sizeBytes: Long?,
    val errorMessage: String?,
    /**
     * Saved to the encrypted vault instead of Downloads (§6H.5). Such tasks have an empty [title] and
     * no [thumbnailUrl]; their rows are deleted once the file is in the vault.
     */
    val toVault: Boolean = false,
    /** Sponsor segments are cut out with SponsorBlock (YouTube only). */
    val sponsorBlock: Boolean = false,
)

/** What the user chose to download. [infoJson] lets the download skip a second extraction (§6I.2). */
data class DownloadRequest(
    val url: MediaUrl,
    val title: String,
    val thumbnailUrl: String?,
    val formatSelector: String,
    val audioFormat: AudioFormat? = null,
    val infoJson: String? = null,
    /** When [infoJson] was extracted; its stream URLs expire, so the worker checks this age. */
    val infoJsonExtractedAtMillis: Long? = null,
    val toVault: Boolean = false,
    val sponsorBlock: Boolean = false,
)

/** Formats yt-dlp can convert audio to with `--audio-format`. Converting re-encodes, so it is slow. */
enum class AudioFormat(val ytDlpName: String) {
    MP3("mp3"),
    M4A("m4a"),
    OPUS("opus"),
    FLAC("flac"),
    WAV("wav"),
}
