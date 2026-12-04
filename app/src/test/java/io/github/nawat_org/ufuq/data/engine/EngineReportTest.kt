package io.github.nawat_org.ufuq.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineReportTest {

    private fun header(runtimes: String, libraries: String = "Cryptodome-3.23.0, yt_dlp_ejs-0.3.1") = """
        |[debug] Command-line config: ['-v']
        |[debug] yt-dlp version stable@2025.11.12 from yt-dlp/yt-dlp [335653be8] (zip)
        |[debug] exe versions: ffmpeg 7.1.1 (setts), ffprobe 7.1.1
        |[debug] Optional libraries: $libraries
        |[debug] JS runtimes: $runtimes
        |[debug] Proxy map: {}
    """.trimMargin()

    @Test
    fun `reads all details from the debug header`() {
        val report = EngineReport.parse(header("quickjs-2025-04-26"))

        assertEquals("2025.11.12", report.ytDlpVersion)
        assertEquals(listOf("quickjs-2025-04-26"), report.jsRuntimes)
        assertEquals("0.3.1", report.ejsVersion)
        assertEquals("ffmpeg 7.1.1 (setts), ffprobe 7.1.1", report.executables)
        assertTrue(report.canSolveYouTubeChallenges)
    }

    @Test
    fun `handles Windows line endings and several runtimes`() {
        val report = EngineReport.parse(header("deno-2.5.6, quickjs-2025-04-26").replace("\n", "\r\n"))

        assertEquals(listOf("deno-2.5.6", "quickjs-2025-04-26"), report.jsRuntimes)
        assertEquals("0.3.1", report.ejsVersion)
    }

    @Test
    fun `missing or unusable runtimes can't solve challenges`() {
        listOf("none", "none (disabled)", "quickjs (unknown)", "quickjs-2020-01-01 (unsupported)").forEach {
            val report = EngineReport.parse(header(it))
            assertTrue("$it should not be usable", report.jsRuntimes.isEmpty())
            assertFalse(report.canSolveYouTubeChallenges)
        }
    }

    @Test
    fun `a missing solver can't solve challenges`() {
        val report = EngineReport.parse(header("quickjs-2025-04-26", libraries = "none"))

        assertNull(report.ejsVersion)
        assertFalse(report.canSolveYouTubeChallenges)
    }

    @Test
    fun `unrelated output gives an empty report`() {
        val report = EngineReport.parse("ERROR: something else")

        assertNull(report.ytDlpVersion)
        assertTrue(report.jsRuntimes.isEmpty())
        assertFalse(report.canSolveYouTubeChallenges)
    }
}
