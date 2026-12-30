package com.prajwal.skylark.reader

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.prajwal.skylark.reader.BlockRules.Companion.hostOf
import com.prajwal.skylark.reader.BlockRules.Companion.isYouTube
import com.prajwal.skylark.reader.BlockRules.Companion.siteOf

private const val ALLOWED = "ads_allowed_on"

/** Empty boxes that well-known ad networks leave behind once their scripts are blocked. */
private const val HIDE_AD_SLOTS = """(() => { try {
  const sheet = new CSSStyleSheet();
  sheet.replaceSync(`ins.adsbygoogle, [id^="div-gpt-ad"], [id^="google_ads_iframe"], amp-ad, amp-embed[type="taboola"],
    [id^="taboola-"], .OUTBRAIN { display: none !important }`);
  document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
} catch (e) {} })()"""

/** One article's WebView, and what the screen around it needs to know. */
@SuppressLint("SetJavaScriptEnabled")
internal class ArticlePage(
    private val context: Context,
    start: String,
    private val fullScreen: FullScreen,
    private val prefs: SharedPreferences,
    /** Whether a video in the page may start by itself. Not while the post's own is playing above it. */
    private val mayStart: () -> Boolean,
    private val onClose: () -> Unit,
) {
    var url by mutableStateOf(secure(start)); private set
    var progress by mutableIntStateOf(0); private set
    var blocked by mutableIntStateOf(0); private set
    var failure by mutableStateOf<String?>(null); private set
    var shown by mutableStateOf(false); private set
    var web by mutableStateOf<WebView?>(null); private set
    var allowedSites by mutableStateOf(prefs.getStringSet(ALLOWED, null).orEmpty().toSet()); private set

    val host get() = hostOf(url)
    val onYouTube get() = isYouTube(host)
    val blocking get() = !onYouTube && siteOf(host) !in allowedSites

    private val blocker = AdBlocker(context)

    // Read on the WebView's request threads, where the WebView itself can't be asked.
    @Volatile private var requestPage = host
    private var upgraded: Uri? = null

    init { create() }

    private fun create() {
        shown = false
        // Fails while the phone is updating its WebView component.
        web = runCatching { WebView(context) }.onFailure { Log.w("ArticlePage", "No WebView", it) }.getOrNull()?.also(::setUp)
        if (web == null) failure = "The phone's web viewer isn't available just now." else web?.loadUrl(url)
    }

    private fun setUp(web: WebView) {
        // Without a size of its own, a web view lays pages out with no height, and anything sized to the screen vanishes.
        web.layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        web.settings.apply {
            harden()
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            // Optional, so an article still opens if the WebView claims support and then throws, as Robolectric's does.
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) runCatching { WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, true) }
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        web.setDownloadListener { link, _, _, _, _ ->
            val uri = Uri.parse(link)
            if (uri.scheme == "https" || uri.scheme == "http") context.openOutside(uri)
            // The link was to a file such as a PDF, so there is no page here to come back to.
            if (shown) web.url?.let { url = it; requestPage = host } else onClose()
        }
    }

    fun back() {
        val web = web
        if (web != null && web.canGoBack()) { failure = null; web.goBack() } else onClose()
    }

    fun retry() {
        failure = null
        // Not reload(): after a failure the WebView may still be on the page before.
        web?.loadUrl(url) ?: create()
    }

    fun toggleBlocking() {
        val site = siteOf(host)
        allowedSites = if (site in allowedSites) allowedSites - site else allowedSites + site
        prefs.edit { putStringSet(ALLOWED, allowedSites) }
        web?.reload()
    }

    fun dispose() {
        web?.dispose()
        web = null
    }

    private fun fail(message: String) {
        progress = 100
        failure = message
    }

    private fun secure(link: String) = if (link.startsWith("http://", true)) "https://" + link.substring(7) else link

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val host = request.url.host ?: return null
            if (request.isForMainFrame) {
                requestPage = host
                val link = request.url.toString()
                view.post { blocked = 0; failure = null; url = link }
                return null
            }
            val page = requestPage
            if (siteOf(page) in allowedSites) return null
            val from = request.requestHeaders.let { it["Referer"] ?: it["Origin"] }
            if (!blocker.blocks(host, page, from)) return null
            view.post { blocked++ }
            return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), "".byteInputStream())
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val link = request.url
            when (linkAction(link.scheme, request.isForMainFrame, request.hasGesture())) {
                LinkAction.IGNORE -> return true
                LinkAction.OPEN_OUTSIDE -> { context.openOutside(link); return true }
                LinkAction.LOAD -> Unit
            }
            // Android refuses unencrypted pages, so ask for the secure one. A site that sends us straight back
            // to http would loop for ever: the second time, let it fail and offer the browser.
            if (!request.isForMainFrame || link.scheme != "http" || link == upgraded) return false
            upgraded = link
            view.loadUrl(secure(link.toString()))
            return true
        }

        override fun onPageStarted(view: WebView, link: String, favicon: Bitmap?) {
            hostOf(link).ifEmpty { null }?.let { requestPage = it }
        }

        override fun onPageCommitVisible(view: WebView, link: String) {
            shown = true
            upgraded = null
            if (blocking) view.evaluateJavascript(HIDE_AD_SLOTS, null)
            view.evaluateJavascript("$KEEP_VIDEO(false)", null)
        }

        override fun onPageFinished(view: WebView, link: String) {
            // Players are often built a moment after the page is.
            for (wait in listOf(900L, 3_500L)) view.postDelayed({ if (web === view) view.evaluateJavascript("$KEEP_VIDEO(${mayStart()})", null) }, wait)
        }

        override fun doUpdateVisitedHistory(view: WebView, link: String, isReload: Boolean) {
            if (hostOf(link).isNotEmpty()) url = link
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            fail(
                when (error.errorCode) {
                    ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_IO -> "Couldn't reach ${request.url.host}. Check your connection."
                    ERROR_TIMEOUT -> "${request.url.host} took too long to answer."
                    ERROR_UNSAFE_RESOURCE -> "This page was reported as unsafe, so it wasn't opened."
                    else -> "${request.url.host} couldn't be opened here."
                },
            )
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (error.url == url) fail("The connection to $host isn't secure, so the page wasn't opened.")
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            fullScreen.exit()
            view.dispose()
            web = null
            fail("The page stopped working.")
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
        override fun onShowCustomView(view: View, callback: CustomViewCallback) = fullScreen.enter(view, callback)
        override fun onHideCustomView() = fullScreen.exit()
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
    }
}
