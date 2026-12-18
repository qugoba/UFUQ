package io.github.nawat_org.ufuq.data.engine

import java.io.File
import java.io.IOException

/**
 * Atomic install, unverified tracking, and rollback (`yt-dlp.prev`) for yt-dlp updates (§3).
 *
 * File swaps run inside [IdleGate]'s `onIdle` callback so the binary is never replaced while a
 * yt-dlp process is reading it. Pure file logic (no Android APIs), unit-tested on the JVM.
 */
internal class YtDlpSwapper(
    private val activeFile: File,
    private val pendingFile: File,
    private val backupFile: File,
    private val unverifiedMarker: File,
) {
    @Volatile
    private var rollbackRequested = false

    /** True while an installed update has not yet passed a health check and a backup exists. */
    val isUnverified: Boolean
        get() = unverifiedMarker.isFile && backupFile.isFile

    /** The newest file to compare checksums against before downloading an update. */
    fun newestInstalled(): File = if (pendingFile.isFile) pendingFile else activeFile

    /** Schedules restoring [backupFile] over [activeFile] at the next idle moment. */
    fun requestRollback() {
        rollbackRequested = true
    }

    /** Marks the active yt-dlp as healthy and drops the rollback backup. */
    fun markHealthy() {
        unverifiedMarker.delete()
        backupFile.delete()
    }

    /**
     * Runs only when [IdleGate] confirms zero yt-dlp processes are running.
     * Rollbacks take priority over installing a pending file.
     */
    fun onIdle() {
        if (rollbackRequested) {
            rollbackRequested = false
            pendingFile.delete()
            unverifiedMarker.delete()
            if (backupFile.isFile) replaceFile(source = backupFile, target = activeFile)
            return
        }
        if (!pendingFile.isFile) return
        // Preserve the last known-good yt-dlp before replacing it so a broken update can roll back.
        if (activeFile.isFile) {
            if (!copyAtomically(source = activeFile, target = backupFile)) return
        }
        if (replaceFile(source = pendingFile, target = activeFile)) {
            if (backupFile.isFile) {
                runCatching {
                    unverifiedMarker.parentFile?.mkdirs()
                    unverifiedMarker.writeText("1")
                }
            }
        }
    }

    private fun copyAtomically(source: File, target: File): Boolean {
        val part = File(target.path + ".part")
        return try {
            target.parentFile?.mkdirs()
            source.inputStream().use { input -> part.outputStream().use { input.copyTo(it) } }
            replaceFile(source = part, target = target)
        } catch (_: IOException) {
            false
        } finally {
            part.delete()
        }
    }

    private fun replaceFile(source: File, target: File): Boolean {
        target.parentFile?.mkdirs()
        if (source.renameTo(target)) return true
        // POSIX rename replaces atomically; JVM tests on Windows need the existing target deleted first.
        return target.delete() && source.renameTo(target)
    }
}
