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

/** A file saved to `Download/Ufuq`. */
data class ExportedFile(val uri: String, val displayName: String, val sizeBytes: Long)

class ExportException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Copies a finished file to `Download/Ufuq` (§6D.2). */
@Singleton
class MediaExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    /** @throws ExportException if there is not enough space or the copy fails. */
    suspend fun export(file: File): ExportedFile = export(file.name, file.length()) { file.inputStream() }

    /**
     * Saves [sizeBytes] bytes read from [open] as [displayName]: the vault's export decrypts straight
     * into Downloads this way, without a plaintext copy in between (§6H.8).
     *
     * @throws ExportException if there is not enough space or the copy fails.
     */
    suspend fun export(displayName: String, sizeBytes: Long, open: () -> InputStream): ExportedFile = withContext(Dispatchers.IO) {
        // The copy briefly needs the space twice.
        val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        if (free < sizeBytes + FREE_SPACE_MARGIN_BYTES) throw ExportException("Not enough free storage to save the file")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) exportToMediaStore(displayName, open) else exportToPublicFolder(displayName, open)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun exportToMediaStore(name: String, open: () -> InputStream): ExportedFile {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mimeTypeOf(name))
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw ExportException("Could not create the file in Downloads")
        var size = 0L
        try {
            val output = resolver.openOutputStream(uri) ?: throw ExportException("Could not open the file in Downloads")
            output.use { out -> open().use { size = it.copyTo(out, COPY_BUFFER_BYTES) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e as? ExportException ?: ExportException("Could not save the file to Downloads", e)
        }
        // MediaStore may have renamed it to avoid a clash, e.g. "name (1).mp4".
        val savedName = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
        return ExportedFile(uri.toString(), savedName, size)
    }

    private suspend fun exportToPublicFolder(name: String, open: () -> InputStream): ExportedFile {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) throw ExportException("Storage permission is needed to save to Downloads")

        @Suppress("DEPRECATION")
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
        if (!folder.isDirectory && !folder.mkdirs()) throw ExportException("Could not create Download/$FOLDER")
        val target = uniqueFile(folder, name)
        try {
            open().use { input -> target.outputStream().use { input.copyTo(it, COPY_BUFFER_BYTES) } }
        } catch (e: Exception) {
            target.delete()
            throw ExportException("Could not save the file to Downloads", e)
        }
        val scanned = withTimeoutOrNull(SCAN_TIMEOUT_MS) { scan(target) }
        return ExportedFile((scanned ?: Uri.fromFile(target)).toString(), target.name, target.length())
    }

    private suspend fun scan(file: File): Uri? = suspendCancellableCoroutine { continuation ->
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeTypeOf(file.name))) { _, uri ->
            if (continuation.isActive) continuation.resume(uri)
        }
    }

    companion object {
        const val FOLDER = "Ufuq"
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
