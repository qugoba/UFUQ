package io.github.nawat_org.ufuq.data.repository

import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/**
 * Starts extraction the moment a URL arrives and keeps the result in memory (§6I.2), because
 * extraction takes 13–22 s on a real phone.
 *
 * - Requests for the same URL share one extraction.
 * - Results are kept for [ttlMs] after extraction and at most [maxEntries] URLs (least recently
 *   used goes first). Failures aren't kept, so the next request tries again.
 * - At most [maxInFlight] extractions run at once; a new URL cancels the oldest running one.
 * - Extractions run in [scope], so a caller that stops waiting (e.g. leaves the screen) doesn't
 *   cancel them, and the result is ready when the user comes back.
 */
class ExtractionCache(
    private val scope: CoroutineScope,
    private val extract: suspend (MediaUrl) -> ExtractedMedia,
    private val now: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = TTL_MS,
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxInFlight: Int = MAX_IN_FLIGHT,
) {
    private class Entry(val startedAt: Long) {
        lateinit var result: Deferred<ExtractedMedia>

        /** Set when extraction succeeds. */
        @Volatile
        var value: ExtractedMedia? = null
    }

    // Access order, so iteration starts with the least recently used entry.
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)

    /** Starts extracting [url] in the background unless it is cached or already running. */
    fun prefetch(url: MediaUrl) {
        synchronized(this) { entryFor(url) }
    }

    /**
     * Returns the cached or running extraction of [url], starting one if needed.
     *
     * @throws io.github.nawat_org.ufuq.domain.model.MediaExtractionException if extraction fails.
     */
    suspend fun get(url: MediaUrl): ExtractedMedia {
        repeat(2) {
            val result = synchronized(this) { entryFor(url) }.result
            try {
                return result.await()
            } catch (e: CancellationException) {
                // Our extraction was cancelled to make room for a newer URL, not our caller: start again.
                if (!currentCoroutineContext().isActive || !result.isCancelled) throw e
            }
        }
        return synchronized(this) { entryFor(url) }.result.await()
    }

    /** Drops finished results, e.g. after cookies changed; running extractions go on. */
    fun clearFinished() {
        synchronized(this) { entries.values.removeAll { it.result.isCompleted } }
    }

    private fun entryFor(url: MediaUrl): Entry {
        val key = url.value
        entries[key]?.let { entry ->
            if (!entry.isExpired()) return entry
            entries.remove(key)
        }
        makeRoomForExtraction()
        val entry = Entry(now())
        entry.result = scope.async { extract(url).also { entry.value = it } }
        entries[key] = entry
        entry.result.invokeOnCompletion { cause ->
            if (cause != null) {
                synchronized(this) { if (entries[key] === entry) entries.remove(key) }
            }
        }
        trimFinished()
        return entry
    }

    // Only a successful result expires; running and failed entries are handled elsewhere.
    private fun Entry.isExpired(): Boolean {
        val extracted = value ?: return false
        return now() - extracted.extractedAtMillis > ttlMs
    }

    private fun makeRoomForExtraction() {
        val running = entries.entries.filter { !it.value.result.isCompleted }
        if (running.size < maxInFlight) return
        running.sortedBy { it.value.startedAt }.take(running.size - maxInFlight + 1).forEach { (key, entry) ->
            entries.remove(key)
            entry.result.cancel()
        }
    }

    private fun trimFinished() {
        val iterator = entries.entries.iterator()
        var excess = entries.size - maxEntries
        while (excess > 0 && iterator.hasNext()) {
            if (iterator.next().value.result.isCompleted) {
                iterator.remove()
                excess--
            }
        }
    }

    companion object {
        const val TTL_MS = 30L * 60 * 1000
        const val MAX_ENTRIES = 10
        const val MAX_IN_FLIGHT = 2
    }
}
