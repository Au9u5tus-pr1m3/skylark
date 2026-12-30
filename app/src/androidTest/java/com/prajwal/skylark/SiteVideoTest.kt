package com.prajwal.skylark

import android.content.Context
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prajwal.skylark.reader.ArticlePage
import com.prajwal.skylark.reader.FullScreen
import com.prajwal.skylark.reader.KEEP_VIDEO
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A website's own video starts by itself in the reader and stays in view as the page is read. */
@RunWith(AndroidJUnit4::class)
class SiteVideoTest {
    private lateinit var page: ArticlePage
    private lateinit var host: ComponentActivity

    @After fun close() { ui.runOnMainSync { page.dispose(); host.finish() }; Thread.sleep(1000) }

    @Test(timeout = 180_000) fun stays() {
        host = start()
        ui.runOnMainSync {
            page = ArticlePage(host, "https://example.com/", FullScreen(host), host.getSharedPreferences("test", Context.MODE_PRIVATE), { true }) {}
            host.setContentView(FrameLayout(host).apply { setPadding(0, 120, 0, 0); addView(page.web) })
        }
        for (i in 0..160) { if (page.shown) break; Thread.sleep(250) }
        Thread.sleep(4500)
        val web = page.web!!
        web.ask("""(function () {
          document.body.style.cssText = 'margin:0;font:18px/1.6 sans-serif;max-width:none;width:auto';
          document.body.innerHTML = '<article><h1 style="padding:16px">A story with a video in it</h1><p style="padding:0 16px">The first lines come before it.</p><div style="position:relative;overflow:hidden;transform:translateZ(0)"><video controls playsinline style="width:100%;display:block"></video></div>'
            + Array(40).fill('<p style="padding:0 16px">More of the story, so that there is something to read while the video plays on above.</p>').join('') + '</article>';
          $MOVING_PICTURE
          document.querySelector('video').srcObject = movingPicture(function () { return performance.now() / 1000; });
          return '{}'; })()""")
        Thread.sleep(1200)
        web.ask("(function () { ($KEEP_VIDEO)(true); return '{}'; })()")
        Thread.sleep(2500)
        val start = web.video(); note("site video: $start"); picture("20-site-video")
        web.ask("(function () { scrollTo(0, 1600); return '{}'; })()")
        Thread.sleep(2500)
        val read = web.video(); note("site video, reading on: $read"); picture("21-site-video-reading")
        web.ask("(function () { scrollTo(0, 0); return '{}'; })()")
        Thread.sleep(1500)
        val home = web.video(); note("site video, back at the top: $home"); picture("22-site-video-back")
        assertTrue("starts by itself", !start.getBoolean("paused") && start.getDouble("at") > 0)
        assertEquals("stays in view", 0.0, read.getDouble("top"), 2.0)
        assertTrue("still scrolled", read.getDouble("scroll") > 1000)
        assertTrue("still playing", !read.getBoolean("paused") && read.getDouble("at") > start.getDouble("at"))
        assertTrue("goes back to its place", home.getDouble("top") > 60)
    }
}
