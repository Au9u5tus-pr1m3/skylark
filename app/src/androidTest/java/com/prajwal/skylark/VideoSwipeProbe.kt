package com.prajwal.skylark

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prajwal.skylark.media.SwipeThrough
import com.prajwal.skylark.ui.oneAtATime
import org.junit.Test
import org.junit.runner.RunWith

/** Finding out why a swipe that starts on a web page does not move the feed on a real Android. */
@RunWith(AndroidJUnit4::class)
class VideoSwipeProbe {
    private val log = StringBuilder()
    private fun name(a: Int) = when (a) { 0 -> "DOWN"; 1 -> "UP"; 2 -> "move"; 3 -> "CANCEL"; else -> "$a" }

    private inner class Logged(c: Context, quiet: Boolean) : FrameLayout(c) {
        init { if (quiet) isClickable = false }
        override fun dispatchTouchEvent(e: MotionEvent): Boolean { val r = super.dispatchTouchEvent(e); log.append(" view:${name(e.actionMasked)}@${e.y.toInt()}=${if (r) 1 else 0}"); return r }
        override fun requestDisallowInterceptTouchEvent(d: Boolean) { log.append(" DISALLOW($d)"); super.requestDisallowInterceptTouchEvent(d) }
    }

    private fun web(c: Context) = WebView(c).apply { settings.javaScriptEnabled = true; loadDataWithBaseURL("https://example.com", "<!doctype html><meta name=viewport content='width=device-width'><style>html,body{margin:0;height:100%;overflow:hidden;background:#246}</style><body>", "text/html", "utf-8", null) }

    private fun run(what: String, inner: (Context) -> View) {
        lateinit var pager: PagerState
        val host = start<ComponentActivity>()
        ui.runOnMainSync {
            val view = inner(host)
            host.setContent {
                pager = rememberPagerState { 8 }
                Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Final); val c = e.changes.first(); log.append(" [${if (c.pressed) "" else "up "}${c.position.y.toInt()}${if (c.isConsumed) "*" else ""}]") } }
                }) {
                    VerticalPager(pager, Modifier.fillMaxSize(), flingBehavior = oneAtATime(pager)) { Box(Modifier.fillMaxSize().background(if (it % 2 == 0) Color.LightGray else Color.Gray)) }
                    Box(Modifier.offset(y = 190.dp).fillMaxWidth().height(232.dp).scrollable(pager, Orientation.Vertical, reverseDirection = true, flingBehavior = oneAtATime(pager))) { AndroidView({ view }, Modifier.fillMaxSize()) }
                }
            }
        }
        Thread.sleep(3500)
        for (ms in listOf(150, 420, 900)) {
            log.clear(); val from = onMain { pager.currentPage }
            shell("input swipe ${size.x / 2} ${(size.y * .39).toInt()} ${size.x / 2} ${(size.y * .1).toInt()} $ms"); Thread.sleep(3000)
            note("PROBE $what ${ms}ms: page $from -> ${onMain { pager.currentPage }} | ${log.toString().take(900)}")
        }
        ui.runOnMainSync { host.finish() }; Thread.sleep(1200)
    }

    @Test(timeout = 300_000) fun probe() {
        run("web page in SwipeThrough") { c -> Logged(c, false).apply { addView(SwipeThrough(c).apply { addView(web(c), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) } }
        run("plain web page") { c -> Logged(c, false).apply { addView(web(c), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) } }
        run("view that claims touches") { c -> Logged(c, false).apply { addView(object : View(c) { override fun onTouchEvent(e: MotionEvent) = true }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) } }
        run("view that ignores touches") { c -> Logged(c, true).apply { addView(View(c), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) } }
    }
}
