package com.prajwal.skylark.media

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.prajwal.skylark.reader.FullScreen
import com.prajwal.skylark.reader.dispose
import com.prajwal.skylark.reader.harden
import com.prajwal.skylark.reader.openOutside

/** Tells YouTube which app is showing the video. It refuses to play (error 153) without this. */
private const val APP_ORIGIN = "https://com.prajwal.skylark"

private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

internal fun isVideoId(id: String) = VIDEO_ID.matches(id)

/**
 * YouTube's own player, starting at once because the user has just tapped the video's picture.
 * YouTube's terms forbid drawing anything over it, clipping it or making it smaller than 200 x 200.
 */
@Composable
fun YouTubePlayer(videoId: String, modifier: Modifier = Modifier) = key(videoId) {
    val activity = LocalActivity.current
    val context = LocalContext.current
    var problem by remember { mutableStateOf(if (isVideoId(videoId)) null else Problem.GONE) }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val height = if (constraints.hasFixedHeight) maxHeight else max(maxWidth * 9 / 16, 200.dp)
        Surface(Modifier.fillMaxWidth().height(height), color = MaterialTheme.colorScheme.surfaceVariant) {
            when (val p = problem) {
                null -> Player(videoId, activity) { problem = it }
                else -> Message(p, onRetry = { problem = null }, onOpen = { context.openOutside(Uri.parse("https://www.youtube.com/watch?v=" + Uri.encode(videoId))) })
            }
        }
    }
}

internal enum class Problem(val text: String, val canRetry: Boolean = false) {
    GONE("This video is no longer available."),
    NOT_HERE("YouTube wouldn’t play this one here.", canRetry = true),
    FAILED("The video couldn't load.", canRetry = true);

    companion object {
        fun of(code: String?) = when (code) {
            "2", "100" -> GONE
            "101", "150", "153" -> NOT_HERE
            else -> FAILED
        }
    }
}

@Composable
private fun Player(videoId: String, activity: Activity?, onProblem: (Problem) -> Unit) {
    val context = LocalContext.current
    val fullScreen = remember { FullScreen(activity) }
    // Fails while the phone is updating its WebView component.
    val web = remember { runCatching { playerView(context, videoId, fullScreen, onProblem) }.getOrNull() }
    DisposableEffect(Unit) {
        if (web == null) onProblem(Problem.FAILED)
        onDispose { fullScreen.exit(); web?.dispose() }
    }
    if (web == null) return
    LifecycleStartEffect(web) {
        web.onResume()
        onStopOrDispose {
            web.evaluateJavascript("window.player && player.pauseVideo && player.pauseVideo()", null)
            web.onPause()
        }
    }
    BackHandler(fullScreen.active) { fullScreen.exit() }
    // Turning the phone re-lays the feed underneath, which could otherwise scroll this item away and end the video.
    val listItem = LocalPinnableContainer.current
    DisposableEffect(listItem, fullScreen.active) {
        val pin = if (fullScreen.active) listItem?.pin() else null
        onDispose { pin?.release() }
    }
    AndroidView({ web }, Modifier.fillMaxSize())
}

@SuppressLint("SetJavaScriptEnabled")
internal fun playerView(context: Context, videoId: String, fullScreen: FullScreen, onProblem: (Problem) -> Unit) = WebView(context).apply {
    settings.apply {
        harden()
        javaScriptEnabled = true
        domStorageEnabled = true
        mediaPlaybackRequiresUserGesture = false
        // Links in the player ask for a new window; onCreateWindow hands them to another app.
        setSupportMultipleWindows(true)
    }
    setBackgroundColor(android.graphics.Color.TRANSPARENT)
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val link = request.url
            if (!request.isForMainFrame) return false
            if (link.scheme == "skylark") onProblem(Problem.of(link.schemeSpecificPart)) else if (request.hasGesture()) context.openWebLink(link)
            return true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onProblem(Problem.FAILED)
            return true
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) = fullScreen.enter(view, callback)
        override fun onHideCustomView() = fullScreen.exit()
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false
            // The address is only revealed to a WebView that tries to load it.
            val catcher = WebView(context)
            catcher.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    context.openWebLink(request.url)
                    v.post { v.destroy() }
                    return true
                }
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = catcher
            resultMsg.sendToTarget()
            return true
        }
    }
    loadDataWithBaseURL(APP_ORIGIN, playerPage(videoId), "text/html", "utf-8", null)
}

private fun Context.openWebLink(uri: Uri) {
    if (uri.scheme == "https" || uri.scheme == "http") openOutside(uri)
}

internal fun playerPage(videoId: String): String {
    require(isVideoId(videoId))
    return """
        <!doctype html><html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>html, body { margin: 0; height: 100%; overflow: hidden; background: transparent } #player { display: block; width: 100%; height: 100%; border: 0 }</style>
        </head><body><div id="player"></div>
        <script>
        var player;
        function fail(code) { location.href = 'skylark:' + code; }
        function onYouTubeIframeAPIReady() {
          player = new YT.Player('player', {
            width: '100%', height: '100%', videoId: '$videoId',
            playerVars: { autoplay: 1, playsinline: 1, rel: 0, origin: '$APP_ORIGIN' },
            events: { onError: function (e) { fail(e.data); } }
          });
        }
        </script>
        <script src="https://www.youtube.com/iframe_api" onerror="fail('offline')"></script>
        </body></html>
    """.trimIndent()
}

@Composable
private fun Message(problem: Problem, onRetry: () -> Unit, onOpen: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(16.dp), Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(problem.text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(onOpen) { Text("Open in YouTube") }
            if (problem.canRetry) TextButton(onRetry) { Text("Try again") }
        }
    }
}
