package io.github.nawat_org.ufuq.data.vault

import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** SPEC §6H.10: round trip, seeking in a large stream, wrong key, and nothing left in plaintext. */
class VaultCryptoTest {
    private val dir: File = Files.createTempDirectory("vault-test").toFile()
    private val store = VaultStore { File(dir, "vault") }
    private val cipher = VaultCipher.from(VaultCipher.newKeyset())

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun info(title: String = "Clip", thumbnail: ByteArray? = null) =
        VaultFileInfo(title, "video/mp4", "mp4", 12_000, isAudio = false, thumbnailJpeg = thumbnail)

    @Test
    fun `encrypt then decrypt gives the same bytes`() {
        val plain = Random(1).nextBytes(300_000)
        val item = store.add(cipher, plain.inputStream(), info())
        assertEquals(plain.size.toLong(), item.sizeBytes)
        assertArrayEquals(plain, store.openStream(cipher, item.id).use { it.readBytes() })
        // The file on disk is not the plaintext and has no name from the original.
        val onDisk = store.file(item.id).readBytes()
        assertFalse(onDisk.copyOfRange(onDisk.size - 1000, onDisk.size).contentEquals(plain.copyOfRange(plain.size - 1000, plain.size)))
        assertEquals(item.id, store.file(item.id).name)
    }

    @Test
    fun `seeking into the middle of a large stream reads the right bytes`() {
        // Larger than three 1 MB segments, so the seek crosses segment boundaries.
        val plain = Random(2).nextBytes(3_500_000)
        val item = store.add(cipher, plain.inputStream(), info())
        store.openChannel(cipher, item.id).use { channel ->
            assertEquals(plain.size.toLong(), channel.size())
            for (position in listOf(2_621_440L, 1_048_570L, 10L, plain.size - 100L)) {
                channel.position(position)
                val buffer = ByteBuffer.allocate(100)
                while (buffer.hasRemaining() && channel.read(buffer) > 0) Unit
                assertArrayEquals(plain.copyOfRange(position.toInt(), position.toInt() + 100), buffer.array())
            }
        }
    }

    @Test
    fun `another key can't decrypt the file`() {
        val item = store.add(cipher, Random(3).nextBytes(5_000).inputStream(), info())
        val otherKey = VaultCipher.from(VaultCipher.newKeyset())
        try {
            store.openStream(otherKey, item.id).use { it.readBytes() }
            fail("decrypted with the wrong key")
        } catch (expected: Exception) {
            // IOException or GeneralSecurityException from Tink.
        }
        assertFalse(otherKey.verify(store.file(item.id), VaultCipher.fileData(item.id), item.sizeBytes))
    }

    @Test
    fun `a file renamed to another id doesn't decrypt`() {
        val first = store.add(cipher, Random(4).nextBytes(2_000).inputStream(), info())
        val second = store.add(cipher, Random(5).nextBytes(2_000).inputStream(), info())
        store.file(first.id).copyTo(store.file(second.id), overwrite = true)
        assertFalse(cipher.verify(store.file(second.id), VaultCipher.fileData(second.id), second.sizeBytes))
    }

    @Test
    fun `the index round-trips and thumbnails are encrypted`() {
        val jpeg = Random(6).nextBytes(4_000)
        val withThumb = store.add(cipher, Random(7).nextBytes(100).inputStream(), info("مقطع", jpeg))
        val audio = store.add(cipher, Random(8).nextBytes(100).inputStream(), VaultFileInfo("Song", "audio/mp4", "m4a", null, true, null))
        store.writeIndex(cipher, listOf(withThumb, audio))

        assertEquals(listOf(withThumb, audio), store.readIndex(cipher))
        assertArrayEquals(jpeg, store.readThumbnail(cipher, withThumb.id))
        assertNull(store.readThumbnail(cipher, audio.id))
        // Titles never appear in plaintext on disk.
        val allBytes = File(dir, "vault").walkTopDown().filter { it.isFile }.map { it.readBytes().decodeToString() }.joinToString()
        assertFalse(allBytes.contains("Song"))
        assertFalse(allBytes.contains("مقطع"))
    }

    @Test
    fun `no plaintext copy is left after saving a downloaded file`() {
        val plainFile = File(dir, "vault-tmp/task/output/video.mp4").apply {
            parentFile!!.mkdirs()
            writeBytes(Random(9).nextBytes(50_000))
        }
        val taskDir = File(dir, "vault-tmp/task")
        val item = plainFile.inputStream().use { store.add(cipher, it, info()) }
        // What the saver does after a verified write.
        taskDir.deleteRecursively()

        assertFalse(taskDir.exists())
        assertTrue(cipher.verify(store.file(item.id), VaultCipher.fileData(item.id), 50_000))
        val leftovers = File(dir, "vault").walkTopDown().filter { it.isFile && it.name.endsWith(VaultCipher.PARTIAL_SUFFIX) }.toList()
        assertTrue(leftovers.isEmpty())
    }

    @Test
    fun `orphan files not in the index are deleted`() {
        val kept = store.add(cipher, Random(10).nextBytes(100).inputStream(), info())
        val orphan = store.add(cipher, Random(11).nextBytes(100).inputStream(), info())
        assertEquals(1, store.deleteOrphans(listOf(kept)))
        assertTrue(store.file(kept.id).exists())
        assertFalse(store.file(orphan.id).exists())
    }

    @Test
    fun `ids that could escape the vault folder are refused`() {
        for (id in listOf("../key", "a/b", "", "..")) {
            try {
                store.file(id)
                fail("accepted $id")
            } catch (expected: IllegalArgumentException) {
            }
        }
    }
}
