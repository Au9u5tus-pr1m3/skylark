package com.prajwal.skylark

import android.webkit.WebView
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Shorts
import com.prajwal.skylark.data.Subject
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.ui.FeedViewModel
import kotlinx.coroutines.runBlocking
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
    private fun WebView.address() = ask("JSON.stringify({ at: location.href })").optString("at")
    /** The app has two players: one is on, and the other holds the next video. An article is in a web view too. */
    private fun player() = webs().firstOrNull { it.video().optBoolean("on") }
    private fun site() = webs().firstOrNull { it.address().run { startsWith("http") && "com.prajwal.skylark" !in this } }
    private fun video(): JSONObject = player()?.video() ?: JSONObject().put("none", true)
    private fun ready() = webs().map { it.video().optString("ready") }.filter { it.isNotEmpty() }
    private fun playing() = webs().count { it.video().plays() }
    private fun full() = player()?.ask("JSON.stringify({ full: !!document.fullscreenElement })")?.optBoolean("full") == true
    private fun JSONObject.plays() = !optBoolean("none") && !optBoolean("paused", true)
    private fun posts(topic: Topic?): List<Post> = vm.state.value.feeds!![topic]!!.filterIsInstance<FeedItem.Entry>().map { it.story.lead }
    private fun home() = posts(null)
    private fun postInView(topic: Topic? = null): Post? { val seen = screen().map { it.words }.toSet(); return posts(topic).firstOrNull { it.title in seen } }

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
        soon(40) { site()?.ask("JSON.stringify({ n: document.body ? document.body.innerText.length : 0 })")?.optInt("n", 0).let { (it ?: 0) > 500 } }
        shot("09-article-under-video", 3000)
        v = video(); player()?.let { w -> onMain { w.getLocationOnScreen(p) } }; note("reading: $v at ${p.toList()}")
        check("the article is open", opened)
        check("its video sits at the top: ${p[1]}", p[1] in 1..size.y / 12)
        check("and played on without a break", v.plays() && v.optDouble("at") > at + 4)
        val site = site()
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
        soon(30) { find("Show it under") != null || screen().any { it.words.startsWith("No YouTube channel") } }; shot("16-found")
        if (find("Show it under") != null) { tap("Shorts"); check("a channel's Shorts can go in a category", await("Category") != null && tap("History") && screen().any { it.words.endsWith(" Shorts") || "already" in it.words.lowercase() }); shot("16-found-shorts") }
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

    /** Shorts, where nearly every touch lands on the video itself. */
    @Test(timeout = 720_000) fun shorts() {
        assertTrue("posts arrive", await("Share", 90) != null)
        val mix = home().take(20)
        note("for you: " + mix.joinToString("") { if (it.isShort) "s" else if (it.topic.isNews) "N" else "i" })
        check("two posts in five are Shorts", mix.count { it.isShort } in 7..9)

        check("Shorts are a topic", tap("Topics…") && tap("Shorts") && await("Topics. Showing Shorts") != null)
        soon { video().let { it.plays() && it.optDouble("at") > 1 } }; shot("40-short")
        val v = video(); note("short: $v")
        val density = onMain { app.resources.displayMetrics.density }
        val high = v.optDouble("height", 0.0) * density
        check("a Short plays by itself", v.plays())
        check("upright, ${v.opt("width")} by ${v.opt("height")}", v.optDouble("height") / v.optDouble("width") in 1.7..1.85 && v.optInt("seen") == 360)
        check("over most of the screen: ${(high * 100 / size.y).toInt()}%", high > size.y * .6)
        val p = IntArray(2); player()?.let { w -> onMain { w.getLocationOnScreen(p) } }
        val middle = (p[1] + high / 2) / size.y
        val timeline = (p[1] + high - 30 * density) / size.y

        fun place() = posts(Topic.SHORTS).indexOf(postInView(Topic.SHORTS))
        for ((speed, ms) in listOf("slow" to 900, "quick" to 160)) {
            val from = place(); val before = video().optString("id"); val after = posts(Topic.SHORTS)[from + 1].videoId
            check("while one plays, the next is ready and waits", soon { ready() == listOf(after) } && playing() == 1)
            swipe(.5, middle, .52, middle - .3, ms, 0)
            val letGo = System.currentTimeMillis()
            check("a $speed swipe up on the video brings the next one, playing", soon { video().let { it.plays() && it.optString("id") != before } } && place() == from + 1)
            val took = video().optLong("began") - letGo
            check("it had only to start: ${took} ms after letting go, where fetching it takes $FETCHING", video().optString("id") == after && took < FETCHING)
        }

        // A video moves along with the finger, which makes it easy to lose half of the finger's steps.
        soon { video().plays() }
        fun top() = player()?.let { w -> onMain { w.getLocationOnScreen(p) }; p[1] } ?: -1
        val rest = top(); val here = place()
        val moved = drag(.5, middle + .1, -8, 30) { top() - rest }
        check("the video keeps up with the finger: $moved of -240", moved in -240..-210)
        check("and falls back", soon { top() == rest } && place() == here)

        // Flick after flick, as anyone would.
        var most = 0
        val steps = (0..9).map { n -> val from = place(); swipe(.5, middle + .1, .54, middle - .15, 90 + 12 * n, 500); most = maxOf(most, playing()); soon(6) { place() == from + 1 }; most = maxOf(most, playing()); place() - from }
        check("ten flicks, ten Shorts: $steps", steps.all { it == 1 } && !full())
        check("and never two playing at once", most <= 1)
        val there = place()
        swipe(.5, middle - .15, .48, middle + .2, 150)
        check("and down goes back", soon { place() == there - 1 && video().plays() }); shot("41-short-again")

        soon { video().optDouble("at") > 9 }
        player()?.ask("(player.end(), '{}')")
        val over = soon { video().let { it.plays() && it.optDouble("at") < 8 } }
        check("it starts over when it ends: ${video()}", over)

        // Out of the app and back.
        shell("input keyevent 3")
        check("it stops when the app is left", soon { playing() == 0 })
        shell("am start -f 0x30000000 -n ${app.packageName}/${MainActivity::class.java.name}")
        check("and goes on when it is opened again", soon { video().plays() && find("Topics. Showing Shorts") != null })

        // One subject at a time.
        check("a row of subjects", tap("Games") && await("Topics. Showing Shorts: Games") != null)
        fun about() = posts(Topic.SHORTS).map { Shorts.subjectOf(it.sourceId) }.toSet()
        check("only games: ${about()}", about() == setOf(Subject.GAMES))
        check("the first of them plays", soon { place() == 0 && video().let { it.plays() && it.optString("id") == posts(Topic.SHORTS)[0].videoId } }); shot("41-games")
        val lower = find("Games")!!.box.top
        check("the row stays clear of the video", player()?.let { w -> onMain { w.getLocationOnScreen(p); p[1] + w.height } <= lower } == true)
        check("the next game is ready too", soon { ready() == listOf(posts(Topic.SHORTS)[1].videoId) })
        swipe(.5, middle, .52, middle - .3, 160); check("and comes next", soon { place() == 1 && video().plays() })
        check("comedy", tap("Comedy") && await("Topics. Showing Shorts: Comedy") != null && about() == setOf(Subject.COMEDY) && soon { place() == 0 && video().plays() }); shot("41-comedy")
        // The rest of the row is a swipe away.
        val row = find("Comedy")!!.box.centerY().toDouble() / size.y
        swipe(.5, row, .52, row - .3, 160)
        check("a swipe up that starts on the row is for the feed", soon { place() == 1 && video().plays() } && find("Topics. Showing Shorts: Comedy") != null)
        repeat(4) { if (find("Money") == null) swipe(.8, row, .2, row, 300) }; shot("41-row-scrolled")
        check("the row scrolls, and the feed doesn't mind", find("Topics. Showing Shorts: Comedy") != null && place() == 1 && find("Money") != null)
        repeat(4) { if (find("All") == null) swipe(.2, row, .9, row, 300) }
        check("and all of them again", tap("All") && await("Topics. Showing Shorts") != null && about().size > 9 && soon { place() == 0 && video().plays() })
        repeat(3) { val from = place(); swipe(.5, middle, .52, middle - .3, 160); soon { place() == from + 1 && video().plays() } }

        val last = video().optString("id")
        swipe(.25, timeline, .8, timeline + .003, 300)
        check("a drag along the timeline is the player's", find("Topics. Showing Shorts") != null && video().let { it.plays() && it.optString("id") == last })
        swipe(.75, middle, .25, middle + .02, 170)
        check("a sideways swipe on the video changes topic", await("Topics. Showing Tech & AI") != null)
        check("and the Short stops", soon { video().let { !it.plays() || it.optString("id") != last } }); shot("42-swiped-sideways")
        // Those flicked past in less than most of a second don't count as watched.
        val seen = runBlocking { (app.application as SkylarkApp).repository.snapshot().seen }
        val watched = posts(Topic.SHORTS).take(12).map { it.id }.filter { it in seen }
        back()
        check("Shorts watched there, ${watched.size} of them, don't come again in For you", await("Topics. Showing For you") != null && watched.size > 2 && home().none { it.id in watched })

        for (i in 0..6) { if (postInView()?.isShort == true) break; next() }
        soon { video().plays() }; shot("43-short-in-for-you")
        check("a Short in For you plays too", postInView()?.isShort == true && video().let { it.plays() && it.optInt("seen") == 360 })
        fun left() = player()?.let { w -> onMain { w.getLocationOnScreen(p) }; p[0] } ?: -1
        val side = left()
        swipe(.25, middle, .8, middle + .01, 110)
        check("a flick towards nothing leaves it exactly where it was: $side", side > 0 && soon(5) { left() == side } && find("Topics. Showing For you") != null)
        check("saves", tap("Save") && await("Remove from saved") != null)
        tap("Saved"); shot("44-saved-short")
        tap(size.x / 2, await("Remove from saved")!!.box.centerY())
        check("and opens upright from there, with nothing over it", await("Back to saved")?.let { it.box.top > size.y * .8 } == true && soon { video().let { it.plays() && it.optInt("seen") == 360 } }); shot("45-saved-short-open")
        back()

        tap("Sources"); shot("46-folders")
        check("the Shorts channels are in folders", tap("Space") && await("Astrum") != null); shot("47-folder-open")

        // Back at the first Short, a pull anywhere on it asks for new ones.
        tap("Home"); tap("Topics…"); tap("Shorts"); tap("Home")
        check("the bar's Home goes back to the first", soon { place() == 0 && video().plays() })
        val edition = vm.state.value.edition
        swipe(.5, middle - .2, .5, middle + .2, 450, 0)
        check("pulling a Short down asks for new ones", soon(5) { vm.state.value.pulled }); shot("48-pulled", 0)
        check("and they arrive", soon(60) { vm.state.value.run { !pulled && this.edition > edition } })
        check("the first one plays, back in its place", soon { place() == 0 && video().plays() } && top() in 1..size.y / 12)
        shot("49-new-edition")
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
