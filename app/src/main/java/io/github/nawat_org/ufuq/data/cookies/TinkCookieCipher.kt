package io.github.nawat_org.ufuq.data.cookies

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.integration.android.AndroidKeystore
import java.io.File

/**
 * AES-256-GCM for the cookie store (SPEC §6F.2). The Tink keyset sits next to the store, encrypted
 * by an Android Keystore key. Unlike the vault's key, this one needs no unlock: downloads use cookies
 * in the background. It keeps the cookies unreadable outside the app, e.g. in a copied data folder.
 */
class TinkCookieCipher(
    private val keysetFile: () -> File,
    private val keyEncryption: () -> Aead = ::keystoreAead,
) : CookieCipher {

    private val aead: Aead by lazy { loadOrCreate() }

    override fun encrypt(plaintext: ByteArray): ByteArray = aead.encrypt(plaintext, STORE_DATA)

    override fun decrypt(ciphertext: ByteArray): ByteArray = aead.decrypt(ciphertext, STORE_DATA)

    private fun loadOrCreate(): Aead {
        AeadConfig.register()
        val file = keysetFile()
        val keyset = if (file.isFile) {
            try {
                TinkProtoKeysetFormat.parseEncryptedKeyset(file.readBytes(), keyEncryption(), KEYSET_DATA, RegistryConfiguration.get())
            } catch (e: Exception) {
                // The Keystore key is gone (e.g. restored on another phone): start over without cookies.
                null
            }
        } else {
            null
        } ?: KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM).also { handle ->
            file.parentFile?.mkdirs()
            file.writeBytes(TinkProtoKeysetFormat.serializeEncryptedKeyset(handle, keyEncryption(), KEYSET_DATA, RegistryConfiguration.get()))
        }
        return keyset.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    companion object {
        private const val ALIAS = "ufuq_cookie_key"
        private val KEYSET_DATA = "ufuq-cookies:keyset".encodeToByteArray()
        private val STORE_DATA = "ufuq-cookies:store".encodeToByteArray()

        private fun keystoreAead(): Aead {
            if (!AndroidKeystore.hasKey(ALIAS)) AndroidKeystore.generateNewAes256GcmKey(ALIAS)
            return AndroidKeystore.getAead(ALIAS)
        }
    }
}
