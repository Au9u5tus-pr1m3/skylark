package com.prajwal.skylark

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.platform.app.InstrumentationRegistry
import com.prajwal.skylark.media.VideoStage
import com.prajwal.skylark.media.playerPage
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

val ui get() = InstrumentationRegistry.getInstrumentation()!!

private val shots by lazy { File(ui.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() } }

fun picture(name: String) = File(shots, "$name.png").outputStream().use { ui.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }

fun note(line: String) = File(shots, "notes.txt").appendText(line + "\n")

/** A real finger, as far as Android can tell, unlike the ones Compose's tests use. */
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
