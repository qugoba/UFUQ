package io.github.nawat_org.ufuq.data.vault

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import com.google.crypto.tink.Aead
import com.google.crypto.tink.integration.android.AndroidKeystore
import java.security.GeneralSecurityException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Android Keystore key that encrypts the vault's Tink keyset (SPEC §6H.3–4).
 *
 * Time-bound mode: the key works for [AUTH_VALIDITY_SECONDS] after the user unlocks with a strong
 * biometric or the device PIN/pattern, so unlocking is a plain `BiometricPrompt` followed at once
 * by [aead]. Created with our own spec, not Tink's helpers, which make keys without
 * authentication. Adding a fingerprint doesn't invalidate it; removing the screen lock does.
 */
@Singleton
class VaultKeyStore @Inject constructor() {

    fun hasKey(): Boolean = try {
        AndroidKeystore.hasKey(ALIAS)
    } catch (e: GeneralSecurityException) {
        false
    }

    /** Creates the key if it is missing. StrongBox is used when the phone has it. */
    fun createKeyIfMissing() {
        if (hasKey()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                AndroidKeystore.generateNewKeyWithSpec(spec(strongBox = true))
                return
            } catch (e: Exception) {
                // StrongBoxUnavailableException (a ProviderException) or a GeneralSecurityException:
                // fall back to the normal hardware keystore.
                runCatching { AndroidKeystore.deleteKey(ALIAS) }
            }
        }
        AndroidKeystore.generateNewKeyWithSpec(spec(strongBox = false))
    }

    /** Usable only within [AUTH_VALIDITY_SECONDS] of the user authenticating. */
    fun aead(): Aead = AndroidKeystore.getAead(ALIAS)

    fun deleteKey() {
        runCatching { AndroidKeystore.deleteKey(ALIAS) }
    }

    private fun spec(strongBox: Boolean): KeyGenParameterSpec =
        KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(KEY_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(false)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(
                        AUTH_VALIDITY_SECONDS,
                        KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    setUserAuthenticationValidityDurationSeconds(AUTH_VALIDITY_SECONDS)
                }
                if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setIsStrongBoxBacked(true)
            }
            .build()

    companion object {
        private const val ALIAS = "ufuq_vault_key"
        private const val KEY_BITS = 256
        const val AUTH_VALIDITY_SECONDS = 30

        /** The key is gone for good (e.g. the screen lock was removed): vault files can't be decrypted. */
        fun isKeyLost(e: Throwable): Boolean = e.causes().any { it is KeyPermanentlyInvalidatedException }

        /** The user hasn't authenticated recently enough. */
        fun needsAuthentication(e: Throwable): Boolean = e.causes().any { it is UserNotAuthenticatedException }

        private fun Throwable.causes(): Sequence<Throwable> = generateSequence(this) { it.cause }
    }
}
