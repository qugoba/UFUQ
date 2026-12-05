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
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.graphics.scale
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nawat_org.ufuq.data.local.db.DownloadTaskDao
import io.github.nawat_org.ufuq.data.local.db.transition
import io.github.nawat_org.ufuq.data.storage.ExportedFile
import io.github.nawat_org.ufuq.data.storage.MediaExporter
import io.github.nawat_org.ufuq.data.storage.TaskWorkspace
import io.github.nawat_org.ufuq.di.VaultWorkspace
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.worker.NotificationHelper
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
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
 * files moved in from History or the file picker, and exports to `Download/Ufuq`.
 */
@Singleton
class VaultSaver @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val vault: VaultManager,
    private val dao: DownloadTaskDao,
    @param:VaultWorkspace private val workspace: TaskWorkspace,
    private val exporter: MediaExporter,
    private val notifications: NotificationHelper,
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
        try {
            val info = describe(title, MediaExporter.mimeTypeOf(file.name), file.extension) { it.setDataSource(file.absolutePath) }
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
     * is a `MediaStore` item the app saved, or a document from the system file picker.
     */
    suspend fun moveIn(uri: Uri, title: String?): MoveInResult = withContext(Dispatchers.IO) {
        if (vault.state.value != VaultState.UNLOCKED) return@withContext MoveInResult.Locked
        val resolver = context.contentResolver
        val displayName = displayName(resolver, uri)
        val extension = displayName?.substringAfterLast('.', "")?.takeIf { it != displayName }.orEmpty()
        val mime = resolver.getType(uri) ?: MediaExporter.mimeTypeOf(displayName.orEmpty())
        val name = title?.takeIf { it.isNotBlank() } ?: displayName?.substringBeforeLast('.').orEmpty()
        try {
            val info = describe(name, mime, extension) { it.setDataSource(context, uri) }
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
     * Decrypts a copy to `Download/Ufuq` (§6H.8), streaming, with no plaintext file in between.
     *
     * @throws IOException if the vault is locked, or saving fails.
     */
    suspend fun export(item: VaultItem, removeAfter: Boolean): ExportedFile {
        val name = exportName(item)
        val exported = exporter.export(name, item.sizeBytes) { vault.openStream(item.id) }
        if (removeAfter) vault.remove(item.id)
        return exported
    }

    /** Duration, kind and a small JPEG thumbnail, read while the plaintext is still at hand. */
    private fun describe(title: String, mime: String, extension: String, setSource: (MediaMetadataRetriever) -> Unit): VaultFileInfo {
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
        return VaultFileInfo(title, mime, extension, duration, isAudio, thumbnail)
    }

    private fun toJpeg(bitmap: Bitmap): ByteArray {
        val scaled = if (bitmap.width > THUMBNAIL_WIDTH) {
            bitmap.scale(THUMBNAIL_WIDTH, bitmap.height * THUMBNAIL_WIDTH / bitmap.width)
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

        /** "Title.mp4", without characters file systems reject; "Ufuq" when there is no title. */
        fun exportName(item: VaultItem): String {
            val base = item.title.replace(UNSAFE_NAME_CHARS, "_").trim().take(MAX_NAME_LENGTH).ifEmpty { "Ufuq" }
            return if (item.extension.isEmpty()) base else "$base.${item.extension}"
        }

        private const val MAX_NAME_LENGTH = 120
    }
}

/** Pending vault work at app start (§6H.5): encryption cut off by a dead process starts over. */
internal suspend fun DownloadTaskDao.resetInterruptedEncryption() =
    transitionAll(DownloadStatus.ENCRYPTING.name, DownloadStatus.PENDING_VAULT_ENCRYPTION.name, System.currentTimeMillis())
