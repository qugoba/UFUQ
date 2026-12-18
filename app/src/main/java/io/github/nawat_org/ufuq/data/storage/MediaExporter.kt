package io.github.nawat_org.ufuq.data.storage

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A saved file; [folder] is where it went, relative to shared storage (`Download/Ufuq/` for exports). */
data class ExportedFile(val uri: String, val displayName: String, val sizeBytes: Long, val folder: String = MediaExporter.DEFAULT_FOLDER)

class ExportException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Copies a finished file to `Download/Ufuq` (§6D.2), or a file taken out of the vault back to the
 * folder it came from (§6H.8).
 */
@Singleton
class MediaExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    /** @throws ExportException if there is not enough space or the copy fails. */
    suspend fun export(file: File): ExportedFile = export(file.name, file.length()) { file.inputStream() }

    /**
     * Saves [sizeBytes] bytes read from [open] as [displayName] in [folder] (relative to shared
     * storage; `Download/Ufuq/` when null or unusable). The vault decrypts straight into it this way,
     * without a plaintext copy in between (§6H.8).
     *
     * @throws ExportException if there is not enough space or the copy fails.
     */
    suspend fun export(displayName: String, sizeBytes: Long, folder: String? = null, open: () -> InputStream): ExportedFile = withContext(Dispatchers.IO) {
        // The copy briefly needs the space twice.
        val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        if (free < sizeBytes + FREE_SPACE_MARGIN_BYTES) throw ExportException("Not enough free storage to save the file")

        val target = folder?.let(::normalizeFolder) ?: DEFAULT_FOLDER
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = collectionFor(target, mimeTypeOf(displayName))
            try {
                if (collection != null) return@withContext exportToMediaStore(collection, target, displayName, open)
            } catch (e: IllegalArgumentException) {
                // MediaStore refuses this folder for this type (the rules differ between versions).
            }
            exportToMediaStore(MediaStore.Downloads.EXTERNAL_CONTENT_URI, DEFAULT_FOLDER, displayName, open)
        } else {
            exportToPublicFolder(target, displayName, open)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun exportToMediaStore(collection: Uri, folder: String, name: String, open: () -> InputStream): ExportedFile {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeTypeOf(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw ExportException("Could not create the file")
        var size = 0L
        try {
            val output = resolver.openOutputStream(uri) ?: throw ExportException("Could not open the file")
            output.use { out -> open().use { size = it.copyTo(out, COPY_BUFFER_BYTES) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e as? ExportException ?: ExportException("Could not save the file", e)
        }
        // MediaStore may have renamed it to avoid a clash, e.g. "name (1).mp4".
        val savedName = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
        return ExportedFile(uri.toString(), savedName, size, folder)
    }

    private suspend fun exportToPublicFolder(relative: String, name: String, open: () -> InputStream): ExportedFile {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) throw ExportException("Storage permission is needed to save the file")

        @Suppress("DEPRECATION")
        val root = Environment.getExternalStorageDirectory()
        var folderPath = relative
        var folder = File(root, relative)
        if (!folder.isDirectory && !folder.mkdirs()) {
            folderPath = DEFAULT_FOLDER
            folder = File(root, DEFAULT_FOLDER)
            if (!folder.isDirectory && !folder.mkdirs()) throw ExportException("Could not create $DEFAULT_FOLDER")
        }
        val target = uniqueFile(folder, name)
        try {
            open().use { input -> target.outputStream().use { input.copyTo(it, COPY_BUFFER_BYTES) } }
        } catch (e: Exception) {
            target.delete()
            throw ExportException("Could not save the file to Downloads", e)
        }
        val scanned = withTimeoutOrNull(SCAN_TIMEOUT_MS) { scan(target) }
        return ExportedFile((scanned ?: Uri.fromFile(target)).toString(), target.name, target.length(), folderPath)
    }

    private suspend fun scan(file: File): Uri? = suspendCancellableCoroutine { continuation ->
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeTypeOf(file.name))) { _, uri ->
            if (continuation.isActive) continuation.resume(uri)
        }
    }

    companion object {
        const val FOLDER = "Ufuq"
        val DEFAULT_FOLDER = "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER/"
        private const val FREE_SPACE_MARGIN_BYTES = 16L * 1024 * 1024
        private const val COPY_BUFFER_BYTES = 256 * 1024
        private const val SCAN_TIMEOUT_MS = 10_000L

        // Android's table lacks some formats yt-dlp produces.
        private val EXTRA_MIME_TYPES = mapOf(
            "mkv" to "video/x-matroska",
            "webm" to "video/webm",
            "opus" to "audio/ogg",
            "m4a" to "audio/mp4",
        )

        fun mimeTypeOf(fileName: String): String {
            val extension = fileName.substringAfterLast('.', "").lowercase()
            return EXTRA_MIME_TYPES[extension]
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?: "application/octet-stream"
        }

        /**
         * "Movies/Trips/" from a stored folder such as "Movies/Trips" or "/Movies//Trips/"; null when
         * empty or when it tries to leave shared storage ("..").
         */
        fun normalizeFolder(folder: String): String? {
            val parts = folder.split('/').filter { it.isNotEmpty() && it != "." }
            if (parts.isEmpty() || parts.any { it == ".." || it.contains('\u0000') }) return null
            return parts.joinToString("/", postfix = "/")
        }

        /**
         * The MediaStore collection that accepts [mime] in [folder] (Android 10+), or null to fall
         * back to `Download/Ufuq/`. Each collection only allows its own top-level folders.
         */
        @RequiresApi(Build.VERSION_CODES.Q)
        private fun collectionFor(folder: String, mime: String): Uri? {
            val top = folder.substringBefore('/')
            val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
            return when {
                top == Environment.DIRECTORY_DOWNLOADS -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                mime.startsWith("video/") && top in VIDEO_FOLDERS -> MediaStore.Video.Media.getContentUri(volume)
                mime.startsWith("audio/") && top in AUDIO_FOLDERS -> MediaStore.Audio.Media.getContentUri(volume)
                mime.startsWith("image/") && top in IMAGE_FOLDERS -> MediaStore.Images.Media.getContentUri(volume)
                else -> null
            }
        }

        private val VIDEO_FOLDERS = setOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_PICTURES)
        private val IMAGE_FOLDERS = setOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES)
        private val AUDIO_FOLDERS = setOf(
            Environment.DIRECTORY_MUSIC,
            Environment.DIRECTORY_PODCASTS,
            Environment.DIRECTORY_RINGTONES,
            Environment.DIRECTORY_ALARMS,
            Environment.DIRECTORY_NOTIFICATIONS,
            "Audiobooks",
            "Recordings",
        )

        /** "name.mp4", then "name (1).mp4", "name (2).mp4"… */
        fun uniqueFile(folder: File, name: String): File {
            val base = name.substringBeforeLast('.')
            val extension = name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
            var candidate = File(folder, name)
            var number = 1
            while (candidate.exists()) candidate = File(folder, "$base (${number++})$extension")
            return candidate
        }
    }
}
