package io.github.nawat_org.ufuq.data.vault

import com.google.crypto.tink.Aead
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** How the vault opens (SPEC §6H.4); the user picks one when setting it up and can change it later. */
enum class VaultUnlockMethod {
    /** A strong biometric or the phone's own PIN, pattern or password (auth-bound Keystore key). */
    BIOMETRIC,

    /** A PIN of the vault's own, digits only. */
    PIN,

    /** A password of the vault's own. */
    PASSWORD,
    ;

    val usesSecret: Boolean get() = this != BIOMETRIC

    companion object {
        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 12
        const val MIN_PASSWORD_LENGTH = 6

        /** Whether [secret] may be used as a new PIN or password for [method]. */
        fun isValidSecret(method: VaultUnlockMethod, secret: String): Boolean = when (method) {
            BIOMETRIC -> false
            PIN -> secret.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && secret.all { it in '0'..'9' }
            PASSWORD -> secret.length >= MIN_PASSWORD_LENGTH && secret.isNotBlank()
        }
    }
}

/**
 * The vault's `lock` file: the unlock method and the Tink keyset, encrypted for that method.
 *
 * - [VaultUnlockMethod.BIOMETRIC]: encrypted by the auth-bound Keystore key (as the older `key` file).
 * - PIN or password: encrypted twice ([ChainedAead]): by a key derived from the secret with
 *   PBKDF2-HMAC-SHA256 ([salt], [iterations]), then by a Keystore key without user authentication.
 *   The Keystore layer means a copied vault can't be guessed at off the phone; [VaultAttempts] slows
 *   guessing on it.
 *
 * One file, written atomically, so the method and the keyset can never disagree after a crash.
 */
class VaultLockFile(
    val method: VaultUnlockMethod,
    val encryptedKeyset: ByteArray,
    val salt: ByteArray? = null,
    val iterations: Int = 0,
) {
    fun encode(): ByteArray = JsonObject(
        buildMap {
            put("version", JsonPrimitive(VERSION))
            put("method", JsonPrimitive(method.name))
            put("keyset", JsonPrimitive(Hex.encode(encryptedKeyset)))
            salt?.let { put("salt", JsonPrimitive(Hex.encode(it))) }
            if (iterations > 0) put("iterations", JsonPrimitive(iterations))
        },
    ).toString().toByteArray()

    companion object {
        private const val VERSION = 1

        /** @throws IllegalArgumentException if [bytes] isn't a lock file this version understands. */
        fun decode(bytes: ByteArray): VaultLockFile {
            val o = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
            fun string(key: String) = o[key]?.jsonPrimitive?.content
            val method = VaultUnlockMethod.valueOf(requireNotNull(string("method")) { "No unlock method" })
            val lock = VaultLockFile(
                method = method,
                encryptedKeyset = Hex.decode(requireNotNull(string("keyset")) { "No keyset" }),
                salt = string("salt")?.let(Hex::decode),
                iterations = o["iterations"]?.jsonPrimitive?.intOrNull ?: 0,
            )
            require(!method.usesSecret || (lock.salt != null && lock.iterations > 0)) { "No key derivation parameters" }
            return lock
        }
    }
}

/** The PIN or password was wrong (the inner layer of [ChainedAead] didn't decrypt). */
class WrongSecretException : GeneralSecurityException("Wrong PIN or password")

/** AES-256-GCM with a key derived from the user's PIN or password; a random 12-byte nonce first. */
class SecretAead(key: ByteArray) : Aead {
    private val key = SecretKeySpec(key.copyOf(), "AES")

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        associatedData?.let(cipher::updateAAD)
        return nonce + cipher.doFinal(plaintext)
    }

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?): ByteArray {
        if (ciphertext.size < NONCE_BYTES + TAG_BITS / 8) throw WrongSecretException()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, ciphertext, 0, NONCE_BYTES))
        associatedData?.let(cipher::updateAAD)
        return try {
            cipher.doFinal(ciphertext, NONCE_BYTES, ciphertext.size - NONCE_BYTES)
        } catch (e: AEADBadTagException) {
            throw WrongSecretException()
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
    }
}

/** [inner] (the secret's key) wrapped in [outer] (the Keystore key). */
class ChainedAead(private val inner: Aead, private val outer: Aead) : Aead {
    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): ByteArray =
        outer.encrypt(inner.encrypt(plaintext, associatedData), associatedData)

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray?): ByteArray =
        inner.decrypt(outer.decrypt(ciphertext, associatedData), associatedData)
}

/**
 * PBKDF2-HMAC-SHA256 (RFC 8018), written out because the platform's `PBKDF2WithHmacSHA256` needs
 * API 26 and minSdk is 24. The same code on every Android version, so a vault made on Android 7
 * still opens after an upgrade.
 */
object Pbkdf2 {
    const val ITERATIONS = 210_000
    const val SALT_BYTES = 16
    private const val KEY_BYTES = 32

    fun newSalt(): ByteArray = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)

    fun deriveKey(secret: ByteArray, salt: ByteArray, iterations: Int, keyBytes: Int = KEY_BYTES): ByteArray {
        // SecretKeySpec rejects an empty key; the UI never allows an empty PIN or password.
        require(secret.isNotEmpty() && iterations > 0 && keyBytes > 0)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        val hashBytes = mac.macLength
        val out = ByteArray(keyBytes)
        var block = 1
        var offset = 0
        while (offset < keyBytes) {
            mac.update(salt)
            mac.update(byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            repeat(iterations - 1) {
                u = mac.doFinal(u)
                for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
            }
            val n = min(hashBytes, keyBytes - offset)
            t.copyInto(out, offset, 0, n)
            t.fill(0)
            offset += n
            block++
        }
        return out
    }
}

/**
 * Wrong PIN or password attempts: after [FREE_ATTEMPTS] the vault waits before the next try,
 * 30 s and doubling up to an hour. Kept in the vault folder; it slows casual guessing, not root.
 */
data class VaultAttempts(val failures: Int = 0, val lockedUntil: Long = 0) {
    fun waitMs(now: Long): Long = (lockedUntil - now).coerceAtLeast(0)

    fun failed(now: Long): VaultAttempts {
        val count = failures + 1
        val extra = count - FREE_ATTEMPTS
        val wait = if (extra <= 0) 0 else min(MAX_WAIT_MS, FIRST_WAIT_MS shl min(extra - 1, MAX_SHIFT))
        return VaultAttempts(count, if (wait > 0) now + wait else 0)
    }

    fun encode(): ByteArray = "$failures,$lockedUntil".toByteArray()

    companion object {
        const val FREE_ATTEMPTS = 5
        private const val FIRST_WAIT_MS = 30_000L
        private const val MAX_WAIT_MS = 60 * 60_000L
        private const val MAX_SHIFT = 10

        fun decode(bytes: ByteArray): VaultAttempts {
            val parts = bytes.decodeToString().trim().split(',')
            return VaultAttempts(parts.getOrNull(0)?.toIntOrNull() ?: 0, parts.getOrNull(1)?.toLongOrNull() ?: 0)
        }
    }
}

internal object Hex {
    private const val DIGITS = "0123456789abcdef"

    fun encode(bytes: ByteArray): String = buildString(bytes.size * 2) {
        bytes.forEach {
            append(DIGITS[(it.toInt() shr 4) and 0xF])
            append(DIGITS[it.toInt() and 0xF])
        }
    }

    fun decode(text: String): ByteArray {
        require(text.length % 2 == 0) { "Odd hex length" }
        return ByteArray(text.length / 2) { i ->
            val hi = Character.digit(text[2 * i], 16)
            val lo = Character.digit(text[2 * i + 1], 16)
            require(hi >= 0 && lo >= 0) { "Not hex" }
            ((hi shl 4) or lo).toByte()
        }
    }
}
