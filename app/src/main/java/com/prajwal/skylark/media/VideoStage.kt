package com.prajwal.skylark.media

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.prajwal.skylark.reader.FullScreen
import com.prajwal.skylark.reader.dispose
import com.prajwal.skylark.reader.harden
import com.prajwal.skylark.reader.openOutside
import kotlin.math.abs
import kotlin.math.hypot

/** Tells YouTube which app is showing the video. It refuses to play (error 153) without this. */
private const val APP_ORIGIN = "https://com.prajwal.skylark"

/** How much of the player, from the bottom, belongs to its timeline. */
internal const val TIMELINE_DP = 72

private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

internal fun isVideoId(id: String) = VIDEO_ID.matches(id)

enum class Problem(val text: String) {
    GONE("This video is no longer available."),
    NOT_HERE("YouTube wouldn’t play this one here."),
    FAILED("The video couldn’t load.");

    companion object {
        fun of(code: String?) = when (code) {
            "2", "100" -> GONE
            "101", "150", "153" -> NOT_HERE
            else -> FAILED
        }
    }
}

/**
 * The app's one YouTube player. It sits above the feed and moves with whichever post it is playing, so a video
 * carries on without a break when it slides to the top to make room for an article.
 *
 * YouTube's terms shape it: nothing is drawn over the player, it is never smaller than 200 by 200, its ads are left
 * alone, only one video starts by itself at a time, and it stops when it is no longer on screen.
 */
@Stable
class VideoStage(private val context: Context, activity: Activity?) {
    /** The post the player belongs to just now. */
    var postId by mutableStateOf<String?>(null); private set

    /** The player has something of its own to show, so it can take the place of the still picture. */
    var showing by mutableStateOf(false); private set
    var muted by mutableStateOf(false); private set
    var problem by mutableStateOf<Problem?>(null); private set

    /** Where the post keeps its picture while the post is at rest, and how far the post has been swiped from there. */
    var slot by mutableStateOf(Rect.Zero)
    var shift by mutableStateOf<() -> Offset>({ Offset.Zero })

    internal var frame by mutableStateOf<View?>(null); private set
    internal val fullScreen = FullScreen(activity)

    internal var web: WebView? = null; private set
    private var videoId: String? = null
    private var again = false
    private var stuck = false
    private var playing = false
    private var resume = false
    private var lastHeard = -60_000L
    private var wantsSound: Boolean? = null
    private val later = Handler(Looper.getMainLooper())

    /** @param again whether it starts over when it ends, as Shorts do. */
    fun play(postId: String, videoId: String, again: Boolean = false) {
        if (this.postId == postId && this.videoId == videoId && problem == null) return
        if (!isVideoId(videoId)) return
        // A player that never got going won't by itself.
        if (stuck) tearDown()
        muted = shouldBeQuiet()
        this.postId = postId
        this.videoId = videoId
        this.again = again
        showing = false
        problem = null
        val web = web
        if (web != null) web.evaluateJavascript("show('$videoId', $muted, $again)", null) else create(videoId)
        // Whatever goes wrong, never leave someone looking at an empty box.
        later.removeCallbacksAndMessages(null)
        later.postDelayed({ if (!showing && problem == null) fail(Problem.FAILED) }, 15_000)
    }

    fun stop() {
        if (postId == null) return
        later.removeCallbacksAndMessages(null)
        fullScreen.exit()
        web?.evaluateJavascript("rest()", null)
        postId = null
        videoId = null
        showing = false
        problem = null
        heardPlaying(false)
    }

    fun retry() {
        val post = postId ?: return
        val video = videoId ?: return
        tearDown()
        postId = null
        play(post, video, again)
    }

    fun toggleSound() {
        muted = !muted
        wantsSound = !muted
        web?.evaluateJavascript("quiet($muted)", null)
    }

    internal fun onStart() {
        web?.onResume()
        if (resume && postId != null) web?.evaluateJavascript("player && player.playVideo && player.playVideo()", null)
        resume = false
    }

    internal fun onStop() {
        resume = playing
        web?.evaluateJavascript("player && player.pauseVideo && player.pauseVideo()", null)
        web?.onPause()
    }

    fun dispose() {
        stop()
        tearDown()
    }

    private fun tearDown() {
        stuck = false
        fullScreen.exit()
        frame = null
        web?.dispose()
        web = null
    }

    private fun fail(why: Problem) {
        problem = why
        showing = false
        stuck = why == Problem.FAILED
        // Should it come to life after all, it must not play where nobody can see it.
        web?.evaluateJavascript("rest()", null)
        fullScreen.exit()
        heardPlaying(false)
    }

    private fun heardPlaying(now: Boolean) {
        if (playing || now) lastHeard = SystemClock.elapsedRealtime()
        playing = now
        web?.keepScreenOn = now
    }

    /** Starts silently when the phone is on silent or something else is playing, as other apps with videos do. */
    private fun shouldBeQuiet(): Boolean {
        wantsSound?.let { return !it }
        // Straight after another video the phone still counts that one as music, so go on as before.
        if (playing || SystemClock.elapsedRealtime() - lastHeard < 20_000) return muted
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        return audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.isMusicActive
    }

    /** What the player's page reports: "ready", "blocked", "error 150", or "state 1 <video>". */
    private fun heard(message: String) {
        val words = message.split(' ')
        if (postId == null || problem != null) return
        when (words[0]) {
            "ready", "blocked" -> showing = true
            "error" -> fail(Problem.of(words.getOrNull(1)))
            "state" -> {
                val about = words.getOrNull(2)
                // The last video's farewell can arrive after the next one has been asked for.
                if (!about.isNullOrEmpty() && about != videoId) return
                showing = true
                heardPlaying(words.getOrNull(1) == "1" || words.getOrNull(1) == "3")
            }
        }
    }

    private fun create(videoId: String) {
        // Fails while the phone is updating its web viewer.
        val made = runCatching { WebView(context).also(::setUp) }.onFailure { Log.w("VideoStage", "No WebView", it) }.getOrNull() ?: return fail(Problem.FAILED)
        web = made
        frame = SwipeThrough(context).apply {
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            addView(made, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        made.loadDataWithBaseURL(APP_ORIGIN, page(videoId, muted, again), "text/html", "utf-8", null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setUp(web: WebView) {
        // Without a size of its own, a web view lays its page out with no height, and the video plays unseen.
        web.layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        web.settings.apply {
            harden()
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            // Links in the player ask for a new window; onCreateWindow hands them to another app.
            setSupportMultipleWindows(true)
        }
        web.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        // Only this page may speak through it, not YouTube's frame inside.
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
                WebViewCompat.addWebMessageListener(web, "skylark", setOf(APP_ORIGIN)) { _, message, _, main, _ -> if (main) heard(message.data.orEmpty()) }
        }.onFailure { Log.w("VideoStage", "No message listener", it) }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val link = request.url
                if (!request.isForMainFrame) return false
                if (link.scheme == "skylark") heard(Uri.decode(link.schemeSpecificPart)) else if (request.hasGesture()) openWebLink(link)
                return true
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                tearDown()
                if (postId != null) fail(Problem.FAILED)
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) = fullScreen.enter(view, callback)
            override fun onHideCustomView() = fullScreen.exit()
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (!isUserGesture) return false
                // The address is only revealed to a WebView that tries to load it.
                val catcher = WebView(context)
                catcher.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                        openWebLink(request.url)
                        v.post { v.destroy() }
                        return true
                    }
                }
                (resultMsg.obj as WebView.WebViewTransport).webView = catcher
                resultMsg.sendToTarget()
                return true
            }
        }
    }

    private fun openWebLink(uri: Uri) {
        if (uri.scheme == "https" || uri.scheme == "http") context.openOutside(uri)
    }

    @androidx.annotation.VisibleForTesting internal fun pretendShowing() { showing = true }

    internal companion object {
        /** Swapped in tests, as YouTube won't play on test machines. */
        var page: (String, Boolean, Boolean) -> String = ::playerPage
    }
}

internal fun playerPage(videoId: String, quiet: Boolean, again: Boolean): String {
    require(isVideoId(videoId))
    return """
        <!doctype html><html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>html, body { margin: 0; height: 100%; overflow: hidden; background: transparent } #player { display: block; width: 100%; height: 100%; border: 0 }</style>
        </head><body><div id="player"></div>
        <script>
        var player, up = false, rounds = 0, want = { id: '$videoId', quiet: $quiet, again: $again };
        function tell(s) { if (window.skylark) skylark.postMessage(s); else location.href = 'skylark:' + encodeURIComponent(s); }
        function now() { try { return player.getVideoData().video_id || ''; } catch (e) { return ''; } }
        function onYouTubeIframeAPIReady() {
          if (!want) want = { id: '$videoId', quiet: true, rest: true };
          var first = want.id;
          player = new YT.Player('player', {
            width: '100%', height: '100%', videoId: first,
            playerVars: { autoplay: want.rest ? 0 : 1, playsinline: 1, rel: 0, mute: want.quiet ? 1 : 0, origin: '$APP_ORIGIN' },
            events: {
              onReady: function () {
                up = true;
                if (!want || want.rest) player.stopVideo();
                else if (want.id !== first) show(want.id, want.quiet, want.again);
                else tell('ready');
              },
              onStateChange: function (e) {
                // Over and over, but not for ever, or a phone left lying on a Short would never go to sleep.
                if (e.data === 0 && want && want.again && (now() || want.id) === want.id && ++rounds < 12) { player.seekTo(0, true); player.playVideo(); }
                else tell('state ' + e.data + ' ' + now());
              },
              onAutoplayBlocked: function () { tell('blocked'); },
              onError: function (e) { tell('error ' + e.data); }
            }
          });
        }
        function show(id, silent, again) {
          want = { id: id, quiet: silent, again: again };
          rounds = 0;
          if (!up) return;
          quiet(silent);
          player.loadVideoById(id);
        }
        function quiet(silent) { if (want) want.quiet = silent; if (up) { if (silent) player.mute(); else player.unMute(); } }
        function rest() { want = null; if (up) player.stopVideo(); }
        </script>
        <script src="https://www.youtube.com/iframe_api" onerror="tell('error offline')"></script>
        </body></html>
    """.trimIndent()
}

/**
 * Lets a swipe that starts on the video move the feed, up and down or on to another topic. Only a sideways drag along the
 * bottom, where the player has its timeline, stays with the player. A page may not claim a gesture by itself.
 */
private class SwipeThrough(context: Context) : FrameLayout(context) {
    private val enough = ViewConfiguration.get(context).scaledTouchSlop / 2f
    private val timeline = TIMELINE_DP * resources.displayMetrics.density
    private var x = 0f
    private var y = 0f
    private var decided = false

    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) = Unit

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x = event.x; y = event.y; decided = false }
            MotionEvent.ACTION_MOVE -> if (!decided && hypot(event.x - x, event.y - y) > enough) {
                decided = true
                if (y > height - timeline && abs(event.x - x) > abs(event.y - y)) super.requestDisallowInterceptTouchEvent(true)
            }
            // A page takes any touch it saw no movement in for a tap, even one that was let go somewhere else.
            MotionEvent.ACTION_UP -> if (!decided && hypot(event.x - x, event.y - y) > enough) event.action = MotionEvent.ACTION_CANCEL
        }
        return super.dispatchTouchEvent(event)
    }
}
