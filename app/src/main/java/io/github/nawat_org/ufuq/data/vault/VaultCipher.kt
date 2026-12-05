package io.github.nawat_org.ufuq.data.vault

import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/**
 * The vault's content encryption (SPEC §6H.3): Tink `StreamingAead` with `AES256_GCM_HKDF_1MB`, so
 * large videos stream and seek. Each file is bound to its id and purpose through the associated
 * data, so encrypted files can't be swapped or renamed into each other.
 */
class VaultCipher(private val aead: StreamingAead) {

    /** Encrypts [input] into [target] (written to a temporary file first). Returns the plaintext size. */
    fun encrypt(input: InputStream, target: File, associatedData: ByteArray): Long {
        target.parentFile?.mkdirs()
        val partial = File(target.path + PARTIAL_SUFFIX)
        var size = 0L
        try {
            partial.outputStream().use { file ->
                aead.newEncryptingStream(file, associatedData).use { out ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        size += read
                    }
                }
            }
            // On Android a rename replaces the old file at once; elsewhere (JVM tests on Windows) it can't.
            if (!partial.renameTo(target) && !(target.delete() && partial.renameTo(target))) {
                throw java.io.IOException("Could not move the encrypted file into place")
            }
        } finally {
            partial.delete()
        }
        return size
    }

    fun encryptBytes(bytes: ByteArray, target: File, associatedData: ByteArray) {
        encrypt(bytes.inputStream(), target, associatedData)
    }

    fun decryptBytes(source: File, associatedData: ByteArray): ByteArray =
        openStream(source, associatedData).use { it.readBytes() }

    fun openStream(source: File, associatedData: ByteArray): InputStream =
        aead.newDecryptingStream(source.inputStream(), associatedData)

    /**
     * A decrypting channel that can seek; its size is the plaintext size. Tink's keyset channel
     * picks the key on the first read and can't tell its size before, so one byte is read here.
     */
    fun openChannel(source: File, associatedData: ByteArray): SeekableByteChannel {
        // FileInputStream's channel, not FileChannel.open(Path), which needs API 26.
        val channel = aead.newSeekableDecryptingChannel(source.inputStream().channel, associatedData)
        try {
            channel.read(ByteBuffer.allocate(1))
            channel.position(0)
        } catch (e: Exception) {
            channel.close()
            throw e
        }
        return channel
    }

    /**
     * Checks a newly written file (§6H.6) without decrypting all of it: the plaintext size must
     * match, and the first and last segments must decrypt (each segment is authenticated).
     */
    fun verify(source: File, associatedData: ByteArray, expectedSize: Long): Boolean = try {
        openChannel(source, associatedData).use { channel ->
            if (channel.size() != expectedSize) return false
            if (expectedSize == 0L) return true
            val buffer = ByteBuffer.allocate(1)
            if (channel.read(buffer) != 1) return false
            buffer.clear()
            channel.position(expectedSize - 1)
            channel.read(buffer) == 1
        }
    } catch (e: java.io.IOException) {
        false
    } catch (e: java.security.GeneralSecurityException) {
        false
    }

    companion object {
        const val PARTIAL_SUFFIX = ".partial"
        private const val COPY_BUFFER_BYTES = 256 * 1024

        init {
            StreamingAeadConfig.register()
        }

        fun newKeyset(): KeysetHandle = KeysetHandle.generateNew(PredefinedStreamingAeadParameters.AES256_GCM_HKDF_1MB, RegistryConfiguration.get())

        fun from(keyset: KeysetHandle) = VaultCipher(keyset.getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java))

        fun fileData(id: String) = "ufuq-vault:file:$id".toByteArray()
        fun thumbnailData(id: String) = "ufuq-vault:thumb:$id".toByteArray()
        val INDEX_DATA = "ufuq-vault:index".toByteArray()
        val KEYSET_DATA = "ufuq-vault:keyset".toByteArray()
    }
}
