package io.github.nawat_org.ufuq.data.engine

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads yt-dlp and checks it against the SHA-256 published with the same release. That catches
 * damaged or incomplete downloads; it can't detect a compromised yt-dlp release.
 *
 * youtubedl-android's own updater isn't used: it has no checksum, its release request has no
 * timeout, and it deletes the old file before copying the new one, so an interrupted update can
 * leave a broken yt-dlp behind.
 */
class YtDlpDownloader(
    private val openAsset: (name: String) -> InputStream = { openLatestReleaseAsset(it) },
) {
    /**
     * Stores the latest yt-dlp in [destination] unless [installed] already matches it.
     * [destination] only ever holds a complete, verified file.
     *
     * @return whether a new file was stored.
     */
    @Throws(IOException::class)
    fun downloadIfChanged(installed: File, destination: File): Boolean {
        val checksums = openAsset(CHECKSUMS).use { it.readBytes().decodeToString() }
        val expected = findChecksum(checksums) ?: throw IOException("No checksum for $YT_DLP")
        if (installed.isFile && installed.inputStream().use { sha256(it) } == expected) return false

        val part = File(destination.path + ".part")
        try {
            val actual = openAsset(YT_DLP).use { input ->
                part.outputStream().use { output -> sha256(input) { buffer, size -> output.write(buffer, 0, size) } }
            }
            if (actual != expected) throw IOException("The downloaded yt-dlp doesn't match its checksum")
            if (!part.renameTo(destination)) throw IOException("Could not store the downloaded yt-dlp")
            return true
        } finally {
            part.delete()
        }
    }

    private fun findChecksum(checksums: String): String? = checksums.lineSequence()
        .map { it.trim().split(WHITESPACE) }
        .firstOrNull { it.size == 2 && it[1].removePrefix("*") == YT_DLP && SHA256.matches(it[0]) }
        ?.first()
        ?.lowercase()

    private inline fun sha256(input: InputStream, onChunk: (ByteArray, Int) -> Unit = { _, _ -> }): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            digest.update(buffer, 0, size)
            onChunk(buffer, size)
        }
        return digest.digest().toHexString()
    }

    private companion object {
        const val YT_DLP = "yt-dlp"
        const val CHECKSUMS = "SHA2-256SUMS"
        const val TIMEOUT_MS = 15_000
        val WHITESPACE = Regex("""\s+""")
        val SHA256 = Regex("[0-9a-fA-F]{64}")

        fun openLatestReleaseAsset(name: String): InputStream {
            val url = URL("https://github.com/yt-dlp/yt-dlp/releases/latest/download/$name")
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                val code = connection.responseCode
                connection.disconnect()
                throw IOException("Downloading $name failed with HTTP $code")
            }
            return connection.inputStream
        }
    }
}
