package io.github.nawat_org.ufuq.data.vault

import java.io.File
import java.io.InputStream
import java.io.IOException
import java.nio.channels.SeekableByteChannel
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A file in the vault. Everything here lives only in the encrypted index (SPEC §6H.2). */
data class VaultItem(
    val id: String,
    val title: String,
    val mimeType: String,
    /** The original extension, used for the file name on export. */
    val extension: String,
    /** Plaintext size: Media3 reads against this, not the encrypted file's length (§6H.7). */
    val sizeBytes: Long,
    val durationMs: Long?,
    val isAudio: Boolean,
    val addedAt: Long,
    val hasThumbnail: Boolean,
)

/** What is known about a file before it goes into the vault. */
class VaultFileInfo(
    val title: String,
    val mimeType: String,
    val extension: String,
    val durationMs: Long?,
    val isAudio: Boolean,
    val thumbnailJpeg: ByteArray?,
)

/**
 * The vault's files (SPEC §6H.2), all inside [root] (`filesDir/vault/`, internal storage only):
 * `key` (the Tink keyset, encrypted by the Keystore key), `index` (titles, sizes, types), and
 * `files/<uuid>` and `thumbs/<uuid>`, with random names and no extensions. No Android APIs here,
 * so it is unit-tested on the JVM.
 */
class VaultStore(private val rootProvider: () -> File) {
    val root: File get() = rootProvider()
    val keysetFile: File get() = File(root, "key")
    private val indexFile: File get() = File(root, "index")
    private val filesDir: File get() = File(root, "files")
    private val thumbsDir: File get() = File(root, "thumbs")

    fun exists(): Boolean = keysetFile.isFile

    fun file(id: String) = File(filesDir, requireSafeId(id))
    private fun thumbnail(id: String) = File(thumbsDir, requireSafeId(id))

    fun readIndex(cipher: VaultCipher): List<VaultItem> =
        if (indexFile.isFile) VaultIndexCodec.decode(cipher.decryptBytes(indexFile, VaultCipher.INDEX_DATA)) else emptyList()

    fun writeIndex(cipher: VaultCipher, items: List<VaultItem>) {
        cipher.encryptBytes(VaultIndexCodec.encode(items), indexFile, VaultCipher.INDEX_DATA)
    }

    /**
     * Encrypts [input] as a new vault file and checks it (§6H.6). The caller adds the returned item
     * to the index. Nothing is left behind if it fails.
     *
     * @throws IOException if writing or the check fails.
     */
    fun add(cipher: VaultCipher, input: InputStream, info: VaultFileInfo, now: Long = System.currentTimeMillis()): VaultItem {
        val id = UUID.randomUUID().toString()
        val target = file(id)
        try {
            val size = cipher.encrypt(input, target, VaultCipher.fileData(id))
            if (!cipher.verify(target, VaultCipher.fileData(id), size)) throw IOException("The encrypted file did not verify")
            val hasThumbnail = info.thumbnailJpeg?.let { jpeg ->
                runCatching { cipher.encryptBytes(jpeg, thumbnail(id), VaultCipher.thumbnailData(id)) }.isSuccess
            } ?: false
            return VaultItem(id, info.title, info.mimeType, info.extension, size, info.durationMs, info.isAudio, now, hasThumbnail)
        } catch (e: Exception) {
            delete(id)
            throw e as? IOException ?: IOException("Could not encrypt the file", e)
        }
    }

    fun openChannel(cipher: VaultCipher, id: String): SeekableByteChannel = cipher.openChannel(file(id), VaultCipher.fileData(id))

    fun openStream(cipher: VaultCipher, id: String): InputStream = cipher.openStream(file(id), VaultCipher.fileData(id))

    fun readThumbnail(cipher: VaultCipher, id: String): ByteArray? = thumbnail(id).takeIf { it.isFile }?.let {
        runCatching { cipher.decryptBytes(it, VaultCipher.thumbnailData(id)) }.getOrNull()
    }

    fun delete(id: String) {
        file(id).delete()
        thumbnail(id).delete()
    }

    /** Deletes files that aren't in the index: left by a crash during encryption, or half-written. */
    fun deleteOrphans(index: List<VaultItem>): Int {
        val known = index.mapTo(HashSet()) { it.id }
        return listOf(filesDir, thumbsDir).sumOf { dir ->
            dir.listFiles().orEmpty().count { it.name !in known && it.delete() }
        }
    }

    /** Removes the whole vault: the key file, the index and every encrypted file. */
    fun deleteAll() {
        root.deleteRecursively()
    }

    private companion object {
        val SAFE_ID = Regex("[A-Za-z0-9-]{1,64}")

        fun requireSafeId(id: String): String {
            require(SAFE_ID.matches(id)) { "Invalid vault id" }
            return id
        }
    }
}

/** The index as JSON (it is encrypted as a whole before it is written). */
object VaultIndexCodec {
    private const val VERSION = 1

    fun encode(items: List<VaultItem>): ByteArray = JsonObject(
        mapOf(
            "version" to JsonPrimitive(VERSION),
            "items" to JsonArray(
                items.map { item ->
                    JsonObject(
                        buildMap {
                            put("id", JsonPrimitive(item.id))
                            put("title", JsonPrimitive(item.title))
                            put("mime", JsonPrimitive(item.mimeType))
                            put("ext", JsonPrimitive(item.extension))
                            put("size", JsonPrimitive(item.sizeBytes))
                            item.durationMs?.let { put("durationMs", JsonPrimitive(it)) }
                            put("audio", JsonPrimitive(item.isAudio))
                            put("added", JsonPrimitive(item.addedAt))
                            put("thumb", JsonPrimitive(item.hasThumbnail))
                        },
                    )
                },
            ),
        ),
    ).toString().toByteArray()

    fun decode(bytes: ByteArray): List<VaultItem> {
        val root = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        return root["items"]?.jsonArray.orEmpty().mapNotNull { element ->
            val o = element.jsonObject
            fun string(key: String) = o[key]?.jsonPrimitive?.content
            fun long(key: String) = o[key]?.jsonPrimitive?.longOrNull
            VaultItem(
                id = string("id") ?: return@mapNotNull null,
                title = string("title").orEmpty(),
                mimeType = string("mime") ?: "application/octet-stream",
                extension = string("ext").orEmpty(),
                sizeBytes = long("size") ?: 0,
                durationMs = long("durationMs"),
                isAudio = o["audio"]?.jsonPrimitive?.booleanOrNull ?: false,
                addedAt = long("added") ?: 0,
                hasThumbnail = o["thumb"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }
    }
}
