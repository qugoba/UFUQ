package io.github.nawat_org.ufuq.data.engine

/** Engine details read from yt-dlp's `-v` debug header. */
data class EngineReport(
    val ytDlpVersion: String?,
    /** Usable runtimes, for example `quickjs-2025-04-26`. Empty when yt-dlp found none. */
    val jsRuntimes: List<String>,
    /** Version of the bundled `yt_dlp_ejs` challenge solver, or null when it is missing. */
    val ejsVersion: String?,
    val executables: String?,
) {
    /** YouTube needs both a JavaScript runtime and the solver scripts (§3). */
    val canSolveYouTubeChallenges: Boolean
        get() = jsRuntimes.isNotEmpty() && ejsVersion != null

    companion object {
        private val VERSION = debugLine("""yt-dlp version (?:\S+@)?(\d[\w.]*)""")
        private val RUNTIMES = debugLine("""JS runtimes: (.+)$""")
        private val EJS = debugLine("""Optional libraries: .*\byt_dlp_ejs-([\w.]+)""")
        private val EXECUTABLES = debugLine("""exe versions: (.+)$""")

        fun parse(debugOutput: String): EngineReport {
            val text = debugOutput.replace("\r\n", "\n")
            fun Regex.value(): String? = find(text)?.groupValues?.get(1)?.trim()
            return EngineReport(
                ytDlpVersion = VERSION.value(),
                jsRuntimes = RUNTIMES.value().orEmpty().split(", ").filter(::isUsableRuntime),
                ejsVersion = EJS.value(),
                executables = EXECUTABLES.value(),
            )
        }

        // yt-dlp prints "none", "none (disabled)", "name (unknown)" or "name-version (unsupported)".
        private fun isUsableRuntime(entry: String): Boolean =
            entry.isNotBlank() &&
                !entry.startsWith("none") &&
                !entry.endsWith("(unknown)") &&
                !entry.endsWith("(unsupported)")

        private fun debugLine(pattern: String) = Regex("""^\[debug] $pattern""", RegexOption.MULTILINE)
    }
}
