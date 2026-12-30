package com.prajwal.skylark

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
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
    return out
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

/** Positions are parts of the screen, from 0 to 1. Not too fast: on a busy emulator a quick one arrives as a touch and a release with nothing in between. */
fun swipe(x1: Double, y1: Double, x2: Double, y2: Double, ms: Int = 420, wait: Long = 1500) {
    shell("input swipe ${(size.x * x1).toInt()} ${(size.y * y1).toInt()} ${(size.x * x2).toInt()} ${(size.y * y2).toInt()} $ms")
    Thread.sleep(wait)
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

val clip by lazy { "data:video/webm;base64," + android.util.Base64.encodeToString(ui.context.assets.open("clip.webm").readBytes(), android.util.Base64.NO_WRAP) }

/**
 * YouTube turns test machines away, so this plays a local clip through the app's own player page: everything except
 * YouTube's script is the real thing.
 */
fun useStandInVideo() {
    val script = """<script>
        window.YT = { Player: function (id, o) {
          var me = this, v = document.createElement('video'), vid = o.videoId;
          v.src = '$clip'; v.playsInline = true; v.id = 'player'; v.style.cssText = 'display:block;width:' + o.width + ';height:' + o.height + ';object-fit:contain;background:#000';
          document.getElementById(id).replaceWith(v);
          function say(n) { o.events.onStateChange({ data: n }); }
          v.onplaying = function () { say(1); }; v.onpause = function () { say(2); };
          me.getVideoData = function () { return { video_id: vid }; };
          me.loadVideoById = function (n) { vid = n; v.currentTime = 0; say(-1); v.play(); };
          me.stopVideo = function () { v.pause(); v.currentTime = 0; say(5); };
          me.playVideo = function () { v.play(); }; me.pauseVideo = function () { v.pause(); };
          me.mute = function () { v.muted = true; }; me.unMute = function () { v.muted = false; };
          v.muted = !!o.playerVars.mute;
          setTimeout(function () { o.events.onReady(); if (o.playerVars.autoplay) v.play(); }, 200);
        } };
        onYouTubeIframeAPIReady();
        </script>"""
    VideoStage.page = { id, quiet -> playerPage(id, quiet).replace(Regex("""<script src="https://www.youtube.com/iframe_api".*?</script>"""), Regex.escapeReplacement(script)) }
}

private const val VIDEO = """(function () { var v = document.querySelector('video'), r = v && v.getBoundingClientRect();
    return JSON.stringify(v ? { top: r.top, width: r.width, height: r.height, seen: v.videoWidth, at: v.currentTime, paused: v.paused, muted: v.muted, id: window.player ? player.getVideoData().video_id : '', page: innerHeight, scroll: scrollY } : { none: true }) })()"""

fun WebView.video() = ask(VIDEO)
