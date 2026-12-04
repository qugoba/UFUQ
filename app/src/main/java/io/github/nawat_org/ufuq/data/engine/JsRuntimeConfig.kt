package io.github.nawat_org.ufuq.data.engine

import javax.inject.Inject

/** Checks the JavaScript runtime that youtubedl-android sets up on its own (§3). Configures nothing. */
class JsRuntimeConfig @Inject constructor(
    private val engine: YoutubeDLWrapper,
) {
    /** Works offline: yt-dlp prints its debug header, lists impersonation targets and exits. */
    suspend fun inspect(): EngineReport {
        val request = engine.newRequest()
            .addOption("-v")
            .addOption("--list-impersonate-targets")
        val response = engine.execute(request)
        return EngineReport.parse(response.err + "\n" + response.out)
    }
}
