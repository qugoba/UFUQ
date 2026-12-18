package io.github.nawat_org.ufuq.worker

import android.util.Log
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nawat_org.ufuq.UfuqApplication
import io.github.nawat_org.ufuq.data.engine.ProcessTreeKiller
import io.github.nawat_org.ufuq.data.repository.MediaInfoRepositoryImpl
import io.github.nawat_org.ufuq.domain.model.DownloadPhase
import io.github.nawat_org.ufuq.domain.model.DownloadRequest
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.usecase.EnqueueDownloadUseCase
import io.github.nawat_org.ufuq.domain.usecase.FetchMediaInfoUseCase
import io.github.nawat_org.ufuq.ui.main.MainActivity
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Real downloads through the repository, WorkManager, yt-dlp and MediaStore (§8, Phase 2). Needs a
 * device or emulator with internet. The app stays open, as when a user taps Download, because
 * Android 12+ doesn't let a background app start the foreground service.
 * Log: `adb logcat -s UfuqDownloadTest UfuqDownload`.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DownloadFlowInstrumentedTest {

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as UfuqApplication
    private val repository get() = app.downloads
    private val dao get() = app.downloadTasks
    private val workspace get() = app.workspace
    private val processes = ProcessTreeKiller()

    private lateinit var activity: ActivityScenario<MainActivity>
    private val createdTasks = mutableListOf<String>()
    private val savedUris = mutableListOf<String>()

    @Before
    fun openApp() = runBlocking {
        app.settings.setAutoUpdateEngine(false)
        app.settings.setMaxConcurrentDownloads(2)
        activity = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun cleanUp() = runBlocking {
        createdTasks.forEach { repository.cancel(it) }
        savedUris.forEach { runCatching { app.contentResolver.delete(it.toUri(), null, null) } }
        app.settings.setMaxConcurrentDownloads(2)
        activity.close()
    }

    @Test
    fun t1_directFileIsSavedToDownloads() = runBlocking {
        val id = enqueue(SMALL_FILE_URL, selector = "b")

        val task = awaitStatus(id, DownloadStatus.COMPLETED, timeoutMs = 240_000)
        savedUris += task.outputUri!!
        Log.i(TAG, "saved ${task.fileName} (${task.sizeBytes} bytes) as ${task.outputUri}")

        assertTrue(task.outputUri!!.startsWith("content://"))
        assertCloseTo(SMALL_FILE_BYTES, task.sizeBytes!!)
        assertEquals(task.sizeBytes, savedSize(task.outputUri!!))
        assertFalse("work folder left behind", workspace.dir(id).exists())
        assertFalse("progress left behind", id in repository.progress.value)
        assertNoProcesses(id)
    }

    @Test
    fun t2_youTubeReusesExtractionAndMerges() = runBlocking {
        val engine = app.engine
        val media = FetchMediaInfoUseCase(MediaInfoRepositoryImpl(engine, app.engineUpdates, app.cookies, app.applicationScope))(YOUTUBE_SHORT_URL)
        val statuses = Collections.synchronizedSet(mutableSetOf<DownloadStatus>())
        val phases = Collections.synchronizedSet(mutableSetOf<DownloadPhase>())
        val watcher = CoroutineScope(Dispatchers.Default)

        val id = EnqueueDownloadUseCase(repository)(media, "bv*[height<=360]+ba/b[height<=360]")
        createdTasks += id
        watcher.launch { repository.tasks.collect { list -> list.firstOrNull { it.id == id }?.let { statuses += it.status } } }
        watcher.launch { repository.progress.collect { map -> map[id]?.let { phases += it.phase } } }
        try {
            val task = awaitStatus(id, DownloadStatus.COMPLETED, timeoutMs = 300_000)
            savedUris += task.outputUri!!
            Log.i(TAG, "YouTube: statuses=$statuses phases=$phases file=${task.fileName} size=${task.sizeBytes}")

            assertFalse("extracted again instead of reusing the info JSON", DownloadStatus.FETCHING in statuses)
            assertTrue("no merge seen: $statuses $phases", DownloadStatus.MUXING in statuses || DownloadPhase.MERGING in phases)
            assertTrue("separate video and audio expected: $phases", DownloadPhase.DOWNLOADING_VIDEO in phases && DownloadPhase.DOWNLOADING_AUDIO in phases)
            assertTrue(task.sizeBytes!! > 0)
            assertEquals(task.sizeBytes, savedSize(task.outputUri!!))
        } finally {
            watcher.cancel()
        }
    }

    @Test
    fun t3_pauseKeepsPartialFileAndResumeContinues() = runBlocking {
        val id = enqueue(MEDIUM_FILE_URL, selector = "b")
        awaitDownloaded(id, atLeast = 3L * MB)

        assertTrue(repository.pause(id))
        awaitStatus(id, DownloadStatus.PAUSED, timeoutMs = 10_000)
        awaitNoProcesses(id)
        val partial = partialBytes(id)
        Log.i(TAG, "paused with $partial bytes")
        assertTrue("no partial file kept", partial >= 3L * MB)
        delay(2_000)
        assertEquals("the file grew while paused", partial, partialBytes(id))

        assertTrue(repository.resume(id))
        val firstAfterResume = withTimeout(120_000) {
            repository.progress.first { (it[id]?.downloadedBytes ?: 0) > 0 }.getValue(id).downloadedBytes!!
        }
        Log.i(TAG, "resumed at $firstAfterResume bytes")
        assertTrue("started over at $firstAfterResume instead of continuing from $partial", firstAfterResume >= partial)

        val task = awaitStatus(id, DownloadStatus.COMPLETED, timeoutMs = 600_000)
        savedUris += task.outputUri!!
        assertCloseTo(MEDIUM_FILE_BYTES, task.sizeBytes!!)
        assertEquals(task.sizeBytes, savedSize(task.outputUri!!))
    }

    @Test
    fun t4_cancelStopsEverythingAndDeletesFiles() = runBlocking {
        val id = enqueue(LARGE_FILE_URL, selector = "b")
        awaitDownloaded(id, atLeast = 2L * MB)
        assertTrue(processes.processesMentioning(workspace.processMarker(id)).isNotEmpty())

        assertTrue(repository.cancel(id))

        assertEquals(DownloadStatus.CANCELED.name, dao.get(id)?.status)
        assertNoProcesses(id)
        assertFalse("work folder left behind", workspace.dir(id).exists())
        assertFalse(id in repository.progress.value)
        assertFalse("a canceled task can't be resumed", repository.resume(id))
    }

    @Test
    fun t5_respectsTheConcurrencyLimit() = runBlocking {
        app.settings.setMaxConcurrentDownloads(1)
        val first = enqueue(LARGE_FILE_URL, selector = "b")
        val second = enqueue(LARGE_FILE_URL, selector = "b")

        val running = withTimeout(120_000) {
            repository.progress.first { map -> listOf(first, second).any { (map[it]?.downloadedBytes ?: 0) > MB } }
        }
        delay(5_000)
        val progress = repository.progress.value
        val active = listOf(first, second).filter { (progress[it]?.downloadedBytes ?: 0) > 0 }
        Log.i(TAG, "limit 1: ${progress.filterKeys { it == first || it == second }} (first seen: ${running.keys})")
        assertEquals("only one download may run", 1, active.size)
        val waiting = (listOf(first, second) - active.toSet()).single()
        assertTrue(processes.processesMentioning(workspace.processMarker(waiting)).isEmpty())
        assertEquals(DownloadPhase.WAITING, progress[waiting]?.phase)
    }

    private suspend fun enqueue(url: String, selector: String): String =
        repository.enqueue(DownloadRequest(requireNotNull(MediaUrl.parse(url)), "Ufuq test", null, selector))
            .also { createdTasks += it }

    private suspend fun awaitStatus(id: String, status: DownloadStatus, timeoutMs: Long): DownloadTask =
        withTimeout(timeoutMs) {
            repository.tasks.first { list ->
                val task = list.firstOrNull { it.id == id }
                check(task?.status != DownloadStatus.FAILED) { "Download failed: ${task?.errorMessage}" }
                task?.status == status
            }.first { it.id == id }
        }

    private suspend fun awaitDownloaded(id: String, atLeast: Long) = withTimeout(180_000) {
        repository.progress.first { (it[id]?.downloadedBytes ?: 0) >= atLeast }
    }

    private suspend fun awaitNoProcesses(id: String) = withTimeout(10_000) {
        while (processes.processesMentioning(workspace.processMarker(id)).isNotEmpty()) delay(200)
    }

    private suspend fun assertNoProcesses(id: String) {
        awaitNoProcesses(id)
        assertTrue(processes.processesMentioning(workspace.processMarker(id)).isEmpty())
    }

    /** --add-metadata rewrites the file with FFmpeg, so it is close to the source size, not equal. */
    private fun assertCloseTo(sourceBytes: Long, savedBytes: Long) {
        val difference = kotlin.math.abs(savedBytes - sourceBytes).toDouble() / sourceBytes
        assertTrue("saved $savedBytes bytes, source has $sourceBytes", difference < 0.02)
    }

    private fun partialBytes(id: String): Long =
        workspace.dir(id).walkTopDown().filter { it.isFile && it.name.endsWith(".part") }.sumOf { it.length() }

    private fun savedSize(uri: String): Long? =
        app.contentResolver.openFileDescriptor(uri.toUri(), "r")?.use { it.statSize }.also { assertNotNull(it) }

    private companion object {
        const val TAG = "UfuqDownloadTest"
        const val MB = 1024L * 1024

        // Creative Commons films by the Blender Foundation, and YouTube's first video.
        const val SMALL_FILE_URL = "https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4"
        const val SMALL_FILE_BYTES = 4_372_373L
        const val MEDIUM_FILE_URL = "https://archive.org/download/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4"
        const val MEDIUM_FILE_BYTES = 61_878_609L
        const val LARGE_FILE_URL = "https://download.blender.org/durian/movies/Sintel.2010.1080p.mkv"
        const val YOUTUBE_SHORT_URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"
    }
}
