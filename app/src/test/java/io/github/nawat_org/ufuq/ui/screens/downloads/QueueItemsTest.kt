package io.github.nawat_org.ufuq.ui.screens.downloads

import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import io.github.nawat_org.ufuq.domain.model.DownloadProgress
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueItemsTest {
    private fun task(id: String, status: DownloadStatus) = DownloadTask(
        id = id,
        url = "https://example.com/$id",
        title = id,
        thumbnailUrl = null,
        formatSelector = "b",
        audioFormat = null,
        status = status,
        createdAt = 0,
        updatedAt = 0,
        outputUri = null,
        fileName = null,
        sizeBytes = null,
        errorMessage = null,
    )

    @Test
    fun `queue keeps unfinished and failed tasks in order, without completed or canceled`() {
        val tasks = DownloadStatus.entries.map { task(it.name, it) }

        val ids = DownloadsViewModel.queueItems(tasks, emptyMap()).map { it.task.id }

        assertEquals(
            listOf("QUEUED", "FETCHING", "DOWNLOADING", "MUXING", "PAUSED", "PENDING_VAULT_ENCRYPTION", "ENCRYPTING", "FAILED"),
            ids,
        )
    }

    @Test
    fun `each item gets its own live progress`() {
        val progress = DownloadProgress(DownloadPhase.DOWNLOADING, 10, 100)
        val items = DownloadsViewModel.queueItems(
            listOf(task("a", DownloadStatus.DOWNLOADING), task("b", DownloadStatus.QUEUED)),
            mapOf("a" to progress),
        )

        assertEquals(progress, items[0].progress)
        assertNull(items[1].progress)
    }
}
