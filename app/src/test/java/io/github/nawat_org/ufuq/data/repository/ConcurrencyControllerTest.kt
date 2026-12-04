package io.github.nawat_org.ufuq.data.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConcurrencyControllerTest {

    private val limit = MutableStateFlow(2)
    private val controller = ConcurrencyController(limit)
    private var running = 0
    private var maxSeen = 0

    private fun kotlinx.coroutines.test.TestScope.start(gate: CompletableDeferred<Unit>) = launch {
        controller.withPermit {
            running++
            maxSeen = maxOf(maxSeen, running)
            gate.await()
            running--
        }
    }

    @Test
    fun `never runs more than the limit`() = runTest {
        val gates = List(5) { CompletableDeferred<Unit>() }
        gates.forEach { start(it) }
        runCurrent()
        assertEquals(2, running)

        gates[0].complete(Unit)
        runCurrent()
        assertEquals("a finished download frees its slot", 2, running)

        gates.forEach { it.complete(Unit) }
        runCurrent()
        assertEquals(0, running)
        assertEquals(2, maxSeen)
        assertEquals(0, controller.runningCount)
    }

    @Test
    fun `follows the setting while downloads wait`() = runTest {
        val gates = List(4) { CompletableDeferred<Unit>() }
        gates.forEach { start(it) }
        runCurrent()
        assertEquals(2, running)

        limit.value = 3
        runCurrent()
        assertEquals("raising the limit starts a waiting download", 3, running)

        limit.value = 1
        gates[0].complete(Unit)
        gates[1].complete(Unit)
        runCurrent()
        assertEquals("lowering it lets running ones finish but starts none", 1, running)

        gates.forEach { it.complete(Unit) }
        runCurrent()
        assertEquals(0, running)
    }

    @Test
    fun `out-of-range limits are clamped to 1 to 3`() = runTest {
        limit.value = 0
        val first = CompletableDeferred<Unit>()
        start(first)
        runCurrent()
        assertEquals("at least one download can run", 1, running)

        limit.value = 10
        val gates = List(4) { CompletableDeferred<Unit>() }
        gates.forEach { start(it) }
        runCurrent()
        assertEquals(3, running)

        first.complete(Unit)
        gates.forEach { it.complete(Unit) }
        runCurrent()
    }

    @Test
    fun `a failed download frees its slot`() = runTest {
        val failed = launch {
            runCatching { controller.withPermit { error("failed") } }
        }
        failed.join()

        assertEquals(0, controller.runningCount)
    }
}
