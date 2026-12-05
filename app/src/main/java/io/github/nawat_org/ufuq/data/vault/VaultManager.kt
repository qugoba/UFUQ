package io.github.nawat_org.ufuq.data.vault

import android.util.Log
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkProtoKeysetFormat
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import java.io.File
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

enum class VaultOutcome { SUCCESS, NEEDS_AUTHENTICATION, KEY_LOST, FAILED }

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

    private val mutableItems = MutableStateFlow<List<VaultItem>>(emptyList())

    /** The index, newest first; empty while locked. */
    val items: StateFlow<List<VaultItem>> = mutableItems.asStateFlow()

    @Volatile
    private var cipher: VaultCipher? = null
    private val mutex = Mutex()
    private var lockJob: Job? = null
    private val holds = AtomicInteger()

    init {
        scope.launch(Dispatchers.IO) { mutableState.compareAndSet(VaultState.NOT_SET_UP, storedState()) }
    }

    private fun storedState() = when {
        !store.exists() -> VaultState.NOT_SET_UP
        !keyStore.hasKey() -> VaultState.KEY_LOST
        else -> VaultState.LOCKED
    }

    /** Step 1 of setting up, before the user authenticates: the auth-bound key must exist first. */
    suspend fun prepareSetUp(): VaultOutcome = withContext(Dispatchers.IO) {
        try {
            keyStore.createKeyIfMissing()
            VaultOutcome.SUCCESS
        } catch (e: Exception) {
            Log.w(TAG, "Could not create the vault key", e)
            VaultOutcome.FAILED
        }
    }

    /** Step 2, right after the user authenticated: a new keyset, encrypted by the Keystore key. */
    suspend fun finishSetUp(): VaultOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            guarded {
                val keyset = VaultCipher.newKeyset()
                val encrypted = TinkProtoKeysetFormat.serializeEncryptedKeyset(keyset, keyStore.aead(), VaultCipher.KEYSET_DATA, RegistryConfiguration.get())
                val newCipher = VaultCipher.from(keyset)
                store.root.mkdirs()
                writeAtomically(store.keysetFile, encrypted)
                store.writeIndex(newCipher, emptyList())
                open(newCipher, emptyList())
            }
        }
    }

    /** Right after the user authenticated: decrypts the keyset and the index. */
    suspend fun unlock(): VaultOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            guarded {
                val keyset = TinkProtoKeysetFormat.parseEncryptedKeyset(store.keysetFile.readBytes(), keyStore.aead(), VaultCipher.KEYSET_DATA, RegistryConfiguration.get())
                val newCipher = VaultCipher.from(keyset)
                val index = store.readIndex(newCipher)
                val orphans = store.deleteOrphans(index)
                if (orphans > 0) Log.i(TAG, "Deleted $orphans unfinished vault file(s)")
                open(newCipher, index)
            }
        }
    }

    private fun open(newCipher: VaultCipher, index: List<VaultItem>): VaultOutcome {
        cipher = newCipher
        mutableItems.value = index.sortedByDescending { it.addedAt }
        mutableState.value = VaultState.UNLOCKED
        return VaultOutcome.SUCCESS
    }

    private inline fun guarded(block: () -> VaultOutcome): VaultOutcome = try {
        block()
    } catch (e: Exception) {
        when {
            VaultKeyStore.isKeyLost(e) -> VaultOutcome.KEY_LOST.also { mutableState.value = VaultState.KEY_LOST }
            VaultKeyStore.needsAuthentication(e) -> VaultOutcome.NEEDS_AUTHENTICATION
            else -> VaultOutcome.FAILED.also { Log.w(TAG, "Vault operation failed", e) }
        }
    }

    fun lock() {
        lockJob?.cancel()
        cipher = null
        mutableItems.value = emptyList()
        mutableState.compareAndSet(VaultState.UNLOCKED, VaultState.LOCKED)
    }

    /**
     * Encrypts [input] into the vault and adds it to the index.
     *
     * @throws VaultLockedException if the vault is locked.
     * @throws IOException if encrypting or checking the file fails.
     */
    suspend fun add(input: InputStream, info: VaultFileInfo): VaultItem = withContext(Dispatchers.IO) {
        val current = cipher ?: throw VaultLockedException()
        val item = store.add(current, input, info)
        mutex.withLock {
            val updated = listOf(item) + mutableItems.value
            try {
                store.writeIndex(current, updated)
            } catch (e: Exception) {
                store.delete(item.id)
                throw e as? IOException ?: IOException("Could not update the vault index", e)
            }
            if (cipher === current) mutableItems.value = updated
        }
        item
    }

    /** @throws VaultLockedException if the vault is locked. */
    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        val current = cipher ?: throw VaultLockedException()
        mutex.withLock {
            val updated = mutableItems.value.filterNot { it.id == id }
            store.writeIndex(current, updated)
            mutableItems.value = updated
            store.delete(id)
        }
    }

    /** A seekable decrypting channel over the plaintext (§6H.7). @throws VaultLockedException */
    fun openChannel(id: String): SeekableByteChannel = store.openChannel(cipher ?: throw VaultLockedException(), id)

    /** @throws VaultLockedException if the vault is locked. */
    fun openStream(id: String): InputStream = store.openStream(cipher ?: throw VaultLockedException(), id)

    suspend fun thumbnail(id: String): ByteArray? = withContext(Dispatchers.IO) {
        cipher?.let { store.readThumbnail(it, id) }
    }

    /** Deletes the vault and its key. Its files are gone for good. */
    suspend fun reset() = withContext(Dispatchers.IO) {
        mutex.withLock {
            lock()
            store.deleteAll()
            keyStore.deleteKey()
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
        if (mutableState.value != VaultState.UNLOCKED || holds.get() > 0) return
        lockJob?.cancel()
        lockJob = scope.launch {
            val delayMs = settings.vaultAutoLock.first().delayMs
            if (delayMs > 0) delay(delayMs)
            lock()
        }
    }

    fun onAppForeground() {
        lockJob?.cancel()
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val partial = File(target.path + VaultCipher.PARTIAL_SUFFIX)
        partial.writeBytes(bytes)
        if (!partial.renameTo(target) && !(target.delete() && partial.renameTo(target))) {
            partial.delete()
            throw IOException("Could not write the vault key file")
        }
    }

    private companion object {
        const val TAG = "UfuqVault"
    }
}
