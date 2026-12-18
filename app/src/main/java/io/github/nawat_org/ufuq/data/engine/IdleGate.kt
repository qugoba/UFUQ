package io.github.nawat_org.ufuq.data.engine

/**
 * Tracks running engine calls and runs [onIdle] only while there are none. yt-dlp keeps reading its
 * own file while it runs, so the file must not be replaced under it. Calls never wait for each
 * other: a replacement simply waits until the last running call ends.
 */
class IdleGate(private val onIdle: () -> Unit) {
    private var running = 0

    fun <T> run(block: () -> T): T {
        synchronized(this) {
            if (running == 0) onIdle()
            running++
        }
        try {
            return block()
        } finally {
            synchronized(this) {
                running--
                if (running == 0) onIdle()
            }
        }
    }

    /** Runs [onIdle] now if nothing is running. Otherwise the last running call does it. */
    fun runOnIdleIfPossible() {
        synchronized(this) {
            if (running == 0) onIdle()
        }
    }
}
