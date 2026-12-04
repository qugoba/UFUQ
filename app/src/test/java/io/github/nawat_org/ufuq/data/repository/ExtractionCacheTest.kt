package io.github.nawat_org.ufuq.data.repository

import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.MediaExtractionException
import io.github.nawat_org.ufuq.domain.model.MediaInfo
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExtractionCacheTest {

    private var clock = 1_000_000L
    private val started = mutableListOf<String>()
    private val cancelled = mutableListOf<String>()

    private fun url(id: String) = requireNotNull(MediaUrl.parse("https://example.com/$id"))

    private fun media(id: String) = ExtractedMedia(
        MediaInfo(id, id, null, null, null, null, null, false, emptyList()),
        rawInfoJson = "{}",
        extractedAtMillis = clock,
    )

    /** Each extraction takes [durationMs] of virtual time; [failFor] ids throw. */
    private fun TestScope.cache(durationMs: Long = 1_000, failFor: Set<String> = emptySet(), maxEntries: Int = 10) =
        ExtractionCache(
            // Like the app's scope: a failed extraction must not fail its siblings or the test.
            scope = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob(backgroundScope.coroutineContext.job)),
            extract = { url ->
                val id = url.value.substringAfterLast('/')
                started += id
                try {
                    delay(durationMs)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    cancelled += id
                    throw e
                }
                if (id in failFor) throw MediaExtractionException("failed $id")
                media(id)
            },
            now = { clock },
            maxEntries = maxEntries,
        )

    @Test
    fun `a prefetch is reused by the later fetch`() = runTest {
        val cache = cache()
        cache.prefetch(url("a"))
        runCurrent()
        delay(1_000)

        val result = cache.get(url("a"))

        assertEquals("a", result.info.id)
        assertEquals(listOf("a"), started)
        assertEquals("the result was ready, no waiting", 1_000L, currentTime)
    }

    @Test
    fun `concurrent requests share one extraction`() = runTest {
        val cache = cache()
        val first = async { cache.get(url("a")) }
        val second = async { cache.get(url("a")) }
        cache.prefetch(url("a"))

        assertSame(first.await(), second.await())
        assertEquals(listOf("a"), started)
    }

    @Test
    fun `results expire after the time limit`() = runTest {
        val cache = cache()
        cache.get(url("a"))

        clock += ExtractionCache.TTL_MS
        cache.get(url("a"))
        assertEquals("still fresh at exactly the limit", 1, started.size)

        clock += 1
        cache.get(url("a"))
        assertEquals(listOf("a", "a"), started)
    }

    @Test
    fun `failures are not cached`() = runTest {
        val cache = cache(failFor = setOf("bad"))

        val failure = runCatching { cache.get(url("bad")) }.exceptionOrNull()
        assertTrue(failure is MediaExtractionException)

        runCatching { cache.get(url("bad")) }
        assertEquals("the second request tries again", listOf("bad", "bad"), started)
    }

    @Test
    fun `a third URL cancels the oldest running extraction`() = runTest {
        val cache = cache(durationMs = 10_000)
        cache.prefetch(url("a"))
        delay(1)
        cache.prefetch(url("b"))
        delay(1)
        cache.prefetch(url("c"))
        runCurrent()

        assertEquals(listOf("a"), cancelled)
        assertEquals(listOf("a", "b", "c"), started)
    }

    @Test
    fun `a caller whose extraction was pushed out starts it again`() = runTest {
        val cache = cache(durationMs = 10_000)
        val waiting = async { cache.get(url("a")) }
        runCurrent()
        cache.prefetch(url("b"))
        cache.prefetch(url("c"))
        runCurrent()

        assertEquals("a", waiting.await().info.id)
        assertEquals(2, started.count { it == "a" })
    }

    @Test
    fun `a caller that stops waiting doesn't cancel the extraction`() = runTest {
        val cache = cache()
        val caller = launch { cache.get(url("a")) }
        runCurrent()
        caller.cancel()
        delay(1_000)

        assertTrue(cancelled.isEmpty())
        cache.get(url("a"))
        assertEquals("the finished result was kept", listOf("a"), started)
    }

    @Test
    fun `keeps at most the newest finished results`() = runTest {
        val cache = cache(maxEntries = 2)
        listOf("a", "b", "c").forEach { cache.get(url(it)) }

        cache.get(url("c"))
        cache.get(url("b"))
        assertEquals("b and c are still cached", listOf("a", "b", "c"), started)

        cache.get(url("a"))
        assertEquals("a was dropped", listOf("a", "b", "c", "a"), started)
    }

    @Test
    fun `waiting for a prefetch takes only the remaining time`() = runTest {
        val cache = cache(durationMs = 20_000)
        cache.prefetch(url("a"))
        delay(15_000)

        val gate = CompletableDeferred<Long>()
        launch { cache.get(url("a")); gate.complete(currentTime) }

        assertEquals(20_000L, gate.await())
    }
}
