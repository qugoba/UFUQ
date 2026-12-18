package io.github.nawat_org.ufuq.data.vault

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.graphics.scale
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskDao
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskEntity
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.local.db.transition
import io.github.nawat_org.ufuq.data.storage.ExportedFile
import io.github.nawat_org.ufuq.data.storage.MediaExporter
import io.github.nawat_org.ufuq.data.storage.TaskWorkspace
import io.github.nawat_org.ufuq.di.VaultWorkspace
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask
import io.github.nawat_org.ufuq.worker.NotificationHelper
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The result of moving a file into the vault (§6H.6). */
sealed interface MoveInResult {
    /** In the vault, and the original is deleted. */
    data object Done : MoveInResult

    /** In the vault; Android must ask the user before the original can be deleted (API 30+). */
    class NeedsDeletePermission(val request: IntentSender) : MoveInResult

    /** In the vault, but the original couldn't be deleted. */
    data object OriginalKept : MoveInResult

    data object Locked : MoveInResult
    data object Failed : MoveInResult
}

/**
 * Puts files into the vault and takes them out (SPEC §6H.5, .6, .8): finished vault downloads,
 * files moved in from History or the file picker, "Take out" back to where a file came from, and
 * copies to `Download/Ufuq`.
 */
@Singleton
class VaultSaver @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val vault: VaultManager,
    private val dao: DownloadTaskDao,
    @param:VaultWorkspace private val workspace: TaskWorkspace,
    private val exporter: MediaExporter,
    private val notifications: NotificationHelper,
    private val settings: SettingsStore,
) {
    private val pending = Mutex()

    /**
     * Called by the worker when a vault task's file is ready in `vault-tmp/<taskId>`. The task waits
     * as `PENDING_VAULT_ENCRYPTION` and is encrypted now if the vault is unlocked, or at the next
     * unlock otherwise.
     */
    suspend fun onDownloaded(taskId: String) {
        if (!dao.transition(taskId, DownloadStatus.RUNNABLE, DownloadStatus.PENDING_VAULT_ENCRYPTION)) return
        if (vault.state.value == VaultState.UNLOCKED && encrypt(taskId)) return
        notifications.showNeedsVaultUnlock(taskId)
    }

    /** Encrypts every waiting vault download (§6H.5). Call right after unlocking. */
    suspend fun finishPending() = pending.withLock {
        dao.withStatus(listOf(DownloadStatus.PENDING_VAULT_ENCRYPTION.name)).forEach { encrypt(it.id) }
    }

    /** Returns true once the file is in the vault and its plaintext and Room row are gone. */
    private suspend fun encrypt(taskId: String): Boolean = withContext(Dispatchers.IO) {
        if (!dao.transition(taskId, listOf(DownloadStatus.PENDING_VAULT_ENCRYPTION), DownloadStatus.ENCRYPTING)) return@withContext false
        val file = workspace.finishedFile(taskId)
        if (file == null) {
            dao.transition(taskId, listOf(DownloadStatus.ENCRYPTING), DownloadStatus.FAILED, error = "The downloaded file is missing")
            return@withContext false
        }
        val title = workspace.titleFile(taskId).takeIf { it.isFile }?.readText().orEmpty()
        // Taken out later, it becomes an ordinary download: Download/Ufuq and a History entry.
        val origin = VaultOrigin(folder = null, fileName = file.name, history = dao.get(taskId)?.let { row ->
            VaultHistoryEntry(row.url, title, thumbnailUrl = null, row.formatSelector, row.audioFormat, row.createdAt, row.sponsorBlock)
        })
        try {
            val info = describe(title, MediaExporter.mimeTypeOf(file.name), file.extension, origin) { it.setDataSource(file.absolutePath) }
            file.inputStream().use { vault.add(it, info) }
            // Verified inside add(); only now may the plaintext go (§6H.5).
            workspace.delete(taskId)
            dao.delete(taskId)
            notifications.cancel(taskId)
            notifications.showSavedToVault(taskId)
            true
        } catch (e: VaultLockedException) {
            dao.transition(taskId, listOf(DownloadStatus.ENCRYPTING), DownloadStatus.PENDING_VAULT_ENCRYPTION)
            false
        } catch (e: IOException) {
            // Only the type: messages can hold the file path, and vault file names hold the title (rule 10).
            Log.w(TAG, "Could not encrypt a vault download: ${e.javaClass.simpleName}")
            // The plaintext stays in vault-tmp, so Retry can try again (it re-saves the finished file).
            // A generic error, so the vault row stays generic (§6H.5).
            dao.transition(taskId, listOf(DownloadStatus.ENCRYPTING), DownloadStatus.FAILED, error = ENCRYPTION_FAILED)
            notifications.showFailed(taskId, "", ENCRYPTION_FAILED, secret = true)
            false
        }
    }

    /**
     * Moves a file into the vault (§6H.6): encrypts and checks it, then deletes the original. [uri]
     * is a `MediaStore` item the app saved, or a document from the system file picker. Its folder,
     * name and [history] entry are kept in the index for "Take out" (§6H.8).
     */
    suspend fun moveIn(uri: Uri, title: String?, history: DownloadTask? = null): MoveInResult = withContext(Dispatchers.IO) {
        if (vault.state.value != VaultState.UNLOCKED) return@withContext MoveInResult.Locked
        val resolver = context.contentResolver
        val displayName = displayName(resolver, uri)
        val extension = displayName?.substringAfterLast('.', "")?.takeIf { it != displayName }.orEmpty()
        val mime = resolver.getType(uri) ?: MediaExporter.mimeTypeOf(displayName.orEmpty())
        val name = title?.takeIf { it.isNotBlank() } ?: displayName?.substringBeforeLast('.').orEmpty()
        val origin = VaultOrigin(
            folder = originalFolder(resolver, uri),
            fileName = displayName,
            history = history?.let {
                VaultHistoryEntry(it.url, it.title, it.thumbnailUrl, it.formatSelector, it.audioFormat?.name, it.createdAt, it.sponsorBlock)
            },
        )
        try {
            val info = describe(name, mime, extension, origin) { it.setDataSource(context, uri) }
            val input = resolver.openInputStream(uri) ?: return@withContext MoveInResult.Failed
            input.use { vault.add(it, info) }
        } catch (e: VaultLockedException) {
            return@withContext MoveInResult.Locked
        } catch (e: Exception) {
            Log.w(TAG, "Could not move a file into the vault: ${e.javaClass.simpleName}")
            return@withContext MoveInResult.Failed
        }
        deleteOriginal(resolver, uri)
    }

    private fun deleteOriginal(resolver: ContentResolver, uri: Uri): MoveInResult = try {
        val deleted = if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.deleteDocument(resolver, uri)
        } else {
            resolver.delete(uri, null, null) > 0
        }
        if (deleted) MoveInResult.Done else MoveInResult.OriginalKept
    } catch (e: SecurityException) {
        // Not the app's own file (e.g. after a reinstall): Android asks the user (API 30+).
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uri.authority == MediaStore.AUTHORITY ->
                MoveInResult.NeedsDeletePermission(MediaStore.createDeleteRequest(resolver, listOf(uri)).intentSender)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException ->
                MoveInResult.NeedsDeletePermission(e.userAction.actionIntent.intentSender)
            else -> MoveInResult.OriginalKept
        }
    } catch (e: Exception) {
        MoveInResult.OriginalKept
    }

    /**
     * Decrypts a copy to `Download/Ufuq` (§6H.8), streaming, with no plaintext file in between. The
     * file stays in the vault.
     *
     * @throws IOException if the vault is locked, or saving fails.
     */
    suspend fun export(item: VaultItem): ExportedFile =
        exporter.export(exportName(item), item.sizeBytes) { vault.openStream(item.id) }

    /**
     * "Take out" (§6H.8): puts the file back where it came from, under its old name, then removes it
     * from the vault and brings its History entry back (if History is on), as if it had never been
     * in. Files with no known folder go to `Download/Ufuq`.
     *
     * @throws IOException if the vault is locked, or saving fails (the file then stays in the vault).
     */
    suspend fun takeOut(item: VaultItem): ExportedFile {
        val origin = item.origin
        val name = origin?.fileName?.let(::safeName)?.takeIf { it.isNotEmpty() } ?: exportName(item)
        val saved = exporter.export(name, item.sizeBytes, origin?.folder) { vault.openStream(item.id) }
        vault.remove(item.id)
        origin?.history?.let { restoreHistory(it, item, saved) }
        return saved
    }

    private suspend fun restoreHistory(entry: VaultHistoryEntry, item: VaultItem, saved: ExportedFile) = withContext(Dispatchers.IO) {
        if (!settings.historyEnabled.first()) return@withContext
        val now = System.currentTimeMillis()
        dao.insert(
            DownloadTaskEntity(
                id = UUID.randomUUID().toString(),
                url = entry.url,
                title = entry.title.ifBlank { item.title },
                thumbnailUrl = entry.thumbnailUrl,
                formatSelector = entry.formatSelector,
                audioFormat = entry.audioFormat,
                status = DownloadStatus.COMPLETED.name,
                createdAt = entry.createdAt.takeIf { it > 0 } ?: now,
                updatedAt = now,
                outputUri = saved.uri,
                fileName = saved.displayName,
                sizeBytes = saved.sizeBytes,
                sponsorBlock = entry.sponsorBlock,
            ),
        )
    }

    /**
     * The shared-storage folder of [uri], such as `DCIM/Camera/`, or null when it can't be told.
     * MediaStore knows it for its own items (and for picker documents it can map, API 29+); the
     * file picker's storage documents carry it in their id ("primary:Movies/clip.mp4").
     */
    private fun originalFolder(resolver: ContentResolver, uri: Uri): String? = runCatching {
        val isDocument = DocumentsContract.isDocumentUri(context, uri)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val media = when {
                !isDocument -> uri.takeIf { it.authority == MediaStore.AUTHORITY }
                else -> runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
            }
            media?.let { queryString(resolver, it, MediaStore.MediaColumns.RELATIVE_PATH) }?.let { return@runCatching it }
        } else if (!isDocument && uri.authority == MediaStore.AUTHORITY) {
            @Suppress("DEPRECATION")
            val path = queryString(resolver, uri, MediaStore.MediaColumns.DATA)
            folderOfPath(path)?.let { return@runCatching it }
        }
        if (!isDocument) return@runCatching null
        val id = DocumentsContract.getDocumentId(uri)
        when (uri.authority) {
            EXTERNAL_STORAGE_DOCUMENTS -> id.takeIf { it.startsWith("primary:") }?.substringAfter(':')?.let(::parentFolder)
            DOWNLOAD_DOCUMENTS -> folderOfPath(id.takeIf { it.startsWith("raw:") }?.substringAfter(':')) ?: "${Environment.DIRECTORY_DOWNLOADS}/"
            else -> null
        }
    }.getOrNull()?.let(MediaExporter::normalizeFolder)

    /** "Movies/Trips/" for "/storage/emulated/0/Movies/Trips/clip.mp4" on the primary storage. */
    private fun folderOfPath(path: String?): String? {
        @Suppress("DEPRECATION")
        val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
        return path?.takeIf { it.startsWith(root) }?.removePrefix(root)?.let(::parentFolder)
    }

    private fun parentFolder(relativeFile: String): String? = relativeFile.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }

    private fun queryString(resolver: ContentResolver, uri: Uri, column: String): String? =
        resolver.query(uri, arrayOf(column), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** Duration, kind and a small JPEG thumbnail, read while the plaintext is still at hand. */
    private fun describe(
        title: String,
        mime: String,
        extension: String,
        origin: VaultOrigin?,
        setSource: (MediaMetadataRetriever) -> Unit,
    ): VaultFileInfo {
        var duration: Long? = null
        var hasVideo = mime.startsWith("video/")
        var thumbnail: ByteArray? = null
        val retriever = MediaMetadataRetriever()
        try {
            setSource(retriever)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)?.let { hasVideo = it == "yes" }
            val picture = retriever.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                ?: if (hasVideo) retriever.getFrameAtTime(FRAME_TIME_US) else null
            thumbnail = picture?.let(::toJpeg)
        } catch (e: Exception) {
            // Unknown or broken metadata: the file still goes in, without a thumbnail.
        } finally {
            runCatching { retriever.release() }
        }
        val isAudio = !hasVideo && (mime.startsWith("audio/") || extension.lowercase() in AUDIO_EXTENSIONS)
        return VaultFileInfo(title, mime, extension, duration, isAudio, thumbnail, origin)
    }

    private fun toJpeg(bitmap: Bitmap): ByteArray {
        val scaled = if (bitmap.width > THUMBNAIL_WIDTH) {
            bitmap.scale(THUMBNAIL_WIDTH, (bitmap.height * THUMBNAIL_WIDTH / bitmap.width).coerceAtLeast(1))
        } else {
            bitmap
        }
        return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }.toByteArray()
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    companion object {
        private const val TAG = "UfuqVault"
        private const val ENCRYPTION_FAILED = "Could not encrypt the file into the vault"
        private const val THUMBNAIL_WIDTH = 480
        private const val JPEG_QUALITY = 80
        private const val FRAME_TIME_US = 2_000_000L
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "opus", "ogg", "flac", "wav", "aac")
        private val UNSAFE_NAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
        private const val EXTERNAL_STORAGE_DOCUMENTS = "com.android.externalstorage.documents"
        private const val DOWNLOAD_DOCUMENTS = "com.android.providers.downloads.documents"

        /** "Title.mp4", without characters file systems reject; "Ufuq" when there is no title. */
        fun exportName(item: VaultItem): String {
            val base = safeName(item.title).take(MAX_NAME_LENGTH).ifEmpty { "Ufuq" }
            return if (item.extension.isEmpty()) base else "$base.${item.extension}"
        }

        /** [name] without characters file systems reject (and so without any folder part). */
        fun safeName(name: String): String = name.replace(UNSAFE_NAME_CHARS, "_").trim()

        private const val MAX_NAME_LENGTH = 120
    }
}

/** Pending vault work at app start (§6H.5): encryption cut off by a dead process starts over. */
internal suspend fun DownloadTaskDao.resetInterruptedEncryption() =
    transitionAll(DownloadStatus.ENCRYPTING.name, DownloadStatus.PENDING_VAULT_ENCRYPTION.name, System.currentTimeMillis())
