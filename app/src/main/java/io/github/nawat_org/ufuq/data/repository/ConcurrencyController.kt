package io.github.nawat_org.ufuq.data.repository

import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * Limits how many downloads run yt-dlp and FFmpeg at once (§6B). Unlike a fixed Semaphore, it
 * follows the setting while running: lowering it lets running downloads finish but starts no new
 * one until the count drops below the new limit. Waiting downloads are not served in order.
 */
class ConcurrencyController(private val limit: Flow<Int>) {
    private val running = MutableStateFlow(0)

    /** Downloads running now. */
    val runningCount: Int get() = running.value

    suspend fun <T> withPermit(block: suspend () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            running.update { it - 1 }
        }
    }

    private suspend fun acquire() {
        while (true) {
            val current = running.value
            if (current < currentLimit()) {
                if (running.compareAndSet(current, current + 1)) return
                continue
            }
            combine(running, limit) { count, max -> count < max.safe() }.first { it }
        }
    }

    private suspend fun currentLimit(): Int = limit.first().safe()

    private fun Int.safe() = coerceIn(1, SettingsStore.MAX_CONCURRENT_DOWNLOADS_LIMIT)
}
