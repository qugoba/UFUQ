package io.github.nawat_org.ufuq.domain.usecase

import io.github.nawat_org.ufuq.domain.repository.DownloadRepository
import javax.inject.Inject

/** Pause, resume and cancel (§6C). Each returns false if the task was not in a state that allows it. */
class PauseResumeUseCase @Inject constructor(
    private val repository: DownloadRepository,
) {
    suspend fun pause(taskId: String): Boolean = repository.pause(taskId)

    suspend fun resume(taskId: String): Boolean = repository.resume(taskId)

    suspend fun cancel(taskId: String): Boolean = repository.cancel(taskId)
}
