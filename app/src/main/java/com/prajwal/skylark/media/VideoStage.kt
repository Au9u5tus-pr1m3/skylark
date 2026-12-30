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
 * Plays the YouTube videos. They sit above the feed and move with whichever post they belong to, so a video carries on
 * without a break when it slides to the top to make room for an article.
 *
 * There are two players: while one plays, the other gets the next video ready, short of playing it. That way a swipe
 * brings up a video that is about to move instead of one that has yet to be fetched.
 *
 * YouTube's terms shape it: nothing is drawn over a player, none is ever smaller than 200 by 200, their ads are left
 * alone, only one plays at a time, it starts by itself only once more than half of it is in view, and it stops when it
 * is no longer on screen.
 */
@Stable
class VideoStage(private val context: Context, activity: Activity?) {
    /** The post whose video is on just now. */
    var postId by mutableStateOf<String?>(null); private set

    /** The player has something of its own to show, so it can take the place of the still picture. */
    var showing by mutableStateOf(false); private set
    var muted by mutableStateOf(false); private set
    var problem by mutableStateOf<Problem?>(null); private set

    internal val decks = listOf(Deck(), Deck())
    private var on by mutableStateOf(decks[0])

    /** Where the post keeps its picture while the post is at rest, and how far the post has been swiped from there. */
    val slot get() = on.slot
    var shift by mutableStateOf<() -> Offset>({ Offset.Zero })

    internal val frame get() = on.frame
    internal val fullScreen = FullScreen(activity)

    private var playing = false
    private var away = false
    private var lastHeard = -60_000L
    private var wantsSound: Boolean? = null
    private val later = Handler(Looper.getMainLooper())

    internal fun isOn(deck: Deck) = deck === on && postId != null

    /** Tells the player that has this post's video, if one does, where on the page it belongs. */
    fun settle(postId: String, place: Rect) { decks.find { it.postId == postId }?.slot = place }

    /** Whether a player has this post's video, playing or ready to. */
    fun has(postId: String) = decks.any { it.postId == postId }

    /** @param again whether it starts over when it ends, as Shorts do. */
    fun play(postId: String, videoId: String, again: Boolean = false) {
        if (this.postId == postId && on.videoId == videoId && problem == null) return
        if (!isVideoId(videoId)) return
        muted = shouldBeQuiet()
        val ready = decks.find { it.postId == postId && it.videoId == videoId }
        if (ready != null && ready !== on) {
            on.rest()
            on = ready
        }
        later.removeCallbacksAndMessages(null)
        this.postId = postId
        showing = false
        problem = null
        // What went wrong while it was getting ready won't be said again. A failed connection is worth another try.
        ready?.trouble?.let { if (it != Problem.FAILED) return fail(it) }
        if (on.start(postId, videoId, again, muted)) showSoon()
        // Whatever goes wrong, never leave someone looking at an empty box.
        later.postDelayed({ if (!showing && problem == null) fail(Problem.FAILED) }, 15_000)
    }

    /** Gets a video ready to play in the player that isn't playing. */
    fun prepare(postId: String, videoId: String, again: Boolean = false) {
        if (!isVideoId(videoId) || decks.any { it.postId == postId && it.videoId == videoId }) return
        val spare = if (this.postId == null) decks.find { it.web != null && it.postId == null } ?: on else decks.first { it !== on }
        if (spare.slot.isEmpty) spare.slot = on.slot
        spare.prepare(postId, videoId, again)
    }

    fun stop() {
        if (postId == null) return
        later.removeCallbacksAndMessages(null)
        fullScreen.exit()
        on.rest()
        postId = null
        showing = false
        problem = null
        heardPlaying(false)
    }

    fun retry() {
        val post = postId ?: return
        val video = on.videoId ?: return
        val again = on.again
        on.tearDown()
        postId = null
        play(post, video, again)
    }

    fun toggleSound() {
        muted = !muted
        wantsSound = !muted
        on.tell("quiet($muted)")
    }

    internal fun onStart() {
        away = false
        decks.forEach { it.web?.onResume(); it.tell("back()") }
    }

    /** What plays is paused, and so is anything that only gets going after this. */
    internal fun onStop() {
        away = true
        decks.forEach { it.tell("leave()"); it.web?.onPause() }
    }

    fun dispose() {
        stop()
        decks.forEach { it.tearDown() }
    }

    private fun fail(why: Problem) {
        problem = why
        showing = false
        if (why == Problem.FAILED) on.stuck = true
        on.waiting = false
        // Should it come to life after all, it must not play where nobody can see it.
        on.tell("rest()")
        fullScreen.exit()
        heardPlaying(false)
    }

    private fun heardPlaying(now: Boolean) {
        if (playing || now) lastHeard = SystemClock.elapsedRealtime()
        playing = now
        decks.forEach { it.web?.keepScreenOn = now && it === on }
    }

    /** Starts silently when the phone is on silent or something else is playing, as other apps with videos do. */
    private fun shouldBeQuiet(): Boolean {
        wantsSound?.let { return !it }
        // Straight after another video the phone still counts that one as music, so go on as before.
        if (playing || SystemClock.elapsedRealtime() - lastHeard < 20_000) return muted
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        return audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.isMusicActive
    }

    /** What a player's page reports: "hello", "ready", "blocked", "error 150", or "state 1 <video>". */
    internal fun heard(deck: Deck, message: String) {
        val words = message.split(' ')
        val wrong = if (words[0] == "error") Problem.of(words.getOrNull(1)) else null
        when {
            words[0] == "hello" -> deck.awake()
            words[0] == "ready" -> deck.up = true
            wrong == Problem.FAILED -> deck.stuck = true
        }
        if (!isOn(deck)) {
            if (deck.waiting && wrong != null) deck.trouble = wrong
            return
        }
        if (problem != null) return
        when (words[0]) {
            "blocked" -> showing = true
            "ready" -> showSoon()
            "error" -> fail(wrong!!)
            "state" -> {
                val about = words.getOrNull(2)
                // The last video's farewell can arrive after the next one has been asked for.
                if (!about.isNullOrEmpty() && about != deck.videoId) return
                val state = words.getOrNull(1)
                // The still picture stays until there is a moving one to take its place.
                if (state == "1") showing = true else showSoon()
                heardPlaying(state == "1" || state == "3")
            }
        }
    }

    /** An advert or a slow connection has to be seen for what it is, so the still picture never stays for long. */
    private fun showSoon() { if (!showing) later.postDelayed({ if (postId != null && problem == null) showing = true }, 900) }

    /** One player, in a web page of its own. */
    @Stable
    internal inner class Deck {
        /** The post whose video it has, and where on the page that belongs. */
        var postId by mutableStateOf<String?>(null); private set
        var slot by mutableStateOf(Rect.Zero)
        var frame by mutableStateOf<View?>(null); private set
        var web: WebView? = null; private set
        var videoId: String? = null; private set
        var again = false; private set

        /** It has its video, and holds it until told to play. If something goes wrong meanwhile, that is remembered. */
        var waiting = false
        var trouble: Problem? = null

        /** Its page has said that it can play. */
        var up = false

        /** Its page never got going, and won't by itself. */
        var stuck = false

        /** Things said before the page had woken up, when it would not have heard them. */
        private var unheard: MutableList<String>? = null

        /** Returns whether all it still had to do was play. */
        fun start(postId: String, videoId: String, again: Boolean, quiet: Boolean): Boolean {
            if (stuck) tearDown()
            val ready = waiting && this.videoId == videoId
            take(postId, videoId, again, wait = false)
            when {
                web == null -> create(quiet)
                ready -> tell("go($quiet)")
                else -> tell("show('$videoId', $quiet, $again)")
            }
            return ready && up
        }

        fun prepare(postId: String, videoId: String, again: Boolean) {
            if (stuck) tearDown()
            take(postId, videoId, again, wait = true)
            if (web == null) create(quiet = false) else tell("cue('$videoId', $again)")
        }

        private fun take(postId: String?, videoId: String?, again: Boolean, wait: Boolean) {
            this.postId = postId
            this.videoId = videoId
            this.again = again
            waiting = wait
            trouble = null
        }

        fun rest() {
            take(null, null, again = false, wait = false)
            tell("rest()")
        }

        fun tell(script: String) { unheard?.add(script) ?: web?.evaluateJavascript(script, null) }

        fun awake() { val said = unheard ?: return; unheard = null; said.forEach { web?.evaluateJavascript(it, null) } }

        fun tearDown() {
            if (this === on) fullScreen.exit()
            take(postId, null, again, wait = false)
            stuck = false
            up = false
            unheard = null
            frame = null
            web?.dispose()
            web = null
        }

        private fun create(quiet: Boolean) {
            val video = videoId ?: return
            // Fails while the phone is updating its web viewer.
            val made = runCatching { WebView(context).also(::setUp) }.onFailure { Log.w("VideoStage", "No WebView", it) }.getOrNull()
                ?: return if (this === on && this@VideoStage.postId != null) fail(Problem.FAILED) else trouble = Problem.FAILED
            web = made
            unheard = mutableListOf()
            frame = SwipeThrough(context).apply {
                layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                addView(made, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }
            if (away) tell("leave()")
            made.loadDataWithBaseURL(APP_ORIGIN, page(video, quiet, again, waiting), "text/html", "utf-8", null)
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
                    WebViewCompat.addWebMessageListener(web, "skylark", setOf(APP_ORIGIN)) { _, message, _, main, _ -> if (main) heard(this, message.data.orEmpty()) }
            }.onFailure { Log.w("VideoStage", "No message listener", it) }
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val link = request.url
                    if (!request.isForMainFrame) return false
                    if (link.scheme == "skylark") heard(this@Deck, Uri.decode(link.schemeSpecificPart)) else if (request.hasGesture()) openWebLink(link)
                    return true
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    val watched = isOn(this@Deck)
                    val video = videoId
                    tearDown()
                    if (watched) { videoId = video; fail(Problem.FAILED) } else postId = null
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
    }

    private fun openWebLink(uri: Uri) {
        if (uri.scheme == "https" || uri.scheme == "http") context.openOutside(uri)
    }

    @androidx.annotation.VisibleForTesting internal fun pretendShowing() { showing = true }

    internal companion object {
        /** Swapped in tests, as YouTube won't play on test machines. */
        var page: (String, Boolean, Boolean, Boolean) -> String = ::playerPage
    }
}

/** @param wait whether to get the video ready but leave it at that until told to go. */
internal fun playerPage(videoId: String, quiet: Boolean, again: Boolean, wait: Boolean): String {
    require(isVideoId(videoId))
    return """
        <!doctype html><html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>html, body { margin: 0; height: 100%; overflow: hidden; background: transparent } #player { display: block; width: 100%; height: 100%; border: 0 }</style>
        </head><body><div id="player"></div>
        <script>
        var player, up = false, away = false, held = false, rounds = 0, want = { id: '$videoId', quiet: $quiet, again: $again, wait: $wait };
        function tell(s) { if (window.skylark) skylark.postMessage(s); else location.href = 'skylark:' + encodeURIComponent(s); }
        function now() { try { return player.getVideoData().video_id || ''; } catch (e) { return ''; } }
        function onYouTubeIframeAPIReady() {
          if (!want) want = { id: '$videoId', quiet: true, rest: true };
          var first = want.id, still = want.wait || want.rest;
          player = new YT.Player('player', {
            width: '100%', height: '100%', videoId: first,
            playerVars: { autoplay: still ? 0 : 1, playsinline: 1, rel: 0, mute: want.quiet ? 1 : 0, origin: '$APP_ORIGIN' },
            events: {
              onReady: function () {
                // Much can have been asked of it since it was made.
                up = true;
                if (!want || want.rest) return player.stopVideo();
                if (want.wait) { if (want.id !== first || !still) player.cueVideoById(want.id); }
                else if (want.id !== first) show(want.id, want.quiet, want.again);
                else if (still) go(want.quiet);
                else quiet(want.quiet);
                tell('ready');
              },
              onStateChange: function (e) {
                // Whatever starts that was not meant to, or not yet, is stopped again.
                var meant = !!want && !want.wait && !want.rest;
                if (e.data === 1 && (away || !meant)) { held = meant; return player.pauseVideo(); }
                // Over and over, but not for ever, or a phone left lying on a Short would never go to sleep.
                if (e.data === 0 && want && want.again && (now() || want.id) === want.id && ++rounds < 12) { player.seekTo(0, true); player.playVideo(); }
                else tell('state ' + e.data + ' ' + now());
              },
              onAutoplayBlocked: function () { tell('blocked'); },
              onError: function (e) { tell('error ' + e.data); }
            }
          });
        }
        // Has a video ready without playing it, and then plays it.
        function cue(id, again) {
          want = { id: id, quiet: false, again: again, wait: true };
          held = false;
          if (up) player.cueVideoById(id);
        }
        function go(silent) {
          if (!want) return;
          want.wait = held = false;
          rounds = 0;
          quiet(silent);
          if (up) player.playVideo();
        }
        function show(id, silent, again) {
          want = { id: id, quiet: silent, again: again };
          held = false;
          rounds = 0;
          if (!up) return;
          quiet(silent);
          player.loadVideoById(id);
        }
        function quiet(silent) { if (want) want.quiet = silent; if (up) { if (silent) player.mute(); else player.unMute(); } }
        function rest() { want = null; held = false; if (up) player.stopVideo(); }
        // Nothing plays while the app is not on screen. What was playing goes on when it is back.
        function leave() {
          away = true;
          if (up && want && !want.wait && (player.getPlayerState() === 1 || player.getPlayerState() === 3)) { held = true; player.pauseVideo(); }
        }
        function back() {
          away = false;
          if (held && up) player.playVideo();
          held = false;
        }
        tell('hello');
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
