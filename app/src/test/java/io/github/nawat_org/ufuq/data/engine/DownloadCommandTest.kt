package io.github.nawat_org.ufuq.data.engine

import io.github.nawat_org.ufuq.data.engine.DownloadCommand.Option
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadCommandTest {

    private fun options(audio: AudioFormat? = null, infoJson: String? = "/t/info.json") = DownloadCommand.options(
        formatSelector = "bv*[height<=1080]+ba/b",
        audioFormat = audio,
        tempDir = "/t/tmp",
        outputDir = "/t/output",
        infoJsonPath = infoJson,
    )

    private fun List<Option>.valueOf(name: String) = single { it.name == name }.value

    @Test
    fun `downloads into the task folder and reuses the extraction`() {
        val options = options()

        assertEquals("/t/info.json", options.valueOf("--load-info-json"))
        assertEquals("bv*[height<=1080]+ba/b", options.valueOf("-f"))
        assertEquals(listOf("temp:/t/tmp", "home:/t/output"), options.filter { it.name == "-P" }.map { it.value })
    }

    @Test
    fun `follows the spec's resilience and speed rules`() {
        val options = options()

        assertEquals("15", options.valueOf("--retries"))
        assertEquals("15", options.valueOf("--fragment-retries"))
        assertEquals("linear=1:5:1", options.valueOf("--retry-sleep"))
        assertEquals("20", options.valueOf("--socket-timeout"))
        assertEquals("64K", options.valueOf("--buffer-size"))
        assertEquals("10M", options.valueOf("--http-chunk-size"))
        assertEquals("16", options.valueOf("-N"))
        assertFalse("throttled-rate must not abort slow mobile connections", options.any { it.name == "--throttled-rate" })
        listOf("--continue", "--no-playlist", "--no-mtime", "--embed-thumbnail", "--add-metadata", "--newline")
            .forEach { name -> assertTrue(name, options.any { it.name == name }) }
        assertEquals(YtDlpOutputParser.PROGRESS_TEMPLATE, options.valueOf("--progress-template"))
    }

    @Test
    fun `adds chrome impersonation only when requested`() {
        assertFalse(options().any { it.name == "--impersonate" })
        val impersonated = DownloadCommand.options(
            formatSelector = "b",
            audioFormat = null,
            tempDir = "/t/tmp",
            outputDir = "/t/output",
            infoJsonPath = null,
            impersonate = true,
        )
        assertEquals("chrome", impersonated.valueOf("--impersonate"))
    }

    @Test
    fun `keeps original audio unless a format is chosen`() {
        assertFalse(options().any { it.name == "-x" || it.name == "--audio-format" })

        val converted = options(AudioFormat.MP3)
        assertTrue(converted.any { it.name == "-x" })
        assertEquals("mp3", converted.valueOf("--audio-format"))
    }

    @Test
    fun `extracts again without an info file`() {
        assertFalse(options(infoJson = null).any { it.name == "--load-info-json" })
    }
}
