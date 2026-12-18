package io.github.nawat_org.ufuq.data.engine

import android.os.Process
import java.io.File

/**
 * Stops every process whose command line contains a marker, together with all of its child
 * processes (FFmpeg, aria2c, QuickJS).
 *
 * The library's `destroyProcessById` can't do this: it hands our task id to `pstree` as if it were a
 * PID, so children survive a pause or cancel (§6C). Every yt-dlp run for a task has the task's
 * folder on its command line, so that folder's path is the marker. Android only lets an app see and
 * signal its own processes, so nothing else can match.
 */
class ProcessTreeKiller(
    private val procDir: File = File("/proc"),
    private val selfPid: Int = Process.myPid(),
    private val kill: (Int) -> Unit = { Process.sendSignal(it, Process.SIGNAL_KILL) },
) {
    data class ProcessInfo(val parentPid: Int, val commandLine: String)

    /** Kills the matching processes, children first. Returns the PIDs it signalled. */
    fun killProcessesMentioning(marker: String): List<Int> {
        val doomed = selectTree(readProcessTable(), marker, selfPid)
        doomed.forEach { pid -> runCatching { kill(pid) } }
        return doomed
    }

    /** PIDs whose command line contains [marker], plus their descendants. */
    fun processesMentioning(marker: String): List<Int> = selectTree(readProcessTable(), marker, selfPid)

    private fun readProcessTable(): Map<Int, ProcessInfo> =
        procDir.listFiles().orEmpty().mapNotNull { dir ->
            val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
            // A process can exit while the table is read; skip it.
            val stat = runCatching { File(dir, "stat").readText() }.getOrNull() ?: return@mapNotNull null
            val parent = parseParentPid(stat) ?: return@mapNotNull null
            val commandLine = runCatching { File(dir, "cmdline").readBytes() }.getOrNull()
                ?.decodeToString()?.replace('\u0000', ' ')?.trim().orEmpty()
            pid to ProcessInfo(parent, commandLine)
        }.toMap()

    companion object {
        /** In `/proc/<pid>/stat` the name is in parentheses and may contain any character. */
        fun parseParentPid(stat: String): Int? =
            stat.substringAfterLast(')', "").trim().split(' ').getOrNull(1)?.toIntOrNull()

        fun selectTree(table: Map<Int, ProcessInfo>, marker: String, selfPid: Int): List<Int> {
            val roots = table.filter { (pid, info) -> pid != selfPid && marker in info.commandLine }.keys
            val children = table.entries.groupBy({ it.value.parentPid }, { it.key })
            val ordered = mutableListOf<Int>()
            val seen = mutableSetOf<Int>()
            fun visit(pid: Int) {
                if (pid == selfPid || !seen.add(pid)) return
                children[pid].orEmpty().forEach(::visit)
                ordered += pid
            }
            roots.sorted().forEach(::visit)
            return ordered
        }
    }
}
