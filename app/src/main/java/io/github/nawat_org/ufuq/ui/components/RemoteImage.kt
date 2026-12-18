package io.github.nawat_org.ufuq.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shows a thumbnail from the web. A small loader instead of an image library (zero bloat): http(s)
 * only, 15 s timeouts, at most 3 MB per image, decoded at most 640 px wide, 8 MB memory cache.
 * Shows an empty surface while loading or when loading fails.
 */
@Composable
fun RemoteImage(url: String?, contentDescription: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = url?.let(ThumbnailCache::get), url) {
        if (value == null && url != null) value = ThumbnailCache.load(url)
    }
    // A cached image shows at once; one that arrives later fades in over the placeholder.
    Crossfade(targetState = bitmap, animationSpec = tween(180), modifier = modifier, label = "thumbnail") { image ->
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest))
        }
    }
}

/** Drops cached thumbnails, e.g. after Clear history (SPEC §6G). They are kept in memory only. */
fun clearThumbnailCache() = ThumbnailCache.clear()

private object ThumbnailCache {
    private const val MAX_BYTES = 3 * 1024 * 1024
    private const val MAX_WIDTH = 640
    private const val TIMEOUT_MS = 15_000

    private class CachedBitmap(val image: ImageBitmap, val bytes: Int)

    private val memory = object : LruCache<String, CachedBitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: CachedBitmap) = value.bytes
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()

    fun get(url: String): ImageBitmap? = memory.get(url)?.image

    fun clear() = memory.evictAll()

    suspend fun load(url: String): ImageBitmap? {
        get(url)?.let { return it }
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
            return null
        }
        val created = CompletableDeferred<ImageBitmap?>()
        val existing = inFlight.putIfAbsent(url, created)
        if (existing != null) return existing.await()
        return try {
            val loaded = fetch(url)
            created.complete(loaded)
            loaded
        } catch (t: Throwable) {
            created.complete(null)
            null
        } finally {
            inFlight.remove(url, created)
        }
    }

    private suspend fun fetch(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                val bytes = connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (out.size() + read > MAX_BYTES) return@runCatching null
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
                decode(bytes)?.let { bmp ->
                    val image = bmp.asImageBitmap()
                    memory.put(url, CachedBitmap(image, bmp.byteCount))
                    image
                }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_WIDTH) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
