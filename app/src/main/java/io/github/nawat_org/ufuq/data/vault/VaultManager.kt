package io.github.nawat_org.ufuq.data.vault

import android.util.Log
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkProtoKeysetFormat
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import java.io.IOException
import java.io.InputStream
import java.nio.channels.SeekableByteChannel
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class VaultState {
    /** No vault yet. */
    NOT_SET_UP,
    LOCKED,
    UNLOCKED,

    /** The Keystore key is gone (e.g. the screen lock was removed): the files can't be decrypted. */
    KEY_LOST,
}

enum class VaultOutcome {
    SUCCESS,
    NEEDS_AUTHENTICATION,
    KEY_LOST,

    /** The PIN or password was wrong. */
    WRONG_SECRET,

    /** Too many wrong PINs or passwords: wait [VaultManager.retryAfterMs]. */
    TOO_MANY_ATTEMPTS,
    FAILED,
}

class VaultLockedException : IOException("The vault is locked")

/**
 * The vault session (SPEC §6H.4). The decrypted keyset exists only in memory while unlocked; locking
 * drops it, the index and the thumbnails. Every vault operation goes through here.
 */
@Singleton
class VaultManager @Inject constructor(
    private val store: VaultStore,
    private val keyStore: VaultKeyStore,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(VaultState.NOT_SET_UP)
    val state: StateFlow<VaultState> = mutableState.asStateFlow()

    private val mutableMethod = MutableStateFlow<VaultUnlockMethod?>(null)

    /** How the vault opens; null before it is set up. */
    val method: StateFlow<VaultUnlockMethod?> = mutableMethod.asStateFlow()

    private val mutableItems = MutableStateFlow<List<VaultItem>>(emptyList())

    /** The index, newest first; empty while locked. */
    val items: StateFlow<List<VaultItem>> = mutableItems.asStateFlow()

    private class Session(
        val keyset: KeysetHandle,
        val cipher: VaultCipher,
        var items: List<VaultItem>,
    )

    private val sessionLock = Any()

    @Volatile
    private var session: Session? = null
    private val mutex = Mutex()
    private var lockJob: Job? = null
    private val holds = AtomicInteger()

    init {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                if (mutableState.value == VaultState.NOT_SET_UP) {
                    mutableState.value = storedState()
                }
            }
        }
    }

    private fun storedState(): VaultState {
        if (!store.exists()) return VaultState.NOT_SET_UP
        val lock = try {
            store.readLock()
        } catch (e: IOException) {
            return VaultState.KEY_LOST
        }
        mutableMethod.value = lock.method
        return if (keyStore.hasKey(lock.method)) VaultState.LOCKED else VaultState.KEY_LOST
    }

    /**
     * Step 1 of setting up with, or switching to, [VaultUnlockMethod.BIOMETRIC], before the user
     * authenticates: the auth-bound key must exist first.
     */
    suspend fun prepareBiometric(): VaultOutcome = withContext(Dispatchers.IO) {
        try {
            keyStore.createKeyIfMissing()
            VaultOutcome.SUCCESS
        } catch (e: Exception) {
            Log.w(TAG, "Could not create the vault key", e)
            VaultOutcome.FAILED
        }
    }

    /** Step 2 of the biometric set-up, right after the user authenticated: a new keyset, encrypted by the Keystore key. */
    suspend fun finishSetUp(): VaultOutcome = createVault { keyset -> biometricLock(keyset) }

    /** Sets up the vault with its own PIN or password ([secret] is UTF-8; the caller wipes it). */
    suspend fun setUpWithSecret(method: VaultUnlockMethod, secret: ByteArray): VaultOutcome = createVault { keyset ->
        keyStore.createSecretKeyIfMissing()
        secretLock(method, keyset, secret)
    }

    private suspend fun createVault(lockFor: (KeysetHandle) -> VaultLockFile): VaultOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            guarded {
                val keyset = VaultCipher.newKeyset()
                val lock = lockFor(keyset)
                val newCipher = VaultCipher.from(keyset)
                store.writeLock(lock)
                store.writeAttempts(VaultAttempts())
                store.writeIndex(newCipher, emptyList())
                mutableMethod.value = lock.method
                open(keyset, newCipher, emptyList())
            }
        }
    }

    /** Biometric method, right after the user authenticated: decrypts the keyset and the index. */
    suspend fun unlock(): VaultOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            guarded {
                val lock = store.readLock()
                if (lock.method.usesSecret) return@guarded VaultOutcome.FAILED
                openWith(TinkProtoKeysetFormat.parseEncryptedKeyset(lock.encryptedKeyset, keyStore.aead(), VaultCipher.KEYSET_DATA, RegistryConfiguration.get()))
            }
        }
    }

    /** PIN or password method ([secret] is UTF-8; the caller wipes it). Wrong tries are counted. */
    suspend fun unlockWithSecret(secret: ByteArray): VaultOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            val attempts = store.readAttempts()
            if (attempts.waitMs(System.currentTimeMillis()) > 0) return@withLock VaultOutcome.TOO_MANY_ATTEMPTS
            val outcome = guarded {
                val lock = store.readLock()
                val salt = lock.salt
                if (!lock.method.usesSecret || salt == null) return@guarded VaultOutcome.FAILED
                val aead = secretAead(secret, salt, lock.iterations)
                openWith(TinkProtoKeysetFormat.parseEncryptedKeyset(lock.encryptedKeyset, aead, VaultCipher.KEYSET_DATA, RegistryConfiguration.get()))
            }
            when (outcome) {
                VaultOutcome.SUCCESS -> store.writeAttempts(VaultAttempts())
                VaultOutcome.WRONG_SECRET -> {
                    val failed = attempts.failed(System.currentTimeMillis())
                    store.writeAttempts(failed)
                    if (failed.waitMs(System.currentTimeMillis()) > 0) return@withLock VaultOutcome.TOO_MANY_ATTEMPTS
                }
                else -> Unit
            }
            outcome
        }
    }

    /** How long until the next PIN or password try is allowed; 0 when it is now. */
    suspend fun retryAfterMs(): Long = withContext(Dispatchers.IO) { store.readAttempts().waitMs(System.currentTimeMillis()) }

    /** Switches an unlocked vault to its own PIN or password. Its files stay as they are. */
    suspend fun changeToSecret(method: VaultUnlockMethod, secret: ByteArray): VaultOutcome = changeLock { keyset ->
        keyStore.createSecretKeyIfMissing()
        secretLock(method, keyset, secret)
    }

    /** Switches an unlocked vault to the biometric method, right after the user authenticated ([prepareBiometric] first). */
    suspend fun changeToBiometric(): VaultOutcome = changeLock(::biometricLock)

    private suspend fun changeLock(lockFor: (KeysetHandle) -> VaultLockFile): VaultOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = session ?: return@withLock VaultOutcome.FAILED
            guarded {
                val previous = mutableMethod.value
                val lock = lockFor(current.keyset)
                store.writeLock(lock)
                store.writeAttempts(VaultAttempts())
                mutableMethod.value = lock.method
                // The other method's key is no longer needed.
                if (previous != null && previous.usesSecret != lock.method.usesSecret) keyStore.deleteKey(previous)
                VaultOutcome.SUCCESS
            }
        }
    }

    private fun biometricLock(keyset: KeysetHandle) = VaultLockFile(
        VaultUnlockMethod.BIOMETRIC,
        TinkProtoKeysetFormat.serializeEncryptedKeyset(keyset, keyStore.aead(), VaultCipher.KEYSET_DATA, RegistryConfiguration.get()),
    )

    private fun secretLock(method: VaultUnlockMethod, keyset: KeysetHandle, secret: ByteArray): VaultLockFile {
        val salt = Pbkdf2.newSalt()
        val aead = secretAead(secret, salt, Pbkdf2.ITERATIONS)
        return VaultLockFile(method, TinkProtoKeysetFormat.serializeEncryptedKeyset(keyset, aead, VaultCipher.KEYSET_DATA, RegistryConfiguration.get()), salt, Pbkdf2.ITERATIONS)
    }

    private fun secretAead(secret: ByteArray, salt: ByteArray, iterations: Int): ChainedAead {
        val key = Pbkdf2.deriveKey(secret, salt, iterations)
        try {
            return ChainedAead(inner = SecretAead(key), outer = keyStore.secretAead())
        } finally {
            key.fill(0)
        }
    }

    private fun openWith(keyset: KeysetHandle): VaultOutcome {
        val newCipher = VaultCipher.from(keyset)
        val index = store.readIndex(newCipher)
        val orphans = store.deleteOrphans(index)
        if (orphans > 0) Log.i(TAG, "Deleted $orphans unfinished vault file(s)")
        return open(keyset, newCipher, index)
    }

    private fun open(newKeyset: KeysetHandle, newCipher: VaultCipher, index: List<VaultItem>): VaultOutcome {
        val sorted = index.sortedByDescending { it.addedAt }
        synchronized(sessionLock) {
            session = Session(newKeyset, newCipher, sorted)
            mutableItems.value = sorted
            mutableState.value = VaultState.UNLOCKED
        }
        return VaultOutcome.SUCCESS
    }

    private inline fun guarded(block: () -> VaultOutcome): VaultOutcome = try {
        block()
    } catch (e: Exception) {
        when {
            generateSequence(e as Throwable) { it.cause }.any { it is WrongSecretException } -> VaultOutcome.WRONG_SECRET
            VaultKeyStore.isKeyLost(e) -> VaultOutcome.KEY_LOST.also { mutableState.value = VaultState.KEY_LOST }
            VaultKeyStore.needsAuthentication(e) -> VaultOutcome.NEEDS_AUTHENTICATION
            else -> VaultOutcome.FAILED.also { Log.w(TAG, "Vault operation failed", e) }
        }
    }

    fun lock() {
        synchronized(sessionLock) {
            lockJob?.cancel()
            lockJob = null
            session = null
            mutableItems.value = emptyList()
            mutableState.compareAndSet(VaultState.UNLOCKED, VaultState.LOCKED)
        }
    }

    /**
     * Encrypts [input] into the vault and adds it to the index.
     *
     * @throws VaultLockedException if the vault is locked.
     * @throws IOException if encrypting or checking the file fails.
     */
    suspend fun add(input: InputStream, info: VaultFileInfo): VaultItem = withContext(Dispatchers.IO) {
        val current = session ?: throw VaultLockedException()
        val item = store.add(current.cipher, input, info)
        mutex.withLock {
            // Read the session's own list under sessionLock: lock() empties mutableItems without
            // holding mutex, so reading mutableItems here could write an index with only [item] and
            // make the next unlock delete every older file as an orphan.
            val updated = synchronized(sessionLock) {
                if (session !== current) null else listOf(item) + current.items
            }
            if (updated == null) {
                store.delete(item.id)
                throw VaultLockedException()
            }
            try {
                store.writeIndex(current.cipher, updated)
            } catch (e: Exception) {
                store.delete(item.id)
                throw e as? IOException ?: IOException("Could not update the vault index", e)
            }
            synchronized(sessionLock) {
                if (session === current) {
                    current.items = updated
                    mutableItems.value = updated
                }
            }
        }
        item
    }

    /** @throws VaultLockedException if the vault is locked. */
    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        val current = session ?: throw VaultLockedException()
        mutex.withLock {
            val updated = synchronized(sessionLock) {
                if (session !== current) null else current.items.filterNot { it.id == id }
            } ?: throw VaultLockedException()
            store.writeIndex(current.cipher, updated)
            synchronized(sessionLock) {
                if (session === current) {
                    current.items = updated
                    mutableItems.value = updated
                }
            }
            store.delete(id)
        }
    }

    /** A seekable decrypting channel over the plaintext (§6H.7). @throws VaultLockedException */
    fun openChannel(id: String): SeekableByteChannel = store.openChannel((session ?: throw VaultLockedException()).cipher, id)

    /** @throws VaultLockedException if the vault is locked. */
    fun openStream(id: String): InputStream = store.openStream((session ?: throw VaultLockedException()).cipher, id)

    suspend fun thumbnail(id: String): ByteArray? = withContext(Dispatchers.IO) {
        session?.cipher?.let { store.readThumbnail(it, id) }
    }

    /** Deletes the vault and its key. Its files are gone for good. */
    suspend fun reset() = withContext(Dispatchers.IO) {
        mutex.withLock {
            lock()
            store.deleteAll()
            keyStore.deleteKey()
            mutableMethod.value = null
            mutableState.value = VaultState.NOT_SET_UP
        }
    }

    /**
     * Keeps the vault open while the app shows a system screen on purpose, such as the file picker
     * for "Move a file to the vault"; auto-lock would otherwise lock it. Call the returned function
     * when that screen is done.
     */
    fun holdOpen(): () -> Unit {
        holds.incrementAndGet()
        var released = false
        return {
            if (!released) {
                released = true
                holds.decrementAndGet()
            }
        }
    }

    /** Auto-lock (§6H.4): immediately or after the chosen delay once the app is in the background. */
    fun onAppBackground() {
        synchronized(sessionLock) {
            if (mutableState.value != VaultState.UNLOCKED || holds.get() > 0) return
            lockJob?.cancel()
            lockJob = scope.launch {
                val delayMs = settings.vaultAutoLock.first().delayMs
                if (delayMs > 0) delay(delayMs)
                lock()
            }
        }
    }

    fun onAppForeground() {
        synchronized(sessionLock) {
            lockJob?.cancel()
            lockJob = null
        }
    }

    private companion object {
        const val TAG = "UfuqVault"
    }
}
