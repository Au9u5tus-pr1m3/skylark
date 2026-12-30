package com.prajwal.skylark

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.WebView
import androidx.test.platform.app.InstrumentationRegistry
import com.prajwal.skylark.media.VideoStage
import com.prajwal.skylark.media.playerPage
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Everything here works from outside the app, as a finger and a pair of eyes would. The usual test tools wait for the
// screen to hold still, without a time limit, and a playing video never does.

val ui get() = InstrumentationRegistry.getInstrumentation()!!

inline fun <reified A : Activity> start(): A = ui.startActivitySync(Intent(ui.targetContext, A::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as A

fun <T> onMain(block: () -> T): T { var out: Result<T>? = null; ui.runOnMainSync { out = runCatching(block) }; return out!!.getOrThrow() }

val size: Point by lazy { shell("wm size").substringAfterLast(' ').trim().split('x').let { Point(it[0].toInt(), it[1].toInt()) } }

class Item(val words: String, val box: Rect)

/** Every piece of text and every named button in view. */
fun screen(): List<Item> {
    runCatching { ui.uiAutomation.clearCache() }
    val out = mutableListOf<Item>()
    fun walk(n: AccessibilityNodeInfo?) {
        if (n == null || n.className == "android.webkit.WebView") return
        val words = (n.text ?: n.contentDescription)?.toString()
        if (words != null && n.isVisibleToUser) {
            val r = Rect().also(n::getBoundsInScreen)
            if (r.width() > 4 && r.height() > 4 && r.centerX() in 0..size.x && r.centerY() in 0..size.y) out += Item(words, r)
        }
        for (i in 0 until n.childCount) walk(n.getChild(i))
    }
    walk(ui.uiAutomation.rootInActiveWindow)
    // Something else on a slow machine has stopped answering, and Android says so on top of everything.
    val closeIt = out.firstOrNull { it.words == "Close app" || it.words == "Got it" } ?: return out
    shell("input tap ${closeIt.box.centerX()} ${closeIt.box.centerY()}")
    Thread.sleep(1200)
    return screen()
}

fun find(words: String): Item? = screen().lastOrNull { it.words == words || (words.endsWith('…') && it.words.startsWith(words.dropLast(1))) }

fun await(words: String, seconds: Int = 15): Item? {
    val end = System.currentTimeMillis() + seconds * 1000
    while (System.currentTimeMillis() < end) { find(words)?.let { return it }; Thread.sleep(250) }
    note("never saw “$words”, only: " + screen().joinToString(" | ") { it.words.take(40) })
    return null
}

fun tap(x: Int, y: Int, wait: Long = 1000) { shell("input tap $x $y"); Thread.sleep(wait) }
fun tap(words: String, wait: Long = 1000): Boolean = await(words)?.let { tap(it.box.centerX(), it.box.centerY(), wait); true } ?: false

/**
 * Positions are parts of the screen, from 0 to 1. Android's own swipe command waits for the app before every move, so on
 * a slow machine a quick one turns into a touch and a release with nothing in between. A finger doesn't wait, nor does this.
 */
fun swipe(x1: Double, y1: Double, x2: Double, y2: Double, ms: Int = 420, wait: Long = 1500) {
    val start = SystemClock.uptimeMillis()
    // Each touch carries the moment it was made, so one that is sent late still tells the truth about the finger.
    fun send(action: Int, after: Int) {
        while (SystemClock.uptimeMillis() < start + after) Thread.sleep(1)
        val part = after.toDouble() / ms
        val e = MotionEvent.obtain(start, start + after, action, (size.x * (x1 + (x2 - x1) * part)).toFloat(), (size.y * (y1 + (y2 - y1) * part)).toFloat(), 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        ui.uiAutomation.injectInputEvent(e, false)
        e.recycle()
    }
    send(MotionEvent.ACTION_DOWN, 0)
    for (after in 8 until ms step 8) send(MotionEvent.ACTION_MOVE, after)
    send(MotionEvent.ACTION_UP, ms)
    Thread.sleep(wait)
}

/** Moves a finger down the screen by whole pixels, a step at a time, and looks before letting go. */
fun <T> drag(x: Double, y: Double, step: Int, steps: Int, look: () -> T): T {
    val start = SystemClock.uptimeMillis()
    fun send(action: Int, after: Int, down: Int) {
        while (SystemClock.uptimeMillis() < start + after) Thread.sleep(1)
        val e = MotionEvent.obtain(start, start + after, action, (size.x * x).toInt().toFloat(), ((size.y * y).toInt() + down).toFloat(), 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        ui.uiAutomation.injectInputEvent(e, false)
        e.recycle()
    }
    send(MotionEvent.ACTION_DOWN, 0, 0)
    for (i in 1..steps) send(MotionEvent.ACTION_MOVE, i * 24, i * step)
    Thread.sleep(1500)
    val seen = look()
    send(MotionEvent.ACTION_UP, (SystemClock.uptimeMillis() - start).toInt() + 20, steps * step)
    Thread.sleep(1500)
    return seen
}

private val shots by lazy { File(ui.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() } }

fun picture(name: String) = File(shots, "$name.png").outputStream().use { ui.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }

fun note(line: String) = File(shots, "notes.txt").appendText(line + "\n")

fun shell(command: String): String = android.os.ParcelFileDescriptor.AutoCloseInputStream(ui.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

fun View.webViews(): List<WebView> = if (this is WebView) listOf(this) else (this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).webViews() } }.orEmpty()

fun WebView.ask(script: String): JSONObject {
    var answer = "null"
    val done = CountDownLatch(1)
    ui.runOnMainSync { evaluateJavascript(script) { answer = it; done.countDown() } }
    done.await(10, TimeUnit.SECONDS)
    return runCatching { JSONObject(JSONTokener(answer).nextValue() as String) }.getOrElse { JSONObject().put("answer", answer) }
}

/** How long the stand-in takes to fetch a video, in milliseconds. Long enough to tell it apart from a slow test machine. */
const val FETCHING = 2000

/**
 * A moving picture drawn as it plays, upright whenever [tall] says so. The emulator crashes when asked to decode a video
 * file, and this needs no decoding.
 */
const val MOVING_PICTURE = """function movingPicture(clock, tall) {
  var c = document.createElement('canvas'), g = c.getContext('2d');
  function draw() {
    var up = tall && tall(), w = up ? 360 : 640, h = up ? 640 : 360;
    if (c.width !== w || c.height !== h) { c.width = w; c.height = h; }
    var t = clock(), x = w / 2 + (w / 2 - 20) * Math.cos(t / 3), f = g.createLinearGradient(x, 0, w - x, h);
    [['0', '#1c3a5e'], ['.45', '#f2a65a'], ['.6', '#4a2c6e'], ['1', '#2f8f83']].forEach(function (s) { f.addColorStop(s[0], s[1]); });
    g.fillStyle = f; g.fillRect(0, 0, w, h); g.strokeStyle = 'rgba(255,255,255,.6)'; g.lineWidth = 3; g.strokeRect(14, 14, w - 28, h - 28);
    g.fillStyle = '#fff'; g.font = (up ? 26 : 32) + 'px sans-serif'; g.textAlign = 'center'; g.fillText('STAND-IN VIDEO  ' + t.toFixed(1) + ' s', w / 2, h / 2 + 10);
  }
  draw(); setInterval(draw, 120);
  return c.captureStream(8);
}"""

/**
 * YouTube turns test machines away, so this plays a stand-in through the app's own player page: everything except
 * YouTube's script is the real thing. Like the real one, it can play only once it has fetched what it was asked for.
 */
fun useStandInVideo() {
    val script = """<script>
        $MOVING_PICTURE
        window.YT = { Player: function (id, o) {
          var me = this, v = document.createElement('video'), vid = o.videoId, played = 0, since = 0, state = -1, fetched = 0, going = 0;
          me.at = function () { return played + (since ? (performance.now() - since) / 1000 : 0); };
          v.srcObject = movingPicture(me.at, function () { return innerHeight > innerWidth; }); v.playsInline = true; v.id = 'player'; v.style.cssText = 'display:block;width:' + o.width + ';height:' + o.height + ';object-fit:contain;background:#000';
          document.getElementById(id).replaceWith(v);
          function say(n) { state = n; if (n === 1) me.began = Date.now(); o.events.onStateChange({ data: n }); }
          function hold() { if (since) played = me.at(); since = 0; }
          function take(id) { clearTimeout(going); vid = id; played = 0; since = 0; fetched = performance.now() + $FETCHING; }
          function go() {
            clearTimeout(going);
            going = setTimeout(function () { if (v.paused) v.play(); else if (!since) { since = performance.now(); say(1); } }, Math.max(0, fetched - performance.now()));
          }
          v.onplaying = function () { if (!since) since = performance.now(); say(1); }; v.onpause = function () { hold(); say(2); };
          me.getVideoData = function () { return { video_id: vid }; };
          me.getPlayerState = function () { return state; };
          me.loadVideoById = function (n) { take(n); say(-1); say(3); go(); };
          me.cueVideoById = function (n) { take(n); v.pause(); say(5); };
          me.seekTo = function (n) { played = n; since = since ? performance.now() : 0; };
          me.end = function () { v.pause(); say(0); };
          me.stopVideo = function () { clearTimeout(going); v.pause(); played = 0; say(5); };
          me.playVideo = go; me.pauseVideo = function () { clearTimeout(going); v.pause(); };
          me.mute = function () { v.muted = true; }; me.unMute = function () { v.muted = false; };
          v.muted = !!o.playerVars.mute;
          v.onclick = function () { if (document.fullscreenElement) document.exitFullscreen(); else v.requestFullscreen(); };
          take(vid);
          setTimeout(function () { o.events.onReady(); if (o.playerVars.autoplay && state === -1) go(); }, 200);
        } };
        onYouTubeIframeAPIReady();
        </script>"""
    VideoStage.page = { id, quiet, again, wait -> playerPage(id, quiet, again, wait).replace(Regex("""<script src="https://www.youtube.com/iframe_api".*?</script>"""), Regex.escapeReplacement(script)) }
}

// In the app's own players, "on" is the one that has been told to play, and "ready" the video that the other one is holding.
private const val VIDEO = """(function () { var v = document.querySelector('video'), r = v && v.getBoundingClientRect(), p = window.player && player.at ? player : null, w = window.want;
    return JSON.stringify(v ? { top: r.top, width: r.width, height: r.height, seen: v.videoWidth, at: p ? p.at() : v.currentTime, paused: p ? p.getPlayerState() !== 1 : v.paused, muted: v.muted, id: p ? p.getVideoData().video_id : '',
      began: p && p.began || 0, on: !!(p && w && !w.wait && !w.rest), ready: p && w && w.wait ? w.id : '', page: innerHeight, scroll: scrollY } : { none: true }) })()"""

fun WebView.video() = ask(VIDEO)
