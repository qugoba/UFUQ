package io.github.nawat_org.ufuq.data.repository

import android.content.Context
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskDao
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Clear history and per-item delete (SPEC §6G). Rows of finished tasks go; tasks still in the queue
 * are never touched. Files are deleted only when asked, and only the app's own `content://` items.
 */
@Singleton
class HistoryCleaner @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dao: DownloadTaskDao,
) {
    /** Returns how many rows were removed. */
    suspend fun clear(deleteFiles: Boolean): Int = withContext(Dispatchers.IO) {
        val finished = FINISHED.map { it.name }
        if (deleteFiles) {
            dao.withStatus(listOf(DownloadStatus.COMPLETED.name)).forEach { row -> row.outputUri?.let(::deleteFile) }
        }
        dao.deleteWithStatus(finished)
    }

    /** Removes one History item, and its file if [deleteFile]. Returns false if the file stayed. */
    suspend fun delete(taskId: String, deleteFile: Boolean): Boolean = withContext(Dispatchers.IO) {
        val row = dao.get(taskId) ?: return@withContext true
        if (row.status !in FINISHED.map { it.name }) return@withContext true
        val fileDeleted = !deleteFile || row.outputUri?.let(::deleteFile) ?: true
        dao.delete(taskId)
        fileDeleted
    }

    /** Only the History row; used once a file has moved into the vault. */
    suspend fun removeRow(taskId: String) = withContext(Dispatchers.IO) { dao.delete(taskId) }

    private fun deleteFile(uri: String): Boolean {
        val parsed = uri.toUri()
        if (parsed.scheme != "content") return false
        return runCatching { context.contentResolver.delete(parsed, null, null) > 0 }.getOrDefault(false)
    }

    private companion object {
        val FINISHED = listOf(DownloadStatus.COMPLETED, DownloadStatus.CANCELED)
    }
}
