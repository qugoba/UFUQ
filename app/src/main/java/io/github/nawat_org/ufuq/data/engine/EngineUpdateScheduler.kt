package io.github.nawat_org.ufuq.data.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps yt-dlp current without a background service (§2): before the first extraction, then at most
 * once a week when the app is opened. Updates run in [scope], so a caller that stops waiting doesn't
 * cancel them.
 */
class EngineUpdateScheduler(
    private val scope: CoroutineScope,
    private val isEnabled: suspend () -> Boolean,
    private val readLastCheck: suspend () -> Long?,
    private val saveLastCheck: suspend (Long) -> Unit,
    private val update: suspend () -> EngineUpdateResult,
    private val onFailure: (Exception) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var current: Job? = null

    @Volatile
    private var waitedForFirstUpdate = false

    /** Starts an update if one is due, or returns the update that is already running. */
    fun startIfDue(): Job = synchronized(this) {
        current?.takeIf { it.isActive } ?: scope.launch { updateIfDue() }.also { current = it }
    }

    /**
     * If yt-dlp has never been checked, updates it and waits up to [FIRST_UPDATE_WAIT_MS]. The
     * bundled version can't be relied on for YouTube (§3), but a blocked or slow connection must not
     * stop the user, so this waits only once per app process.
     */
    suspend fun awaitFirstUpdate() {
        if (waitedForFirstUpdate || readLastCheck() != null || !isEnabled()) return
        withTimeoutOrNull(FIRST_UPDATE_WAIT_MS) { startIfDue().join() }
        waitedForFirstUpdate = true
    }

    /** Updates now, whatever the schedule or setting says. Failures are thrown to the caller. */
    suspend fun updateNow(): EngineUpdateResult {
        val result = update()
        saveLastCheck(now())
        return result
    }

    // A failed update isn't recorded, so the next time the app is opened it tries again.
    private suspend fun updateIfDue() {
        try {
            if (isEnabled() && isDue(readLastCheck())) updateNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onFailure(e)
        }
    }

    // A check time in the future means the device clock was changed, so it can't be trusted.
    private fun isDue(lastCheck: Long?): Boolean =
        lastCheck == null || now() - lastCheck !in 0 until UPDATE_INTERVAL_MS

    companion object {
        const val UPDATE_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
        const val FIRST_UPDATE_WAIT_MS = 20_000L
    }
}
