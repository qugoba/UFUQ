package io.github.nawat_org.ufuq.data.storage

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-task working folders (§6D.1): `<app external files>/tasks/<taskId>/` with `tmp/` for partial
 * files, `output/` for the finished file and `info.json`. Not `cacheDir`: Android may clear it and
 * lose paused downloads.
 */
@Singleton
class TaskWorkspace(private val rootProvider: () -> File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this({
        File(context.getExternalFilesDir(null) ?: context.filesDir, "tasks")
    })

    val root: File get() = rootProvider()

    fun dir(taskId: String) = File(root, requireSafeId(taskId))
    fun tempDir(taskId: String) = File(dir(taskId), "tmp")
    fun outputDir(taskId: String) = File(dir(taskId), "output")
    fun infoJson(taskId: String) = File(dir(taskId), "info.json")

    /** Vault tasks only: the real title, kept here instead of in Room until the file is encrypted (§6H.5). */
    fun titleFile(taskId: String) = File(dir(taskId), "title.txt")

    /** Appears in the command line of every process working on the task (see ProcessTreeKiller). */
    fun processMarker(taskId: String): String = dir(taskId).absolutePath + File.separator

    fun create(taskId: String) {
        tempDir(taskId).mkdirs()
        outputDir(taskId).mkdirs()
    }

    fun delete(taskId: String) {
        dir(taskId).deleteRecursively()
    }

    /**
     * The finished file: the largest file in `output/`. yt-dlp moves only finished files there; the
     * check skips leftovers it may leave behind, such as `.part` or `.ytdl` files.
     */
    fun finishedFile(taskId: String): File? =
        outputDir(taskId).listFiles().orEmpty()
            .filter { it.isFile && it.extension !in UNFINISHED_EXTENSIONS }
            .maxByOrNull { it.length() }

    /** Deletes the folders of tasks that are not in [keep] (§6D.3). Returns how many it deleted. */
    fun deleteAllExcept(keep: Set<String>): Int =
        root.listFiles().orEmpty()
            .filter { it.isDirectory && it.name !in keep }
            .count { it.deleteRecursively() }

    private companion object {
        val UNFINISHED_EXTENSIONS = setOf("part", "ytdl", "temp", "tmp")
        val SAFE_ID = Regex("[A-Za-z0-9-]{1,64}")

        fun requireSafeId(taskId: String): String {
            require(SAFE_ID.matches(taskId)) { "Invalid task id" }
            return taskId
        }
    }
}
