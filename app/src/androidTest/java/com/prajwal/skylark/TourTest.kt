package com.prajwal.skylark

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.ui.FeedViewModel
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Walks through the installed app on an emulator with live sources, taking a picture of each step. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TourTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val wrong = mutableListOf<String>()

    companion object { @JvmStatic @BeforeClass fun standIn() = useStandInVideo() }

    /** The test clock only draws new frames when asked, so sleeping alone would leave the screen as it was. */
    private fun settle(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { rule.waitForIdle(); Thread.sleep(60) } }
    private fun shot(name: String, wait: Long = 1800) { settle(wait); picture(name) }
    private fun check(what: String, ok: Boolean) { note((if (ok) "ok    " else "WRONG ") + what); if (!ok) wrong += what }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; settle(900) }

    private val wide get() = rule.activity.window.decorView.width
    private val tall get() = rule.activity.window.decorView.height
    private fun swipe(x1: Double, y1: Double, x2: Double, y2: Double, ms: Int = 140) { shell("input swipe ${(wide * x1).toInt()} ${(tall * y1).toInt()} ${(wide * x2).toInt()} ${(tall * y2).toInt()} $ms"); settle(1300) }
    private fun next() = swipe(.4, .72, .42, .3)

    private fun shown(match: SemanticsMatcher): SemanticsNodeInteraction? {
        val all = rule.onAllNodes(match)
        return all.fetchSemanticsNodes().indices.map { all[it] }.firstOrNull { n -> runCatching { n.assertIsDisplayed() }.isSuccess && n.fetchSemanticsNode().boundsInWindow.let { it.center.y > 0 && it.center.y < tall && it.center.x > 0 && it.center.x < wide } }
    }
    private fun tap(match: SemanticsMatcher) { val c = shown(match)!!.fetchSemanticsNode().boundsInWindow.center; shell("input tap ${c.x.toInt()} ${c.y.toInt()}"); settle(900) }

    private val vm get() = ViewModelProvider(rule.activity)[FeedViewModel::class.java]
    private fun web() = rule.activity.window.decorView.webViews().firstOrNull { it.video().has("id") && it.video().getString("id") != "" }
    private fun video(): JSONObject = web()?.video() ?: JSONObject().put("none", true)
    private fun placeOnScreen() = IntArray(2).also { p -> web()?.let { w -> ui.runOnMainSync { w.getLocationOnScreen(p) } } }

    @Test fun tour() {
        rule.waitUntil(90_000) { shown(hasContentDescription("Share")) != null }
        shot("01-home", 9000)
        next(); shot("02-next")
        next(); shot("03-next")

        // Topics grow out of the round button.
        tap(hasContentDescription("Topics", substring = true)); shot("04-topics", 900)
        tap(hasText("Learn") and hasClickAction())
        settle(3500)
        picture("05-learn-video")
        var v = video(); note("learn: $v")
        check("a video plays by itself", v.optBoolean("paused", true).not() && v.optDouble("at") > .3)
        check("and can be seen: ${v.opt("width")} by ${v.opt("height")}", v.optDouble("height") > 200 && v.optInt("seen") == 640)
        check("with sound, as the phone isn't on silent", !v.optBoolean("muted", true))
        val first = v.optString("id")

        // A swipe that starts on the video itself.
        val p = placeOnScreen(); val middle = (p[1] + (web()?.height ?: 0) / 2.0) / tall
        swipe(.5, middle, .5, middle - .3)
        settle(2500); picture("06-swiped-from-video")
        v = video(); note("next: $v")
        check("swiping from the video moves on to the next one", v.optString("id").let { it != first && it != "" } && !v.optBoolean("paused", true))
        tap(hasContentDescription("Turn sound off")); check("sound turns off", video().optBoolean("muted"))
        tap(hasContentDescription("Turn sound on")); check("and on again", !video().optBoolean("muted", true))

        // Back home, to a news post with a video in it.
        back(); settle(1500)
        check("back returns to For you", vm.state.value.feeds != null && shown(hasContentDescription("Topics. Showing For you")) != null)
        check("the video stopped", video().let { it.optBoolean("none") || it.optBoolean("paused") })
        var here: String? = null
        for (i in 0..12) {
            val handle = shown(hasText("Read article"))
            val title = vm.state.value.feeds!![null]!!.filterIsInstance<FeedItem.Entry>().map { it.story.lead }.firstOrNull { it.hasArticle && it.videoId == null && it.topic.isNews && shown(hasText(it.title)) != null }
            if (handle != null && title != null) { here = title.id; rule.runOnUiThread { vm.videos[title.id] = "aaaaaaaaaa1" }; break }
            next()
        }
        settle(3500); picture("07-news-with-video")
        v = video(); note("news: $v")
        check("a video found in an article plays on its post", v.optString("id") == "aaaaaaaaaa1" && !v.optBoolean("paused", true))
        val before = v.optDouble("at")

        // Slide the article up. The video moves to the top and carries on.
        val c = shown(hasText("Read article"))!!.fetchSemanticsNode().boundsInWindow.center
        shell("input swipe ${c.x.toInt()} ${c.y.toInt()} ${c.x.toInt()} ${(tall * .45).toInt()} 420")
        settle(700); picture("08-article-rising")
        settle(9000); picture("09-article-under-video")
        v = video(); val q = placeOnScreen(); note("reading: $v at ${q.toList()}")
        check("the article is open", shown(hasContentDescription("Close article")) != null)
        check("its video sits at the top: ${q[1]}", q[1] in 1..tall / 12)
        check("and played on without a break", !v.optBoolean("paused", true) && v.optDouble("at") > before + 5)
        val site = rule.activity.window.decorView.webViews().firstOrNull { it !== web() }
        note("site: ${site?.ask("JSON.stringify({ at: location.href, h: innerHeight, scroll: scrollY })")}")
        swipe(.5, .8, .5, .45, 300); shot("10-article-scrolled", 1200)
        note("site: ${site?.ask("JSON.stringify({ h: innerHeight, scroll: scrollY })")}")
        check("still playing while reading on", !video().optBoolean("paused", true))
        tap(hasContentDescription("Close article")); settle(700); picture("11-closed")
        check("closing it brings the post back, still playing", shown(hasText("Read article")) != null && !video().optBoolean("paused", true))
        next()
        check("and the video stops on the next post", video().let { it.optBoolean("paused", true) || it.optString("id") != "aaaaaaaaaa1" })

        // Save, find it, open it from there.
        tap(hasContentDescription("Save")); check("saved", shown(hasContentDescription("Remove from saved")) != null)
        tap(hasText("Saved")); shot("12-saved")
        val card = shown(hasContentDescription("Remove from saved"))!!.fetchSemanticsNode().boundsInWindow.center
        shell("input tap ${wide / 2} ${card.y.toInt()}"); shot("13-saved-post", 2500)
        check("a saved post opens in full", shown(hasContentDescription("Back to saved")) != null)
        back(); check("and goes back to the list", shown(hasText("Search saved posts")) != null)

        tap(hasText("Sources")); shot("14-sources")
        tap(hasContentDescription("Add source"))
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Channel name or link").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Channel name or link").performTextInput("Tom Scott"); shot("15-add", 1200)
        rule.onNodeWithText("Find").performClick(); shot("16-found", 8000)
        back(); settle(600)
        if (shown(hasText("Home")) == null) back()

        // A concert, which should bring up the small player.
        tap(hasText("Home")); tap(hasContentDescription("Topics", substring = true)); tap(hasText("Music") and hasClickAction()); settle(1500)
        for (i in 0..25) { if (shown(hasText("Play concert")) != null) break; next() }
        val play = shown(hasText("Play concert"))
        if (play == null) check("found a concert", false)
        else {
            val at = play.fetchSemanticsNode().boundsInWindow.center
            shell("input tap ${at.x.toInt()} ${at.y.toInt()}")
            rule.waitUntil(30_000) { rule.onAllNodesWithContentDescription("Stop and close player").fetchSemanticsNodes().isNotEmpty() }
            shot("17-concert", 9000)
            next(); shot("18-concert-goes-on")
            check("music goes on over the next post", vm.player.now.value?.playing == true)
            tap(hasContentDescription("Stop and close player"))
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
