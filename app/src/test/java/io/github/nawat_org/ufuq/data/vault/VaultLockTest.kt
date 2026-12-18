package io.github.nawat_org.ufuq.data.vault

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.GeneralSecurityException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Unit tests for vault lock primitives, attempts backoff, legacy migration and origin metadata. */
class VaultLockTest {
    private val dir: File = Files.createTempDirectory("vault-lock-test").toFile()
    private val store = VaultStore { File(dir, "vault") }

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `unlock method secret validation enforces PIN and password rules`() {
        assertFalse(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.BIOMETRIC, "1234"))

        assertFalse(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.PIN, "123"))
        assertFalse(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.PIN, "1234567890123"))
        assertFalse(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.PIN, "12a4"))
        assertTrue(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.PIN, "1234"))
        assertTrue(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.PIN, "123456789012"))

        assertFalse(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.PASSWORD, "12345"))
        assertFalse(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.PASSWORD, "      "))
        assertTrue(VaultUnlockMethod.isValidSecret(VaultUnlockMethod.PASSWORD, "secret"))
    }

    @Test
    fun `PBKDF2-HMAC-SHA256 matches RFC test vectors including multi-block output`() {
        val pass = "password".encodeToByteArray()
        val salt = "salt".encodeToByteArray()
        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            Hex.encode(Pbkdf2.deriveKey(pass, salt, iterations = 1, keyBytes = 32)),
        )
        assertEquals(
            "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43",
            Hex.encode(Pbkdf2.deriveKey(pass, salt, iterations = 2, keyBytes = 32)),
        )
        // 40 bytes crosses the 32-byte SHA-256 block boundary (block 1 + block 2).
        val derived40 = Pbkdf2.deriveKey(pass, salt, iterations = 1, keyBytes = 40)
        assertEquals(40, derived40.size)
        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            Hex.encode(derived40.copyOf(32)),
        )
    }

    @Test
    fun `SecretAead and ChainedAead round-trip and reject wrong key or tampered data`() {
        val innerKey = ByteArray(32) { (it + 1).toByte() }
        val wrongInnerKey = ByteArray(32) { (it + 2).toByte() }
        val outerKey = ByteArray(32) { (it + 3).toByte() }
        val aad = "vault-keyset".encodeToByteArray()
        val plaintext = "sensitive-keyset-bytes".encodeToByteArray()

        val chained = ChainedAead(SecretAead(innerKey), SecretAead(outerKey))
        val ciphertext = chained.encrypt(plaintext, aad)
        assertArrayEquals(plaintext, chained.decrypt(ciphertext, aad))

        try {
            ChainedAead(SecretAead(wrongInnerKey), SecretAead(outerKey)).decrypt(ciphertext, aad)
            fail("decrypted with wrong inner key")
        } catch (expected: WrongSecretException) {
            // Expected.
        }

        val tampered = ciphertext.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
        try {
            chained.decrypt(tampered, aad)
            fail("decrypted tampered ciphertext")
        } catch (expected: GeneralSecurityException) {
            // Expected.
        }

        try {
            SecretAead(innerKey).decrypt(ByteArray(10), aad)
            fail("decrypted truncated ciphertext")
        } catch (expected: WrongSecretException) {
            // Expected.
        }
    }

    @Test
    fun `VaultLockFile encodes and decodes all unlock methods and rejects invalid files`() {
        val keyset = byteArrayOf(0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xab.toByte())
        val salt = ByteArray(16) { it.toByte() }

        val bio = VaultLockFile.decode(VaultLockFile(VaultUnlockMethod.BIOMETRIC, keyset).encode())
        assertEquals(VaultUnlockMethod.BIOMETRIC, bio.method)
        assertArrayEquals(keyset, bio.encryptedKeyset)
        assertNull(bio.salt)
        assertEquals(0, bio.iterations)

        val pin = VaultLockFile.decode(VaultLockFile(VaultUnlockMethod.PIN, keyset, salt, Pbkdf2.ITERATIONS).encode())
        assertEquals(VaultUnlockMethod.PIN, pin.method)
        assertArrayEquals(keyset, pin.encryptedKeyset)
        assertArrayEquals(salt, pin.salt)
        assertEquals(Pbkdf2.ITERATIONS, pin.iterations)

        try {
            VaultLockFile.decode("""{"version":1,"method":"PIN","keyset":"0102"}""".toByteArray())
            fail("accepted PIN lock without salt/iterations")
        } catch (expected: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun `VaultAttempts gives free tries then backs off exponentially up to an hour`() {
        val t0 = 1_000_000L
        var attempts = VaultAttempts()
        repeat(VaultAttempts.FREE_ATTEMPTS) {
            attempts = attempts.failed(t0)
            assertEquals(0L, attempts.waitMs(t0))
        }
        attempts = attempts.failed(t0)
        assertEquals(30_000L, attempts.waitMs(t0))
        attempts = attempts.failed(t0)
        assertEquals(60_000L, attempts.waitMs(t0))
        attempts = attempts.failed(t0)
        assertEquals(120_000L, attempts.waitMs(t0))

        repeat(20) { attempts = attempts.failed(t0) }
        assertEquals(60 * 60_000L, attempts.waitMs(t0))

        assertEquals(attempts, VaultAttempts.decode(attempts.encode()))
    }

    @Test
    fun `VaultStore migrates legacy key file to lock file and persists attempts`() {
        assertFalse(store.exists())
        val legacyBytes = byteArrayOf(1, 2, 3, 4)
        File(store.root, "key").apply {
            parentFile!!.mkdirs()
            writeBytes(legacyBytes)
        }
        assertTrue(store.exists())
        val migrated = store.readLock()
        assertEquals(VaultUnlockMethod.BIOMETRIC, migrated.method)
        assertArrayEquals(legacyBytes, migrated.encryptedKeyset)

        val newLock = VaultLockFile(VaultUnlockMethod.PIN, byteArrayOf(5, 6), ByteArray(16) { 7 }, 1000)
        store.writeLock(newLock)
        assertFalse(File(store.root, "key").exists())
        assertEquals(VaultUnlockMethod.PIN, store.readLock().method)

        val failed = VaultAttempts(failures = 6, lockedUntil = 999_999L)
        store.writeAttempts(failed)
        assertEquals(failed, store.readAttempts())
        store.writeAttempts(VaultAttempts())
        assertEquals(VaultAttempts(), store.readAttempts())
        assertFalse(File(store.root, "attempts").exists())
    }

    @Test
    fun `VaultStore rejects corrupt lock file with IOException`() {
        File(store.root, "lock").apply {
            parentFile!!.mkdirs()
            writeText("""{"method":"PIN","keyset":"not-hex!"}""")
        }
        try {
            store.readLock()
            fail("accepted corrupt lock file")
        } catch (expected: IOException) {
            // Expected.
        }
    }

    @Test
    fun `VaultIndexCodec preserves VaultOrigin and History metadata`() {
        val origin = VaultOrigin(
            folder = "Movies/Trips/",
            fileName = "sunset.mp4",
            history = VaultHistoryEntry(
                url = "https://example.com/watch?v=1",
                title = "Sunset Clip",
                thumbnailUrl = "https://example.com/thumb.jpg",
                formatSelector = "bestvideo+bestaudio",
                audioFormat = "MP3",
                createdAt = 123_456L,
                sponsorBlock = true,
            ),
        )
        val withOrigin = VaultItem(
            id = "id-1",
            title = "Sunset",
            mimeType = "video/mp4",
            extension = "mp4",
            sizeBytes = 4096,
            durationMs = 15_000,
            isAudio = false,
            addedAt = 200_000L,
            hasThumbnail = true,
            origin = origin,
        )
        val withoutOrigin = VaultItem(
            id = "id-2",
            title = "Track",
            mimeType = "audio/mp4",
            extension = "m4a",
            sizeBytes = 2048,
            durationMs = null,
            isAudio = true,
            addedAt = 100_000L,
            hasThumbnail = false,
            origin = null,
        )

        val decoded = VaultIndexCodec.decode(VaultIndexCodec.encode(listOf(withOrigin, withoutOrigin)))
        assertEquals(listOf(withOrigin, withoutOrigin), decoded)
        assertNotNull(decoded[0].origin?.history)
        assertNull(decoded[1].origin)
    }

    @Test
    fun `VaultSaver exportName and safeName strip illegal filesystem characters`() {
        val item = VaultItem("id", "My: Video/Clip?*", "video/mp4", "mp4", 10, null, false, 1, false)
        assertEquals("My_ Video_Clip__.mp4", VaultSaver.exportName(item))

        val blankTitle = item.copy(title = "   ", extension = "")
        assertEquals("Ufuq", VaultSaver.exportName(blankTitle))
        assertEquals("a_b_c", VaultSaver.safeName(" a/b\\c "))
    }
}
