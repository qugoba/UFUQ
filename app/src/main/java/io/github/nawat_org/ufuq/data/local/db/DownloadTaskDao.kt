package io.github.nawat_org.ufuq.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

/**
 * Status changes are compare-and-set: they only apply while the task is in one of the expected
 * states, so a pause or cancel racing with the worker can't be overwritten. They return the number
 * of rows changed (0 or 1).
 */
@Dao
interface DownloadTaskDao {
    @Insert
    suspend fun insert(task: DownloadTaskEntity)

    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    suspend fun get(id: String): DownloadTaskEntity?

    @Query("SELECT id FROM download_tasks WHERE status IN (:statuses)")
    suspend fun idsWithStatus(statuses: List<String>): List<String>

    @Query("SELECT * FROM download_tasks WHERE status IN (:statuses)")
    suspend fun withStatus(statuses: List<String>): List<DownloadTaskEntity>

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun delete(id: String)

    /** Clear history (§6G): only rows of finished tasks, never ones still in the queue. */
    @Query("DELETE FROM download_tasks WHERE status IN (:statuses)")
    suspend fun deleteWithStatus(statuses: List<String>): Int

    /** Startup repair, e.g. tasks left `ENCRYPTING` when the process died. */
    @Query("UPDATE download_tasks SET status = :to, updatedAt = :now WHERE status = :from")
    suspend fun transitionAll(from: String, to: String, now: Long): Int

    @Query(
        "UPDATE download_tasks SET status = :to, errorMessage = :error, updatedAt = :now " +
            "WHERE id = :id AND status IN (:from)",
    )
    suspend fun transition(id: String, from: List<String>, to: String, now: Long, error: String? = null): Int

    @Query(
        "UPDATE download_tasks SET status = 'COMPLETED', outputUri = :uri, fileName = :fileName, " +
            "sizeBytes = :size, errorMessage = NULL, updatedAt = :now WHERE id = :id AND status IN (:from)",
    )
    suspend fun complete(id: String, from: List<String>, uri: String, fileName: String, size: Long, now: Long): Int
}

suspend fun DownloadTaskDao.transition(
    id: String,
    from: Collection<DownloadStatus>,
    to: DownloadStatus,
    now: Long = System.currentTimeMillis(),
    error: String? = null,
): Boolean = transition(id, from.map { it.name }, to.name, now, error) > 0
