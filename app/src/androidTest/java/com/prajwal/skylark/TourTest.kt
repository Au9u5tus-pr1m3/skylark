package com.prajwal.skylark

import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.ui.FeedViewModel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Walks through the installed app on an emulator with live sources, taking a picture of each step. */
@RunWith(AndroidJUnit4::class)
class TourTest {
    private lateinit var app: MainActivity
    private val wrong = mutableListOf<String>()

    @Before fun open() { useStandInVideo(); app = start() }
    @After fun close() { ui.runOnMainSync { app.finish() }; Thread.sleep(1500) }

    /** Waits for something to become true, as a slow machine takes its time. */
    private fun soon(seconds: Int = 20, test: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + seconds * 1000
        while (true) { if (test()) return true; if (System.currentTimeMillis() > end) return false; Thread.sleep(250) }
    }
    private fun shot(name: String, wait: Long = 1200) { Thread.sleep(wait); picture(name) }
    private fun check(what: String, ok: Boolean) { note((if (ok) "ok    " else "WRONG ") + what); if (!ok) wrong += what }
    private fun back() { shell("input keyevent 4"); Thread.sleep(1100) }
    private fun top() = screen().filter { it.words.length > 12 }.map { it.words }.toSet()
    private fun next(): Boolean { val was = top(); swipe(.4, .72, .42, .3); return soon { top().let { now -> now.isNotEmpty() && now != was } } }

    private val vm by lazy { onMain { ViewModelProvider(app)[FeedViewModel::class.java] } }
    private fun webs() = onMain { app.window.decorView.webViews() }
    private fun player() = webs().firstOrNull { it.video().optString("id") != "" }
    private fun video(): JSONObject = player()?.video() ?: JSONObject().put("none", true)
    private fun full() = player()?.ask("JSON.stringify({ full: !!document.fullscreenElement })")?.optBoolean("full") == true
    private fun JSONObject.plays() = !optBoolean("none") && !optBoolean("paused", true)
    private fun home(): List<Post> = vm.state.value.feeds!![null]!!.filterIsInstance<FeedItem.Entry>().map { it.story.lead }
    private fun postInView(): Post? { val seen = screen().map { it.words }.toSet(); return home().firstOrNull { it.title in seen } }

    @Test(timeout = 900_000) fun tour() {
        assertTrue("posts arrive", await("Share", 90) != null)
        shot("01-home", 7000)
        val first = postInView()
        next(); shot("02-next")
        val second = postInView()
        check("one swipe moves one post: from ${home().indexOf(first)} to ${home().indexOf(second)}", home().indexOf(second) == home().indexOf(first) + 1)
        next(); shot("03-next")

        // Topics grow out of the round button.
        check("topics button", tap("Topics…")); picture("04-topics")
        tap("Learn"); soon { video().let { it.plays() && it.optDouble("at") > 1 } }; shot("05-learn-video")
        var v = video(); note("learn: $v")
        check("a video plays by itself", v.plays() && v.optDouble("at") > .3)
        check("and can be seen: ${v.opt("width")} by ${v.opt("height")}", v.optDouble("height") > 200 && v.optInt("seen") == 640)
        check("with sound, as the phone isn't on silent", !v.optBoolean("muted", true))

        check("sound turns off", tap("Turn sound off") && soon { video().optBoolean("muted") })
        check("and on again", tap("Turn sound on") && soon { !video().optBoolean("muted", true) })

        // Full screen and back. In the stand-in a tap does it; YouTube has a button.
        val p = IntArray(2); player()?.let { w -> onMain { w.getLocationOnScreen(p) } }
        val middle = (p[1] + v.optDouble("height", 0.0) * onMain { app.resources.displayMetrics.density } / 2) / size.y
        tap(size.x / 2, (size.y * middle).toInt())
        check("a touch reaches the video, and it fills the screen", soon { full() }); shot("06-full-screen")
        back(); check("back leaves full screen, not the topic", soon { !full() } && await("Topics. Showing Learn") != null)
        check("still playing", soon { video().plays() })

        // A swipe that starts on the video itself, slowly and then quickly.
        for ((speed, ms) in listOf("slow" to 900, "quick" to 200)) {
            for (i in 0..8) { if (video().plays()) break; next(); Thread.sleep(1500) }
            val before = video().optString("id"); val was = top()
            swipe(.5, middle, .5, middle - .3, ms)
            check("a $speed swipe from the video moves on", soon { top().let { it.isNotEmpty() && it != was } })
            check("and that video stops", soon { video().let { !it.plays() || it.optString("id") != before } })
        }
        shot("06-swiped-from-video")

        // Back home, to a news post with a video in it.
        back()
        check("back returns to For you", await("Topics. Showing For you") != null)
        check("only this post's video plays, if it has one", video().let { !it.plays() || it.optString("id") == postInView()?.videoId })
        var post: Post? = null
        for (i in 0..14) {
            post = postInView()?.takeIf { it.hasArticle && it.videoId == null && it.topic.isNews && find("Read article") != null }
            if (post != null) break
            next()
        }
        onMain { vm.videos[post!!.id] = "aaaaaaaaaa1" }
        soon { video().let { it.optString("id") == "aaaaaaaaaa1" && it.plays() && it.optDouble("at") > 1 } }
        shot("07-news-with-video")
        v = video(); note("news: $v")
        check("a video found in an article plays on its post", v.optString("id") == "aaaaaaaaaa1" && v.plays())
        val at = v.optDouble("at")

        // Slide the article up. The video moves to the top and carries on.
        val handle = find("Read article")!!.box
        shell("input swipe ${handle.centerX()} ${handle.centerY()} ${handle.centerX()} ${(size.y * .45).toInt()} 420")
        picture("08-article-rising")
        val opened = await("Close article") != null
        soon(40) { webs().any { w -> w !== player() && w.ask("JSON.stringify({ n: document.body ? document.body.innerText.length : 0 })").optInt("n") > 500 } }
        shot("09-article-under-video", 3000)
        v = video(); player()?.let { w -> onMain { w.getLocationOnScreen(p) } }; note("reading: $v at ${p.toList()}")
        check("the article is open", opened)
        check("its video sits at the top: ${p[1]}", p[1] in 1..size.y / 12)
        check("and played on without a break", v.plays() && v.optDouble("at") > at + 4)
        val site = webs().firstOrNull { it !== player() }
        note("site: ${site?.ask("JSON.stringify({ at: location.href, h: innerHeight, scroll: scrollY })")}")
        swipe(.5, .8, .5, .45, 300); shot("10-article-scrolled")
        note("site: ${site?.ask("JSON.stringify({ h: innerHeight, scroll: scrollY })")}")
        check("still playing while reading on", video().plays())
        tap("Close article"); soon { find("Close article") == null }; shot("11-closed")
        check("closing it brings the post back, still playing", find("Read article") != null && find("Close article") == null && video().plays())
        next(); soon { video().let { !it.plays() || it.optString("id") != "aaaaaaaaaa1" } }
        check("and the video stops on the next post", video().let { !it.plays() || it.optString("id") != "aaaaaaaaaa1" })

        // Save, find it, open it from there.
        check("saves", tap("Save") && await("Remove from saved") != null)
        tap("Saved"); shot("12-saved")
        val card = await("Remove from saved")!!.box
        tap(size.x / 2, card.centerY())
        check("a saved post opens in full", await("Back to saved") != null)
        shot("13-saved-post", 2000)
        back(); check("and goes back to the list", await("Search saved posts") != null)

        tap("Sources"); shot("14-sources")
        tap("Add source"); check("adding is explained", await("Channel name or link") != null)
        shot("15-add"); tap("Channel name or link"); shell("input text infographics%sshow"); Thread.sleep(1500); tap("Find")
        soon(30) { find("Add") != null || screen().any { it.words.startsWith("No YouTube channel") || it.words.contains("already") } }; shot("16-found")
        back(); if (find("Home") == null) back()
        if (find("Home") == null) back()

        // A concert, which should bring up the small player.
        tap("Home"); tap("Topics…"); tap("Music", 1500)
        for (i in 0..25) { if (find("Play concert") != null) break; next() }
        if (find("Play concert") == null) check("found a concert", false)
        else {
            tap("Play concert")
            check("the small player appears", await("Stop and close player", 30) != null)
            shot("17-concert", 9000)
            next(); shot("18-concert-goes-on")
            check("music goes on over the next post", soon { onMain { vm.player.now.value?.playing } == true })
            tap("Stop and close player")
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
