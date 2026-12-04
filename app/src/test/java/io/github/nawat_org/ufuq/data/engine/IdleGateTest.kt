package io.github.nawat_org.ufuq.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class IdleGateTest {

    private var idleRuns = 0
    private val gate = IdleGate { idleRuns++ }

    @Test
    fun `runs before the first call and after the last one`() {
        val result = gate.run {
            assertEquals(1, idleRuns)
            "result"
        }

        assertEquals("result", result)
        assertEquals(2, idleRuns)
    }

    @Test
    fun `never runs while any call is running`() {
        gate.run {
            gate.run { gate.runOnIdleIfPossible() }
            gate.runOnIdleIfPossible()
            assertEquals("only the run before the first call", 1, idleRuns)
        }

        assertEquals(2, idleRuns)
    }

    @Test
    fun `a failed call still counts as finished`() {
        assertThrows(IllegalStateException::class.java) { gate.run { error("failed") } }
        assertEquals(2, idleRuns)

        gate.runOnIdleIfPossible()
        assertEquals(3, idleRuns)
    }
}
