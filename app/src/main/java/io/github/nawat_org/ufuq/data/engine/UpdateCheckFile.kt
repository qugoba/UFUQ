package io.github.nawat_org.ufuq.data.engine

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Stores when yt-dlp was last checked. Keep [file] in `noBackupFilesDir`, like yt-dlp itself: if a
 * backup restored only the time, a new phone would think its old bundled yt-dlp was up to date.
 */
class UpdateCheckFile(private val file: File) {
    suspend fun read(): Long? = withContext(Dispatchers.IO) {
        if (file.isFile) file.readText().trim().toLongOrNull() else null
    }

    suspend fun save(timeMillis: Long) = withContext(Dispatchers.IO) {
        file.writeText(timeMillis.toString())
    }
}
