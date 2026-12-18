package io.github.nawat_org.ufuq.data.engine

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EngineUpdateSchedulerTest {

    private val interval = EngineUpdateScheduler.UPDATE_INTERVAL_MS
    private val firstWait = EngineUpdateScheduler.FIRST_UPDATE_WAIT_MS

    private var enabled = true
    private var lastCheck: Long? = null
    private var clock = 10 * interval
    private var updates = 0
    private val failures = mutableListOf<Exception>()

    private fun TestScope.scheduler(onUpdate: suspend () -> Unit = {}) = EngineUpdateScheduler(
        scope = backgroundScope,
        isEnabled = { enabled },
        readLastCheck = { lastCheck },
        saveLastCheck = { lastCheck = it },
        update = {
            updates++
            onUpdate()
            EngineUpdateResult.UPDATED
        },
        onFailure = { failures += it },
        now = { clock },
    )

    @Test
    fun `updates only when a week has passed`() = runTest {
        val scheduler = scheduler()

        scheduler.startIfDue().join()
        assertEquals("never checked", 1, updates)
        assertEquals(clock, lastCheck)

        clock += interval - 1
        scheduler.startIfDue().join()
        assertEquals("less than a week", 1, updates)

        clock += 1
        scheduler.startIfDue().join()
        assertEquals("exactly a week", 2, updates)
    }

    @Test
    fun `a check time in the future is not trusted`() = runTest {
        lastCheck = clock + 1

        scheduler().startIfDue().join()

        assertEquals(1, updates)
        assertEquals(clock, lastCheck)
    }

    @Test
    fun `turning updates off stops automatic updates but not manual ones`() = runTest {
        enabled = false
        val scheduler = scheduler()

        scheduler.startIfDue().join()
        scheduler.awaitFirstUpdate()
        assertEquals(0, updates)

        scheduler.updateNow()
        assertEquals(1, updates)
        assertEquals(clock, lastCheck)
    }

    @Test
    fun `callers share one running update`() = runTest {
        val scheduler = scheduler { delay(1_000) }

        val first = scheduler.startIfDue()
        val waiting = launch { scheduler.awaitFirstUpdate() }
        runCurrent()
        assertEquals(first, scheduler.startIfDue())
        waiting.join()

        assertEquals(1, updates)
        assertEquals(1_000, currentTime)
    }

    @Test
    fun `the first extraction stops waiting but the update continues`() = runTest {
        val scheduler = scheduler { delay(firstWait + 5_000) }

        scheduler.awaitFirstUpdate()
        assertEquals(firstWait, currentTime)
        assertNull("still running", lastCheck)

        scheduler.awaitFirstUpdate()
        assertEquals("waits only once per process", firstWait, currentTime)

        scheduler.startIfDue().join()
        assertEquals(clock, lastCheck)
        assertEquals(1, updates)
    }

    @Test
    fun `a cancelled caller does not cancel the update`() = runTest {
        val scheduler = scheduler { awaitCancellation() }

        val caller = launch { scheduler.awaitFirstUpdate() }
        runCurrent()
        caller.cancel()
        caller.join()

        assertTrue(scheduler.startIfDue().isActive)
        assertEquals(1, updates)
    }

    @Test
    fun `does not wait when yt-dlp was already checked`() = runTest {
        lastCheck = 0

        scheduler { awaitCancellation() }.awaitFirstUpdate()

        assertEquals(0, currentTime)
        assertEquals(0, updates)
    }

    @Test
    fun `a failed update is reported, not recorded, and tried again later`() = runTest {
        val failure = IOException("offline")
        var online = false
        val scheduler = scheduler { if (!online) throw failure }

        scheduler.awaitFirstUpdate()
        assertEquals(listOf<Exception>(failure), failures)
        assertNull(lastCheck)

        online = true
        scheduler.startIfDue().join()
        assertEquals(2, updates)
        assertEquals(clock, lastCheck)
    }
}
