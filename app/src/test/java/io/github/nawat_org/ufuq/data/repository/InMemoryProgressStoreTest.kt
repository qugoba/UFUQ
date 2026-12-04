package io.github.nawat_org.ufuq.data.repository

import io.github.nawat_org.ufuq.data.engine.YtDlpEvent
import io.github.nawat_org.ufuq.data.engine.YtDlpEvent.Stream
import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class InMemoryProgressStoreTest {

    private var clock = 1_000L
    private val store = InMemoryProgressStore { clock }

    private fun progress(downloaded: Long, total: Long? = 1_000_000, speed: Double? = 1000.0, stream: Stream = Stream.VIDEO) =
        YtDlpEvent.Progress(downloaded, total, false, speed, 999, stream)

    private val current get() = store.progress.value.getValue("t")

    @Test
    fun `publishes byte updates at most twice a second`() {
        store.onEvent("t", progress(100))
        assertEquals(100L, current.downloadedBytes)

        clock += 499
        store.onEvent("t", progress(200))
        assertEquals("too soon", 100L, current.downloadedBytes)

        clock += 1
        store.onEvent("t", progress(300))
        assertEquals(300L, current.downloadedBytes)
    }

    @Test
    fun `phase changes are published at once`() {
        store.onEvent("t", progress(100, stream = Stream.VIDEO))
        clock += 10
        store.onEvent("t", progress(5, stream = Stream.AUDIO))
        assertEquals(DownloadPhase.DOWNLOADING_AUDIO, current.phase)
        assertEquals(5L, current.downloadedBytes)

        clock += 10
        store.onEvent("t", YtDlpEvent.Merging)
        assertEquals(DownloadPhase.MERGING, current.phase)
        assertNull(current.downloadedBytes)
    }

    @Test
    fun `smooths speed and computes the remaining time from it`() {
        store.onEvent("t", progress(0, speed = 1000.0))
        clock += 2_000
        store.onEvent("t", progress(500_000, speed = 3000.0))

        // After one window the average moves about 63% of the way: 1000 + 0.632 * 2000.
        assertEquals(2264.2, current.speedBytesPerSecond!!, 0.1)
        assertEquals(500_000 / 2264.2, current.etaSeconds!!.toDouble(), 1.0)
    }

    @Test
    fun `keeps yt-dlp's time estimate when the size is unknown`() {
        store.onEvent("t", progress(10, total = null))

        assertEquals(999L, current.etaSeconds)
        assertNull(current.fraction)
    }

    @Test
    fun `smoothing handles missing samples`() {
        assertEquals(5.0, InMemoryProgressStore.smooth(5.0, null, 100)!!, 0.0)
        assertEquals(7.0, InMemoryProgressStore.smooth(null, 7.0, 100)!!, 0.0)
        assertEquals(7.0, InMemoryProgressStore.smooth(5.0, 7.0, 0)!!, 0.0)
    }

    @Test
    fun `setting the same downloading phase keeps the numbers`() {
        store.onEvent("t", progress(100, stream = Stream.UNKNOWN))
        store.setPhase("t", DownloadPhase.DOWNLOADING)
        assertEquals(100L, current.downloadedBytes)

        store.setPhase("t", DownloadPhase.SAVING)
        assertNull(current.downloadedBytes)
    }

    @Test
    fun `remove forgets the task`() {
        store.onEvent("t", progress(100))
        store.remove("t")

        assertFalse("t" in store.progress.value)
    }
}
