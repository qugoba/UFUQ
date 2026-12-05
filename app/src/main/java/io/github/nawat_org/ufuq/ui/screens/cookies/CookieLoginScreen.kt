package io.github.nawat_org.ufuq.ui.screens.cookies

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.data.cookies.Cookie
import io.github.nawat_org.ufuq.data.cookies.NetscapeCookies
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme
import kotlinx.coroutines.launch

/**
 * The opt-in login (SPEC §6F.1): the only WebView in the app (CLAUDE.md rule 1). It shows the
 * site's own login page; "Done" reads the cookies for [site]'s addresses and saves them. The WebView
 * exists only on this screen and is destroyed when it closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CookieLoginRoute(
    site: LoginSite,
    onClose: () -> Unit,
    onSaved: (site: String) -> Unit,
    viewModel: CookiesViewModel = hiltViewModel(),
) {
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                destroy()
            }
            webView = null
            CookieManager.getInstance().flush()
        }
    }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    fun done() {
        val found = readCookies(site)
        if (found.isEmpty()) {
            scope.launch { snackbar.showSnackbar(resources.getString(R.string.cookies_login_none)) }
        } else {
            viewModel.saveLogin(site.site, found) { onSaved(site.site) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(R.string.cookies_login_title, site.label),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // The page's real host, so the user can see where they type their password.
                        host?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_cancel))
                    }
                },
                actions = { TextButton(onClick = ::done) { Text(stringResource(R.string.cookies_login_done)) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar, modifier = Modifier.navigationBarsPadding()) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).navigationBarsPadding()) {
            AndroidView(
                factory = { viewContext ->
                    createLoginWebView(
                        viewContext,
                        onPage = { url, loading ->
                            host = runCatching { java.net.URI(url).host }.getOrNull()
                            if (loading) progress = 10
                        },
                        onProgress = { progress = it },
                        onHistory = { canGoBack = it },
                    ).also {
                        webView = it
                        it.loadUrl(site.loginUrl)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(UfuqTheme.dimens.progressHeight),
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled") // Login pages need JavaScript; nothing of ours is exposed to it.
private fun createLoginWebView(
    context: android.content.Context,
    onPage: (url: String, loading: Boolean) -> Unit,
    onProgress: (Int) -> Unit,
    onHistory: (canGoBack: Boolean) -> Unit,
): WebView = WebView(context).apply {
    val view = this
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        setSupportMultipleWindows(false)
        // Sites block logins from embedded browsers; Chrome's own user agent lets them through.
        userAgentString = chromeUserAgent(WebSettings.getDefaultUserAgent(context))
    }
    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        // Google's login sets cookies for other Google domains along the way.
        setAcceptThirdPartyCookies(view, true)
    }
    webChromeClient = object : android.webkit.WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(newProgress)
    }
    webViewClient = object : WebViewClient() {
        // Only web pages: no intent:, file: or app links leave this screen.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            return scheme != "https" && scheme != "http"
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = onPage(url, true)

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            onPage(url, false)
            onHistory(view.canGoBack())
        }
    }
}

/** WebView's user agent without the parts that mark it as an embedded browser ("; wv", "Version/4.0"). */
internal fun chromeUserAgent(default: String): String =
    default.replace("; wv)", ")").replace(Regex("""Version/\S+\s"""), "").trim()

/**
 * The cookies of [site]'s addresses, first address first when names repeat (SPEC §6F.1). WebView
 * gives only names and values, so each gets `.site`, path `/`, secure and a year's expiry.
 */
private fun readCookies(site: LoginSite): List<Cookie> {
    val manager = CookieManager.getInstance()
    val nowSeconds = System.currentTimeMillis() / 1000
    val byName = LinkedHashMap<String, Cookie>()
    site.cookieUrls.forEach { url ->
        NetscapeCookies.fromCookieHeader(manager.getCookie(url), site.site, nowSeconds).forEach { cookie ->
            byName.putIfAbsent(cookie.name, cookie)
        }
    }
    return byName.values.toList()
}
