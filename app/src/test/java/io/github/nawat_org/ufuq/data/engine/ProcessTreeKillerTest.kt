package io.github.nawat_org.ufuq.data.engine

import io.github.nawat_org.ufuq.data.engine.ProcessTreeKiller.ProcessInfo
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProcessTreeKillerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val marker = "/storage/emulated/0/Android/data/io.github.nawat_org.ufuq/files/tasks/abc/"

    // 100 = app, 200 = yt-dlp for task abc, 300/301 = its FFmpeg and QuickJS, 302 = FFmpeg's child,
    // 400 = yt-dlp for another task, 500 = unrelated.
    private val table = mapOf(
        100 to ProcessInfo(1, "io.github.nawat_org.ufuq"),
        200 to ProcessInfo(100, "libpython.so yt-dlp -P temp:${marker}tmp -P home:${marker}output"),
        300 to ProcessInfo(200, "libffmpeg.so -i x.part"),
        301 to ProcessInfo(200, "libqjs.so --script /data/cache/tmp.js"),
        302 to ProcessInfo(300, "child"),
        400 to ProcessInfo(100, "libpython.so yt-dlp -P temp:/tasks/abcd/tmp"),
        500 to ProcessInfo(1, "init"),
    )

    @Test
    fun `selects the task's process and all descendants, children first`() {
        val selected = ProcessTreeKiller.selectTree(table, marker, selfPid = 100)

        assertEquals(setOf(200, 300, 301, 302), selected.toSet())
        assertEquals(200, selected.last())
        assert(selected.indexOf(302) < selected.indexOf(300))
    }

    @Test
    fun `never selects the app itself, even if it matches`() {
        val selected = ProcessTreeKiller.selectTree(table, "io.github.nawat_org.ufuq", selfPid = 100)

        // 100 matches but is the app; 200 matches through its folder path; 400's path doesn't contain it.
        assertEquals(setOf(200, 300, 301, 302), selected.toSet())
        assert(100 !in selected)
    }

    @Test
    fun `a similar task id does not match`() {
        assertEquals(emptyList<Int>(), ProcessTreeKiller.selectTree(table, "/tasks/ab/", selfPid = 100))
    }

    @Test
    fun `survives parent loops`() {
        val looped = mapOf(1 to ProcessInfo(2, "x $marker"), 2 to ProcessInfo(1, "y"))

        assertEquals(setOf(1, 2), ProcessTreeKiller.selectTree(looped, marker, selfPid = 99).toSet())
    }

    @Test
    fun `reads the parent PID even when the name has spaces and parentheses`() {
        assertEquals(42, ProcessTreeKiller.parseParentPid("123 (my (odd) name) S 42 123 123 0 -1"))
        assertNull(ProcessTreeKiller.parseParentPid("garbage"))
    }

    @Test
    fun `kills what it finds in a proc folder`() {
        fun process(pid: Int, parent: Int, commandLine: String) = File(folder.root, "$pid").apply {
            mkdirs()
            File(this, "stat").writeText("$pid (python3) S $parent 1 1 0")
            File(this, "cmdline").writeText(commandLine.replace(' ', '\u0000'))
        }
        process(10, 1, "app")
        process(20, 10, "python yt-dlp -P temp:${marker}tmp")
        process(30, 20, "ffmpeg -i in")
        File(folder.root, "self").mkdirs()
        File(folder.root, "40").mkdirs() // Exited while being read: no files.

        val killed = mutableListOf<Int>()
        val killer = ProcessTreeKiller(folder.root, selfPid = 10, kill = { killed += it })

        assertEquals(listOf(30, 20), killer.killProcessesMentioning(marker))
        assertEquals(listOf(30, 20), killed)
    }
}
