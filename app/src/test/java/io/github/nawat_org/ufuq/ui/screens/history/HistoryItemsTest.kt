package io.github.nawat_org.ufuq.ui.screens.history

import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryItemsTest {
    private fun task(
        id: String,
        title: String = id,
        status: DownloadStatus = DownloadStatus.COMPLETED,
        selector: String = "136+140/bv*[height=720][vcodec^=avc1]+ba[ext=m4a]/bv*[height=720]+ba/b[height=720]/b[height<=720]",
        audioFormat: AudioFormat? = null,
        uri: String? = "content://media/external/downloads/$id",
    ) = DownloadTask(
        id = id,
        url = "https://example.com/$id",
        title = title,
        thumbnailUrl = null,
        formatSelector = selector,
        audioFormat = audioFormat,
        status = status,
        createdAt = 0,
        updatedAt = 0,
        outputUri = uri,
        fileName = "$id.mp4",
        sizeBytes = 1,
        errorMessage = null,
    )

    @Test
    fun `history lists only completed tasks with a saved file`() {
        val tasks = DownloadStatus.entries.map { task(it.name, status = it) } + task("no-file", uri = null)

        val ids = HistoryViewModel.completedItems(tasks).map { it.task.id }

        assertEquals(listOf("COMPLETED"), ids)
    }

    @Test
    fun `audio comes from the chosen option, not the file type`() {
        val items = HistoryViewModel.completedItems(
            listOf(
                task("video"),
                task("original-audio", selector = "251/ba/b"),
                task("original-audio-no-id", selector = "ba/b"),
                task("mp3", selector = "ba/b", audioFormat = AudioFormat.MP3),
            ),
        )

        assertEquals(listOf(false, true, true, true), items.map { it.isAudio })
    }

    @Test
    fun `search ignores case and surrounding spaces, and filters combine`() {
        val items = HistoryViewModel.completedItems(
            listOf(task("1", title = "Desert Clay Courtyards"), task("2", title = "Clay Oud Session", selector = "ba/b"), task("3", title = "Timelapse")),
        )

        assertEquals(listOf("1", "2"), HistoryViewModel.filterItems(items, "  clay ", HistoryFilter.ALL).map { it.task.id })
        assertEquals(listOf("2"), HistoryViewModel.filterItems(items, "clay", HistoryFilter.AUDIO).map { it.task.id })
        assertEquals(listOf("1", "3"), HistoryViewModel.filterItems(items, "", HistoryFilter.VIDEO).map { it.task.id })
    }
}
