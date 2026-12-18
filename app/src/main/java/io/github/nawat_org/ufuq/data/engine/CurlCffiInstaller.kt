package io.github.nawat_org.ufuq.data.engine

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Puts curl_cffi (browser impersonation, SPEC §3A) into youtubedl-android's Python.
 *
 * The app ships it per ABI as `libcurlcffi.zip.so` (built by scripts/curl_cffi/build.py), next to
 * the library's own `libpython.zip.so`. Its files go into Python's site-packages, where yt-dlp
 * finds curl_cffi like any installed package. The library deletes and re-unpacks Python when its
 * own version changes, so this runs at every engine start and unpacks only when the version file
 * in site-packages differs from the archive's. The version file is written last: an interrupted
 * unpack is redone next time.
 */
internal object CurlCffiInstaller {
    const val ARCHIVE = "libcurlcffi.zip.so"
    private const val SITE_PACKAGES = "usr/lib/python3.12/site-packages/"
    private const val VERSION_FILE = "ufuq-curl-cffi.version"

    /** Whether curl_cffi has been installed into [pythonDir]. */
    fun isInstalled(pythonDir: File): Boolean = File(pythonDir, SITE_PACKAGES + VERSION_FILE).isFile

    /**
     * Unpacks [archive] into [pythonDir] (youtubedl-android's `packages/python`) if needed.
     * Returns false when there is no archive (an ABI without it) or nothing had to change.
     */
    fun install(archive: File, pythonDir: File): Boolean {
        if (!archive.isFile || !pythonDir.isDirectory) return false
        ZipFile(archive).use { zip ->
            val versionEntry = zip.getEntry(SITE_PACKAGES + VERSION_FILE) ?: throw IOException("$ARCHIVE has no version file")
            val wanted = zip.getInputStream(versionEntry).use { it.readBytes() }
            val installed = File(pythonDir, SITE_PACKAGES + VERSION_FILE)
            if (installed.isFile && installed.readBytes().contentEquals(wanted)) return false

            installed.delete()
            val root = pythonDir.canonicalFile
            for (entry in zip.entries()) {
                if (entry.isDirectory || entry.name == versionEntry.name) continue
                val target = File(root, entry.name).canonicalFile
                // Our own archive, but a bad entry must still never write outside Python's folder.
                if (!target.path.startsWith(root.path + File.separator)) throw IOException("bad entry in $ARCHIVE")
                target.parentFile?.mkdirs()
                val partial = File(target.path + ".part")
                zip.getInputStream(entry).use { input -> partial.outputStream().use { input.copyTo(it) } }
                // Not every file system replaces on rename; the version file guards the gap.
                target.delete()
                if (!partial.renameTo(target)) {
                    partial.delete()
                    throw IOException("could not install ${target.name}")
                }
                if (target.name.endsWith(".so")) target.setExecutable(true, false)
            }
            installed.parentFile?.mkdirs()
            installed.writeBytes(wanted)
        }
        return true
    }
}
