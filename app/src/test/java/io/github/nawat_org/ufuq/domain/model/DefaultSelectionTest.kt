package io.github.nawat_org.ufuq.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultSelectionTest {
    private fun video(height: Int) = VideoOption(height, null, "H.264", null, false, "$height")
    private fun audio(format: AudioFormat?) = AudioOption(format, null, null, "ba/b")

    private val options = DownloadOptions(
        video = listOf(1080, 720, 480, 360).map(::video),
        audio = listOf(null, AudioFormat.MP3, AudioFormat.M4A).map(::audio),
    )

    @Test
    fun `default quality picks the tallest option at or below it`() {
        assertEquals(0, options.defaultVideoIndex(null))
        assertEquals(0, options.defaultVideoIndex(2160))
        assertEquals(1, options.defaultVideoIndex(720))
        assertEquals(2, options.defaultVideoIndex(600))
        // Every option is taller: the lowest one.
        assertEquals(3, options.defaultVideoIndex(240))
        assertEquals(0, DownloadOptions(emptyList(), emptyList()).defaultVideoIndex(720))
    }

    @Test
    fun `default audio format picks its option, or the original`() {
        assertEquals(0, options.defaultAudioIndex(null))
        assertEquals(1, options.defaultAudioIndex(AudioFormat.MP3))
        // Not offered: the first option.
        assertEquals(0, options.defaultAudioIndex(AudioFormat.WAV))
    }
}
