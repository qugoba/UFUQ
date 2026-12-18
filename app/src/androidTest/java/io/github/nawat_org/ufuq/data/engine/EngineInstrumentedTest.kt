package io.github.nawat_org.ufuq.data.engine

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nawat_org.ufuq.UfuqApplication
import io.github.nawat_org.ufuq.data.repository.MediaInfoRepositoryImpl
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.model.StreamKind
import io.github.nawat_org.ufuq.domain.usecase.FetchMediaInfoUseCase
import java.io.File
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Runs the real engine (§8, Phase 1), so it needs a device or emulator. Tests from `t2` on also need
 * internet. Run in name order: YouTube is tried with the bundled yt-dlp before it is updated. The
 * update stays on the device, so clear the app's data first (`adb shell pm clear io.github.nawat_org.ufuq`).
 * Results and timings: `adb logcat -s UfuqEngineTest`.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class EngineInstrumentedTest {

    private val app: UfuqApplication
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as UfuqApplication

    private val engine: YoutubeDLWrapper
        get() = app.engine

    private val fetchMediaInfo
        get() = FetchMediaInfoUseCase(MediaInfoRepositoryImpl(engine, app.engineUpdates, app.cookies, app.applicationScope))

    /** Keeps the bundled yt-dlp until [t6_updatesBeforeFirstFetchAndSolvesChallenge] turns updates on. */
    @Before
    fun turnOffAutomaticUpdates() = runBlocking {
        app.settings.setAutoUpdateEngine(false)
    }

    @Test
    fun t1_findsQuickJsAndChallengeSolver() = runBlocking {
        val initMs = measureTimeMillis { engine.initialize() }
        val report: EngineReport
        // Starts Python and yt-dlp without any network: the fixed cost of every engine call.
        val inspectMs = measureTimeMillis { report = JsRuntimeConfig(engine).inspect() }
        Log.i(TAG, "init=${initMs}ms inspect=${inspectMs}ms $report")

        assertTrue("No usable QuickJS in $report", report.jsRuntimes.any { it.startsWith("quickjs") })
        assertTrue("Challenge solver missing in $report", report.canSolveYouTubeChallenges)
        assertTrue("FFmpeg missing in $report", report.executables.orEmpty().contains("ffmpeg"))
    }

    @Test
    fun t2_fetchesDirectFile() = runBlocking {
        val media = fetchTimed("direct file", DIRECT_FILE_URL)
        assertEquals("mp4", media.info.formats.single().extension)
    }

    @Test
    fun t3_fetchesYouTubeWithBundledYtDlp() = runBlocking {
        assertYouTubeFormats(fetchTimed("YouTube, first run", YOUTUBE_URL))
        // Compare the two timings in the log to see whether the persistent --cache-dir helps.
        assertYouTubeFormats(fetchTimed("YouTube, second run", YOUTUBE_URL))
    }

    /**
     * Listing formats doesn't prove their URLs work. No solver check here: yt-dlp 2025.11.12 can get
     * YouTube streams from clients that need no challenge.
     * [t6_updatesBeforeFirstFetchAndSolvesChallenge] checks the solver.
     */
    @Test
    fun t4_downloadsSampleWithBundledYtDlp() = runBlocking {
        downloadYouTubeSample()
        Unit
    }

    @Test
    fun t5_cancellingStopsExtractionQuickly() = runBlocking {
        val job = launch(Dispatchers.Default) { fetchMediaInfo(YOUTUBE_URL) }
        delay(1_500)
        assertTrue("Extraction ended before it could be cancelled", job.isActive)

        val cancelMs = measureTimeMillis { job.cancelAndJoin() }
        Log.i(TAG, "cancelled in ${cancelMs}ms")
        assertTrue("Cancelling took ${cancelMs}ms", cancelMs < 3_000)
    }

    @Test
    fun t6_updatesBeforeFirstFetchAndSolvesChallenge() = runBlocking {
        val bundledVersion = JsRuntimeConfig(engine).inspect().ytDlpVersion
        app.settings.setAutoUpdateEngine(true)

        // Nothing here asks for an update: the first fetch must do it by itself.
        assertYouTubeFormats(fetchTimed("YouTube, with automatic update", YOUTUBE_URL))
        app.engineUpdates.startIfDue().join() // Finishes an update slower than the fetch was willing to wait.

        val report = JsRuntimeConfig(engine).inspect()
        Log.i(TAG, "updated from $bundledVersion: $report")
        assertNotEquals("yt-dlp was not updated", bundledVersion, report.ytDlpVersion)
        assertTrue("Updated yt-dlp can't solve challenges: $report", report.canSolveYouTubeChallenges)
        assertEquals("A second check should find nothing new", EngineUpdateResult.UP_TO_DATE, engine.update())

        assertYouTubeFormats(fetchTimed("YouTube, updated yt-dlp", YOUTUBE_URL))
        // If the connection drops while yt-dlp downloads YouTube's player code, it skips solving and
        // continues with fewer formats. So a missing solve alone doesn't mean QuickJS is broken, but
        // three in a row fail the test. Every attempt must still download its samples.
        val solvers = mutableListOf<String?>()
        while (solvers.size < 3 && solvers.none { it.orEmpty().contains("quickjs") }) {
            solvers += downloadYouTubeSample()
        }
        assertTrue("QuickJS did not solve a challenge: $solvers", solvers.any { it.orEmpty().contains("quickjs") })
    }

    /**
     * Downloads the first bytes of one video and one audio stream. Returns yt-dlp's message about
     * solving a challenge, or null if it didn't solve one.
     */
    private suspend fun downloadYouTubeSample(): String? {
        val sampleDir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "engine-test")
        val mediaDir = File(sampleDir, "media")
        sampleDir.deleteRecursively()
        try {
            val request = engine.newRequest(requireNotNull(MediaUrl.parse(YOUTUBE_URL)))
                .addOption("-v")
                // Overrides the app's cache, so earlier tests can't hide a missing challenge solve.
                .addOption("--cache-dir", File(sampleDir, "cache").absolutePath)
                .addOption("--no-playlist")
                .addOption("--test") // yt-dlp's own test mode: downloads only the first bytes.
                .addOption("-f", "bv*[height=1080][vcodec^=avc1],ba[ext=m4a]")
                .addOption("-P", mediaDir.absolutePath)
                .addOption("-o", "%(format_id)s.%(ext)s")
            val response = engine.execute(request)
            val output = response.out + "\n" + response.err
            val solver = output.lineSequence().firstOrNull { "Solving JS challenges using" in it }
            val files = mediaDir.listFiles().orEmpty().associate { it.name to it.length() }
            Log.i(TAG, "sample: ${response.elapsedTime}ms, solver=$solver, files=$files")
            // Shows which YouTube clients were used and any solver problems: `adb logcat -s UfuqEngineTest:D`.
            output.lineSequence()
                .filter { it.startsWith("[youtube]") || "[jsc" in it || it.startsWith("WARNING") }
                .forEach { Log.d(TAG, it) }

            assertEquals("Expected one video and one audio sample: $files", 2, files.size)
            assertTrue("Empty sample: $files", files.values.all { it > 0 })
            return solver
        } finally {
            sampleDir.deleteRecursively()
        }
    }

    private suspend fun fetchTimed(label: String, url: String): ExtractedMedia {
        val media: ExtractedMedia
        val ms = measureTimeMillis { media = fetchMediaInfo(url) }
        val counts = media.info.formats.groupingBy { it.kind }.eachCount()
        Log.i(TAG, "$label: ${ms}ms, formats=$counts, maxHeight=${media.info.formats.mapNotNull { it.height }.maxOrNull()}")
        return media
    }

    private fun assertYouTubeFormats(media: ExtractedMedia) {
        val formats = media.info.formats
        assertTrue("No title", media.info.title.isNotBlank())
        assertTrue("No 1080p video", formats.any { it.kind == StreamKind.VIDEO_ONLY && (it.height ?: 0) >= 1080 })
        assertTrue("No audio-only stream", formats.any { it.kind == StreamKind.AUDIO_ONLY })
    }

    private companion object {
        const val TAG = "UfuqEngineTest"

        // Big Buck Bunny and Sintel: Creative Commons films by the Blender Foundation.
        const val YOUTUBE_URL = "https://www.youtube.com/watch?v=aqz-KE-bpKQ"
        const val DIRECT_FILE_URL = "https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4"
    }
}
