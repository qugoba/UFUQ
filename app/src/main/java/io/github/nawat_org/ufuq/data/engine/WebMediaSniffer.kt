package io.github.nawat_org.ufuq.data.engine

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nawat_org.ufuq.BuildConfig
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.ui.screens.cookies.chromeUserAgent
import java.io.ByteArrayInputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Short-lived offscreen WebView fallback for arbitrary websites where JavaScript
 * or embedded iframes load the real `.m3u8` / `.mpd` / `.mp4` stream URL, so static `yt-dlp` fails.
 *
 * Lives only for a single fallback attempt (at most [MAX_SNIFF_MS]), blocks ads/non-HTTP schemes,
 * mutes media, and is destroyed immediately once a stream is caught or on timeout/cancellation.
 * Never logs URLs, titles or cookies (rule 10).
 */
@Singleton
class WebMediaSniffer @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    // Only one offscreen WebView at a time to protect memory on mid-range devices.
    private val mutex = Mutex()

    suspend fun sniff(url: MediaUrl): SniffedMedia? = mutex.withLock {
        val startedAt = System.currentTimeMillis()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val result = CompletableDeferred<SniffedMedia?>()
        val candidates = Collections.synchronizedList(mutableListOf<SniffedMedia>())
        val pageTitle = AtomicReference<String?>(null)
        var settleJob: Job? = null
        var webView: WebView? = null

        fun scheduleSettle(delayMs: Long) {
            if (result.isCompleted) return
            synchronized(candidates) {
                settleJob?.cancel()
                settleJob = scope.launch {
                    delay(delayMs)
                    if (!result.isCompleted) {
                        val best = synchronized(candidates) { MediaSniffClassifier.pickBest(candidates) }
                        result.complete(best?.copy(pageTitle = pageTitle.get()))
                    }
                }
            }
        }

        fun recordCandidate(
            mediaUrl: String,
            referer: String?,
            userAgent: String,
            isRangeRequest: Boolean = false,
            fromVideoDom: Boolean = false,
        ) {
            val kind = MediaSniffClassifier.classify(mediaUrl, isRangeRequest = isRangeRequest, fromVideoDom = fromVideoDom)
                ?: return
            val cookie = runCatching {
                CookieManager.getInstance().getCookie(mediaUrl)
                    ?: CookieManager.getInstance().getCookie(url.value)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            val candidate = SniffedMedia(
                mediaUrl = mediaUrl,
                kind = kind,
                referer = referer?.takeIf { it.isNotBlank() } ?: url.value,
                userAgent = userAgent,
                cookie = cookie,
            )
            synchronized(candidates) {
                if (candidates.none { it.mediaUrl == mediaUrl }) candidates.add(candidate)
            }
            when {
                kind == SniffedKind.HLS && MediaSniffClassifier.isMasterPlaylist(mediaUrl) -> scheduleSettle(MASTER_SETTLE_MS)
                kind == SniffedKind.HLS || kind == SniffedKind.DASH -> scheduleSettle(PLAYLIST_SETTLE_MS)
                else -> scheduleSettle(DIRECT_SETTLE_MS)
            }
        }

        try {
            val ua = withContext(Dispatchers.Main.immediate) {
                val cleanUa = chromeUserAgent(WebSettings.getDefaultUserAgent(context))
                webView = createSnifferWebView(
                    context = context,
                    userAgent = cleanUa,
                    onCandidate = { mediaUrl, referer, isRange ->
                        recordCandidate(mediaUrl, referer, cleanUa, isRangeRequest = isRange)
                    },
                    onPageLoaded = { view ->
                        probeDom(
                            view,
                            cleanUa,
                            triggerPlay = false,
                            onTitle = { pageTitle.set(it) },
                            onCandidate = { mediaUrl, fromDom ->
                                recordCandidate(mediaUrl, view.url ?: url.value, cleanUa, fromVideoDom = fromDom)
                            },
                        )
                        // If lazy JS players haven't requested the stream yet, gently poke muted <video> / play overlay.
                        scope.launch {
                            delay(LAZY_PROBE_DELAY_MS)
                            if (!result.isCompleted && synchronized(candidates) { candidates.isEmpty() }) {
                                probeDom(
                                    view,
                                    cleanUa,
                                    triggerPlay = true,
                                    onTitle = { pageTitle.compareAndSet(null, it) },
                                    onCandidate = { mediaUrl, fromDom ->
                                        recordCandidate(mediaUrl, view.url ?: url.value, cleanUa, fromVideoDom = fromDom)
                                    },
                                )
                            }
                        }
                    },
                ).also { it.loadUrl(url.value) }
                cleanUa
            }

            val found = withTimeoutOrNull(MAX_SNIFF_MS) { result.await() }
                ?: synchronized(candidates) { MediaSniffClassifier.pickBest(candidates) }?.copy(pageTitle = pageTitle.get())

            if (BuildConfig.DEBUG) {
                val elapsed = System.currentTimeMillis() - startedAt
                Log.d(TAG, "Sniff finished in $elapsed ms (found=${found?.kind}, uaLen=${ua.length})")
            }
            found
        } catch (_: Exception) {
            null
        } finally {
            scope.cancel()
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                webView?.apply {
                    stopLoading()
                    loadUrl("about:blank")
                    clearHistory()
                    clearCache(true)
                    destroy()
                }
                webView = null
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled") // Short-lived fallback sniffer; no JS bridge exposed, destroyed immediately.
    private fun createSnifferWebView(
        context: Context,
        userAgent: String,
        onCandidate: (mediaUrl: String, referer: String?, isRange: Boolean) -> Unit,
        onPageLoaded: (WebView) -> Unit,
    ): WebView = WebView(context).apply {
        // Give the offscreen WebView a realistic viewport so responsive players and lazy iframes boot.
        layout(0, 0, VIRTUAL_WIDTH, VIRTUAL_HEIGHT)
        val view = this
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            // Allow muted auto-load so lazy JS players request their .m3u8/.mp4 manifest.
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            blockNetworkImage = true
            userAgentString = userAgent
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase()
                if (scheme != "https" && scheme != "http") return true
                return MediaSniffClassifier.isBlockedHost(request.url.toString())
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val reqUrl = request.url?.toString() ?: return null
                val scheme = request.url.scheme?.lowercase()
                if (scheme != "https" && scheme != "http") return emptyResponse()
                if (MediaSniffClassifier.isBlockedHost(reqUrl)) return emptyResponse()

                val headers = request.requestHeaders
                val referer = headers?.entries
                    ?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }
                    ?.value
                val isRange = headers?.entries
                    ?.firstOrNull { it.key.equals("Range", ignoreCase = true) }
                    ?.value
                    ?.startsWith("bytes=", ignoreCase = true) == true
                onCandidate(reqUrl, referer, isRange)
                return null
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (url != null && url != "about:blank") onPageLoaded(view)
            }
        }
    }

    private fun probeDom(
        view: WebView,
        @Suppress("UNUSED_PARAMETER") userAgent: String,
        triggerPlay: Boolean,
        onTitle: (String) -> Unit,
        onCandidate: (url: String, fromDom: Boolean) -> Unit,
    ) {
        val script = if (triggerPlay) PROBE_AND_TRIGGER_JS else PROBE_ONLY_JS
        runCatching {
            view.evaluateJavascript(script) { raw ->
                if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
                runCatching {
                    // evaluateJavascript returns a JSON-encoded string literal when JS returns JSON.stringify(...).
                    val inner = Json.parseToJsonElement(raw).jsonPrimitive.contentOrNull ?: return@runCatching
                    val obj = Json.parseToJsonElement(inner).jsonObject
                    obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let(onTitle)
                    obj["videoUrls"]?.jsonArray.orEmpty().forEach { elem ->
                        elem.jsonPrimitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { onCandidate(it, true) }
                    }
                    obj["perfUrls"]?.jsonArray.orEmpty().forEach { elem ->
                        elem.jsonPrimitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { onCandidate(it, false) }
                    }
                }
            }
        }
    }

    private fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private companion object {
        const val TAG = "UfuqSniffer"
        const val VIRTUAL_WIDTH = 1080
        const val VIRTUAL_HEIGHT = 1920
        const val MAX_SNIFF_MS = 15_000L
        const val MASTER_SETTLE_MS = 600L
        const val PLAYLIST_SETTLE_MS = 1_200L
        const val DIRECT_SETTLE_MS = 2_200L
        const val LAZY_PROBE_DELAY_MS = 1_800L

        private const val PROBE_ONLY_JS = """
            (function(){
              var videoUrls = [], perfUrls = [];
              function add(list, u){ if(u && typeof u==='string' && u.indexOf('http')===0) list.push(u); }
              document.querySelectorAll('iframe[loading="lazy"]').forEach(function(f){ f.removeAttribute('loading'); });
              document.querySelectorAll('video,audio').forEach(function(m){
                m.muted = true;
                add(videoUrls, m.currentSrc); add(videoUrls, m.src);
                m.querySelectorAll('source').forEach(function(s){ add(videoUrls, s.src); });
              });
              try {
                (performance.getEntriesByType('resource') || []).forEach(function(e){ add(perfUrls, e.name); });
              } catch(e){}
              return JSON.stringify({title: document.title || '', videoUrls: videoUrls, perfUrls: perfUrls});
            })();
        """

        private const val PROBE_AND_TRIGGER_JS = """
            (function(){
              var videoUrls = [], perfUrls = [];
              function add(list, u){ if(u && typeof u==='string' && u.indexOf('http')===0) list.push(u); }
              document.querySelectorAll('video,audio').forEach(function(m){
                m.muted = true;
                add(videoUrls, m.currentSrc); add(videoUrls, m.src);
                m.querySelectorAll('source').forEach(function(s){ add(videoUrls, s.src); });
                try { if(m.preload !== 'auto') m.preload = 'metadata'; m.load(); var p = m.play(); if(p && p.catch) p.catch(function(){}); } catch(e){}
              });
              var btn = document.querySelector('.vjs-big-play-button,.jw-icon-display,.plyr__control--overlaid,.play-btn,.play-button,[class*="play-btn"],[aria-label*="play" i]');
              if(btn){ try { btn.click(); } catch(e){} }
              try {
                (performance.getEntriesByType('resource') || []).forEach(function(e){ add(perfUrls, e.name); });
              } catch(e){}
              return JSON.stringify({title: document.title || '', videoUrls: videoUrls, perfUrls: perfUrls});
            })();
        """
    }
}
