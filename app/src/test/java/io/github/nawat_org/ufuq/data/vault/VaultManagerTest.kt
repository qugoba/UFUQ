package io.github.nawat_org.ufuq.data.vault

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.crypto.tink.Aead
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Unit tests for [VaultManager] unlock flows, method switching, holds and lock concurrency. */
class VaultManagerTest {
    private val dir: File = Files.createTempDirectory("vault-manager-test").toFile()
    private val store = VaultStore { File(dir, "vault") }
    private val keyStore = FakeVaultKeyStore()
    private val settings = SettingsStore(FakeDataStore())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun cleanUp() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun newManager() = VaultManager(store, keyStore, settings, scope)

    private fun info(title: String) =
        VaultFileInfo(title, "video/mp4", "mp4", 5_000, isAudio = false, thumbnailJpeg = null)

    @Test
    fun `set up with PIN, lock, reject wrong PIN and unlock with right PIN`() = runBlocking {
        val manager = newManager()
        assertEquals(VaultOutcome.SUCCESS, manager.setUpWithSecret(VaultUnlockMethod.PIN, "2468".encodeToByteArray()))
        assertEquals(VaultState.UNLOCKED, manager.state.value)
        assertEquals(VaultUnlockMethod.PIN, manager.method.value)

        val payload = "secret-video-bytes".encodeToByteArray()
        val item = manager.add(ByteArrayInputStream(payload), info("Clip 1"))
        assertEquals(listOf(item), manager.items.value)

        manager.lock()
        assertEquals(VaultState.LOCKED, manager.state.value)
        assertTrue(manager.items.value.isEmpty())

        assertEquals(VaultOutcome.WRONG_SECRET, manager.unlockWithSecret("0000".encodeToByteArray()))
        assertEquals(VaultState.LOCKED, manager.state.value)

        assertEquals(VaultOutcome.SUCCESS, manager.unlockWithSecret("2468".encodeToByteArray()))
        assertEquals(VaultState.UNLOCKED, manager.state.value)
        assertEquals(listOf(item), manager.items.value)
        assertArrayEquals(payload, manager.openStream(item.id).use { it.readBytes() })
    }

    @Test
    fun `wrong PIN attempts trigger backoff after free tries`() = runBlocking {
        val manager = newManager()
        assertEquals(VaultOutcome.SUCCESS, manager.setUpWithSecret(VaultUnlockMethod.PIN, "1357".encodeToByteArray()))
        manager.lock()

        repeat(VaultAttempts.FREE_ATTEMPTS) {
            assertEquals(VaultOutcome.WRONG_SECRET, manager.unlockWithSecret("9999".encodeToByteArray()))
        }
        assertEquals(VaultOutcome.TOO_MANY_ATTEMPTS, manager.unlockWithSecret("9999".encodeToByteArray()))
        assertTrue(manager.retryAfterMs() > 0L)
        assertEquals(VaultOutcome.TOO_MANY_ATTEMPTS, manager.unlockWithSecret("1357".encodeToByteArray()))
    }

    @Test
    fun `changing unlock method keeps encrypted files readable`() = runBlocking {
        val manager = newManager()
        assertEquals(VaultOutcome.SUCCESS, manager.setUpWithSecret(VaultUnlockMethod.PIN, "1234".encodeToByteArray()))
        val payload = "keep-me-safe".encodeToByteArray()
        val item = manager.add(ByteArrayInputStream(payload), info("Saved"))

        // Switch PIN -> Password.
        assertEquals(VaultOutcome.SUCCESS, manager.changeToSecret(VaultUnlockMethod.PASSWORD, "strongpass".encodeToByteArray()))
        assertEquals(VaultUnlockMethod.PASSWORD, manager.method.value)
        manager.lock()
        assertEquals(VaultOutcome.WRONG_SECRET, manager.unlockWithSecret("1234".encodeToByteArray()))
        assertEquals(VaultOutcome.SUCCESS, manager.unlockWithSecret("strongpass".encodeToByteArray()))
        assertArrayEquals(payload, manager.openStream(item.id).use { it.readBytes() })

        // Switch Password -> Biometric: old secret key is dropped and files still decrypt.
        assertEquals(VaultOutcome.SUCCESS, manager.prepareBiometric())
        assertEquals(VaultOutcome.SUCCESS, manager.changeToBiometric())
        assertEquals(VaultUnlockMethod.BIOMETRIC, manager.method.value)
        assertFalse(keyStore.hasKey(VaultUnlockMethod.PASSWORD))
        assertTrue(keyStore.hasKey(VaultUnlockMethod.BIOMETRIC))
        manager.lock()
        assertEquals(VaultOutcome.SUCCESS, manager.unlock())
        assertArrayEquals(payload, manager.openStream(item.id).use { it.readBytes() })
    }

    @Test
    fun `locking during add does not overwrite existing index or orphan older files`() = runBlocking {
        val manager = newManager()
        assertEquals(VaultOutcome.SUCCESS, manager.setUpWithSecret(VaultUnlockMethod.PIN, "5555".encodeToByteArray()))
        val firstPayload = "first-file".encodeToByteArray()
        val first = manager.add(ByteArrayInputStream(firstPayload), info("First"))

        // Simulate auto-lock firing while a second file is still being encrypted outside the mutex.
        val lockingStream = object : FilterInputStream(ByteArrayInputStream("second-file".encodeToByteArray())) {
            private var locked = false
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (!locked) {
                    locked = true
                    manager.lock()
                }
                return super.read(b, off, len)
            }
        }

        try {
            manager.add(lockingStream, info("Second"))
            fail("add() succeeded after the vault locked")
        } catch (expected: VaultLockedException) {
            // Expected.
        }

        // Only the first encrypted file should remain on disk, and re-unlocking must preserve it.
        assertEquals(listOf(first.id), File(store.root, "files").list()?.toList().orEmpty())
        assertEquals(VaultOutcome.SUCCESS, manager.unlockWithSecret("5555".encodeToByteArray()))
        assertEquals(listOf(first), manager.items.value)
        assertArrayEquals(firstPayload, manager.openStream(first.id).use { it.readBytes() })
    }

    @Test
    fun `remove throws when locked and leaves existing items intact`() = runBlocking {
        val manager = newManager()
        assertEquals(VaultOutcome.SUCCESS, manager.setUpWithSecret(VaultUnlockMethod.PIN, "7777".encodeToByteArray()))
        val item = manager.add(ByteArrayInputStream("data".encodeToByteArray()), info("Keep"))
        manager.lock()

        try {
            manager.remove(item.id)
            fail("remove() succeeded while locked")
        } catch (expected: VaultLockedException) {
            // Expected.
        }

        assertEquals(VaultOutcome.SUCCESS, manager.unlockWithSecret("7777".encodeToByteArray()))
        assertEquals(listOf(item), manager.items.value)
    }

    @Test
    fun `holdOpen pauses auto-lock until every hold is released`(): Unit = runBlocking {
        val manager = newManager()
        assertEquals(VaultOutcome.SUCCESS, manager.setUpWithSecret(VaultUnlockMethod.PIN, "8888".encodeToByteArray()))

        val releaseFirst = manager.holdOpen()
        val releaseSecond = manager.holdOpen()
        manager.onAppBackground()
        assertEquals(VaultState.UNLOCKED, manager.state.value)

        // Calling the same release callback twice must not release the second hold.
        releaseFirst()
        releaseFirst()
        manager.onAppBackground()
        assertEquals(VaultState.UNLOCKED, manager.state.value)

        releaseSecond()
        manager.onAppBackground()
        withTimeout(2_000) {
            manager.state.first { it == VaultState.LOCKED }
        }
        Unit
    }

    private class FakeVaultKeyStore : VaultKeyStore() {
        private var bioKey: Aead? = null
        private var secretKey: Aead? = null

        override fun hasKey(method: VaultUnlockMethod): Boolean =
            if (method.usesSecret) secretKey != null else bioKey != null

        override fun createSecretKeyIfMissing() {
            if (secretKey == null) secretKey = SecretAead(ByteArray(32) { (it + 11).toByte() })
        }

        override fun secretAead(): Aead = requireNotNull(secretKey) { "No fake secret key" }

        override fun createKeyIfMissing() {
            if (bioKey == null) bioKey = SecretAead(ByteArray(32) { (it + 29).toByte() })
        }

        override fun aead(): Aead = requireNotNull(bioKey) { "No fake biometric key" }

        override fun deleteKey(method: VaultUnlockMethod?) {
            if (method == null || !method.usesSecret) bioKey = null
            if (method == null || method.usesSecret) secretKey = null
        }
    }

    private class FakeDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }
}
