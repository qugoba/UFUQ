package io.github.nawat_org.ufuq.domain.repository

import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import io.github.nawat_org.ufuq.domain.model.DownloadRequest
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface DownloadRepository {
    /** All tasks, newest first. */
    val tasks: Flow<List<DownloadTask>>

    /** Live progress of running tasks, keyed by task id. */
    val progress: StateFlow<Map<String, DownloadProgress>>

    /** Stores the task and starts it as soon as a download slot and a network are free. Returns its id. */
    suspend fun enqueue(request: DownloadRequest): String

    /** Stops the task and keeps its partial files. Returns false if it was not running or queued. */
    suspend fun pause(taskId: String): Boolean

    /** Starts a paused or failed task again, continuing from its partial files. */
    suspend fun resume(taskId: String): Boolean

    /** Stops the task and deletes its partial files. Completed tasks are not affected. */
    suspend fun cancel(taskId: String): Boolean
}
