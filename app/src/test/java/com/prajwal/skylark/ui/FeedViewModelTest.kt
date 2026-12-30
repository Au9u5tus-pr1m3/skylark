package com.prajwal.skylark.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.prajwal.skylark.SkylarkApp
import com.prajwal.skylark.data.*
import com.prajwal.skylark.net.AddSource
import com.prajwal.skylark.net.Net
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.Instant

/** A Skylark that finds everything it asks for here instead of on the internet. */
class PretendApp : SkylarkApp() {
    var time = System.currentTimeMillis()

    /** How many stories and Shorts each source has by now. */
    var stories = 6
    var shorts = 2
    val asked = java.util.concurrent.CopyOnWriteArrayList<String>()

    private fun answer(url: String): String? {
        val start = System.currentTimeMillis()
        fun at(hoursAgo: Int) = Instant.ofEpochMilli(start - hoursAgo * 3_600_000L)
        return when {
            "playlist_id=UUSHnone" in url || "playlist_id=UULFonly" in url -> null
            "playlist_id=UUSH" in url -> url.takeLast(7).let { c -> feed((shorts downTo 1).map { entry("Short $it of $c", "https://www.youtube.com/shorts/$c-${it}xx", "$c-${it}xx", at(100 - it)) }) }
            "playlist_id=UULF" in url || "channel_id=" in url -> url.takeLast(7).let { c -> feed(listOf(entry("Film of $c", "https://www.youtube.com/watch?v=${c}zzzz", "${c}zzzz", at(300)))) }
            "techcrunch" in url -> feed((stories downTo 1).map { entry("Entirely${it}x unique${it}y headline${it}z", "https://techcrunch.com/$it", null, at(20 - it)) })
            "youtube.com/@" in url -> """<html>"externalId":"UC${url.substringAfter('@').padEnd(22, '0')}"</html>"""
            else -> null
        }
    }

    private fun entry(title: String, link: String, video: String?, at: Instant) =
        "<entry><id>$link</id>${video?.let { "<yt:videoId>$it</yt:videoId>" }.orEmpty()}<title>$title</title><link rel=\"alternate\" href=\"$link\"/><published>$at</published><summary>Words</summary></entry>"

    private fun feed(entries: List<String>) = """<feed xmlns:yt="y"><title>Someone</title>${entries.joinToString("")}</feed>"""

    override val net by lazy {
        Net(OkHttpClient.Builder().addInterceptor { c ->
            val url = c.request().url.toString()
            asked += url
            val body = answer(url)
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(if (body == null) 404 else 200).message("").body((body ?: "").toResponseBody()).build()
        }.build())
    }
    val db by lazy { Room.inMemoryDatabaseBuilder(this, Db::class.java).build() }
    override val repository by lazy { Repository(db, net, archives, clock = { time }) }
}

/** What becomes of the feeds while they are being read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = PretendApp::class)
class FeedViewModelTest {
    private val app = ApplicationProvider.getApplicationContext<PretendApp>()
    private var model: FeedViewModel? = null

    @After fun close() { model?.let { androidx.lifecycle.ViewModelStore().apply { put("vm", it) }.clear() } }

    private fun await(what: String, test: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!test()) { if (System.currentTimeMillis() > end) fail("never happened: $what"); ShadowLooper.idleMainLooper(); Thread.sleep(15) }
    }

    /** Opens the app once it has settled. */
    private fun open() = FeedViewModel(app).also { model = it; await("first refresh") { it.state.value.run { feeds != null && !refreshing && edition > 0 && app.asked.isNotEmpty() && feeds!![null]!!.size > 1 } }; settle() }
    private fun settle() { repeat(12) { ShadowLooper.idleMainLooper(); Thread.sleep(15) } }

    private fun FeedViewModel.feed(topic: Topic?) = state.value.feeds!!.getValue(topic)
    private fun List<FeedItem>.keys() = map { it.key }
    private val FeedItem.isShort get() = this is FeedItem.Entry && story.lead.isShort

    @Test fun `a Short seen in one place doesn't come round in the other`() {
        val vm = open()
        assertEquals("a first launch already mixes them in", "NsNs", vm.feed(null).take(4).joinToString("") { if (it.isShort) "s" else if (it.isNews) "N" else "i" })
        val seen = vm.feed(Topic.SHORTS)[0]
        assertTrue(seen in vm.feed(null))
        vm.seen(Topic.SHORTS, listOf(seen))
        assertFalse(seen in vm.feed(null))
        assertEquals("another takes its place", "NsNs", vm.feed(null).take(4).joinToString("") { if (it.isShort) "s" else if (it.isNews) "N" else "i" })
        assertTrue("it stays where it was seen, for swiping back", seen === vm.feed(Topic.SHORTS)[0])

        val short = vm.feed(null).first { it.isShort }
        vm.seen(null, listOf(short))
        assertTrue(short in vm.feed(null))
        assertFalse(short in vm.feed(Topic.SHORTS))
        val story = vm.feed(null).first { it.isNews }
        vm.seen(null, listOf(story))
        assertTrue("news can always be found again in its topic", story in vm.feed(Topic.TECH))
    }

    @Test fun `what arrives while reading goes in just ahead, except news, which waits`() {
        // The app was last open four hours ago.
        app.time -= 4 * 3_600_000L
        runBlocking { app.repository.seed(); app.repository.refresh() }
        app.time += 4 * 3_600_000L
        app.shorts = 3
        app.stories = 8
        val vm = FeedViewModel(app).also { model = it }
        await("yesterday's feed") { vm.state.value.feeds != null }
        val before = vm.feed(null).keys()
        // Two posts in when the new ones arrive.
        vm.seen(null, vm.feed(null).take(1))
        vm.seen(null, vm.feed(null).drop(1).take(1))
        await("the refresh") { vm.state.value.waiting > 0 }
        val after = vm.feed(null).keys()
        assertEquals("two new stories wait to be asked for", 2, vm.state.value.waiting)
        assertEquals("up to the post after this one, nothing moved", before.take(4), after.take(4))
        assertEquals("nothing twice", after.size, after.toSet().size)
        val soon = vm.feed(null).drop(4).take(14).filter { it.isShort }.map { (it as FeedItem.Entry).story.lead.title }
        assertTrue("today's Shorts are next, not at the end: $soon", soon.isNotEmpty() && soon.all { it.startsWith("Short 3") })
        assertEquals("all of them are there", Shorts.sources.size * 3, vm.feed(null).count { it.isShort })
        vm.showWaiting()
        await("the new edition") { vm.state.value.waiting == 0 }
        assertEquals(8 - 1, vm.feed(null).count { it.isNews })
    }

    @Test fun `what is watched while new feeds are being made doesn't come back with them`() {
        app.time -= 4 * 3_600_000L
        runBlocking { app.repository.seed(); app.repository.refresh() }
        app.time += 4 * 3_600_000L
        app.shorts = 3
        app.stories = 8
        val vm = FeedViewModel(app).also { model = it }
        await("yesterday's feed") { vm.state.value.feeds != null }
        val watched = LinkedHashSet<String>()
        // One Short after another, right up to the moment the new feeds are in and past it.
        await("the refresh") {
            if (watched.size < 150) vm.feed(Topic.SHORTS).let { f -> f.getOrNull(watched.size)?.let { vm.seen(Topic.SHORTS, listOf(it)); watched += it.key } }
            vm.state.value.waiting > 0
        }
        assertTrue("${watched.size}", watched.size > 5)
        assertEquals(emptyList<String>(), vm.feed(null).keys().filter { it in watched })
        val shorts = vm.feed(Topic.SHORTS).keys()
        assertEquals("nothing twice", shorts.size, shorts.toSet().size)
        assertEquals("what was watched stays above, in order", watched.toList(), shorts.take(watched.size))
    }

    @Test fun `a pull starts the feed afresh, unless its reader has moved on by the time it is done`() {
        val vm = open()
        vm.seen(null, vm.feed(null).take(1))
        app.stories = 9
        var edition = vm.state.value.edition
        vm.pullToRefresh()
        assertTrue(vm.state.value.pulled)
        await("the new edition") { vm.state.value.run { !pulled && this.edition > edition } }
        assertTrue("the newest story leads", (vm.feed(null)[0] as FeedItem.Entry).story.lead.title.startsWith("Entirely9x"))

        app.stories = 10
        edition = vm.state.value.edition
        vm.seen(null, vm.feed(null).take(1))
        vm.pullToRefresh()
        vm.seen(null, vm.feed(null).drop(3).take(1))
        val at = vm.feed(null).take(6)
        await("the refresh") { !vm.state.value.pulled }
        settle()
        assertEquals("still the same edition", edition, vm.state.value.edition)
        assertEquals(at.keys(), vm.feed(null).take(6).keys())
        assertEquals("with the new story waiting", 1, vm.state.value.waiting)
    }

    @Test fun `hiding a channel can be undone exactly, and a whole subject can be switched off`() {
        val vm = open()
        val before = vm.feed(null).keys()
        val short = (vm.feed(null).first { it.isShort } as FeedItem.Entry).story.lead
        vm.hideSource(short.sourceId)
        assertTrue(vm.feed(null).none { it is FeedItem.Entry && it.story.lead.sourceId == short.sourceId })
        vm.unhide(short.sourceId)
        await("undo") { vm.feed(null).keys() == before }

        val space = vm.sources.value.filter { it.topic == Topic.SHORTS && Shorts.subjectOf(it.id) == Subject.SPACE }
        assertTrue(space.size > 15)
        fun left() = vm.feed(Topic.SHORTS).count { Shorts.subjectOf((it as FeedItem.Entry).story.lead.sourceId) == Subject.SPACE }
        assertEquals(space.size * 2, left())
        vm.setEnabled(space, false)
        await("space to go") { left() == 0 }
        vm.setEnabled(space, true)
        await("space to come back") { left() == space.size * 2 }
    }

    @Test fun `one subject at a time, from the first Short not seen yet`() {
        val vm = open()
        fun about() = vm.feed(Topic.SHORTS).map { Shorts.subjectOf((it as FeedItem.Entry).story.lead.sourceId) }.toSet()
        val everything = Shorts.sources.map { Shorts.subjectOf(it.id) }.toSet()
        val comedians = Shorts.sources.count { Shorts.subjectOf(it.id) == Subject.COMEDY }
        assertTrue("$comedians", comedians > 25)
        fun choose(subject: Subject?) { vm.chooseShorts(subject); await("$subject") { vm.state.value.subject == subject } }
        assertEquals(everything, about())
        val home = vm.feed(null).keys()
        choose(Subject.COMEDY)
        assertEquals(setOf(Subject.COMEDY), about())
        assertEquals(comedians * 2, vm.feed(Topic.SHORTS).size)
        assertEquals("For you still has something of everything", home, vm.feed(null).keys())

        val watched = vm.feed(Topic.SHORTS).take(2)
        watched.forEach { vm.seen(Topic.SHORTS, listOf(it)) }
        choose(Subject.GAMES)
        assertEquals(setOf(Subject.GAMES), about())
        choose(Subject.COMEDY)
        assertEquals("what was watched is at the end by now", watched.keys().toSet(), vm.feed(Topic.SHORTS).takeLast(2).keys().toSet())

        // New ones arrive, and the choice stands.
        app.shorts = 3
        app.time += 31 * 60_000L
        val edition = vm.state.value.edition
        vm.pullToRefresh()
        await("the new edition") { vm.state.value.run { !pulled && this.edition > edition } }
        assertEquals(setOf(Subject.COMEDY), about())
        assertEquals(comedians * 3, vm.feed(Topic.SHORTS).size)

        // Two taps in quick succession: the last one counts, even when it asks for what is there already.
        vm.chooseShorts(Subject.ART); vm.chooseShorts(Subject.SPACE)
        settle()
        assertEquals(Subject.SPACE, vm.state.value.subject)
        assertEquals(setOf(Subject.SPACE), about())
        vm.chooseShorts(Subject.ART); vm.chooseShorts(Subject.SPACE)
        settle()
        assertEquals(setOf(Subject.SPACE), about())

        // Hiding a channel and changing one's mind leaves the choice alone too.
        val channel = (vm.feed(Topic.SHORTS)[0] as FeedItem.Entry).story.lead.sourceId
        val before = vm.feed(Topic.SHORTS).keys()
        vm.hideSource(channel)
        vm.unhide(channel)
        await("undo") { vm.feed(Topic.SHORTS).keys() == before }
        // A channel added by hand joins the subject it was given.
        val mine = Shorts.source("UCmine000000000000000000", "Mine", null, builtIn = false, Subject.SPACE)
        vm.add(mine)
        await("its Shorts") { vm.feed(Topic.SHORTS).any { (it as FeedItem.Entry).story.lead.sourceId == mine.id } }
        assertEquals(setOf(Subject.SPACE), about())
        choose(Subject.ART)
        assertTrue(vm.feed(Topic.SHORTS).none { (it as FeedItem.Entry).story.lead.sourceId == mine.id })
        choose(null)
        assertEquals(everything, about())
    }

    @Test fun `channels that come with an update fill their subject by themselves`() {
        // Everything was checked an hour ago, by a version that had no comedy yet.
        val comedy = Shorts.sources.filter { Shorts.subjectOf(it.id) == Subject.COMEDY }
        app.time -= 3_600_000L
        runBlocking {
            app.repository.seed(); app.repository.refresh()
            app.db.sources().dropRetired((Catalog.sources - comedy.toSet()).map { it.id })
            comedy.forEach { app.db.posts().deleteFrom(it.id) }
        }
        app.time += 3_600_000L
        app.asked.clear()
        val vm = FeedViewModel(app).also { model = it }
        await("the last feed") { vm.state.value.feeds != null }
        vm.chooseShorts(Subject.COMEDY)
        await("comedy") { vm.state.value.subject == Subject.COMEDY && vm.feed(Topic.SHORTS).size == comedy.size * 2 }
        assertEquals("and only those were fetched", comedy.size, app.asked.count { "UUSH" in it })
    }

    @Test fun `Shorts are checked less often than news`() = runBlocking {
        val repo = app.repository
        repo.seed()
        fun asked(what: String) = app.asked.count { what in it }.also { app.asked.clear() }
        repo.refresh(byHand = true); assertEquals(Shorts.sources.size, asked("UUSH"))
        app.time += 10 * 60_000L
        repo.refresh(byHand = true); assertEquals("ten minutes later", 0, asked("UUSH"))
        app.time += 25 * 60_000L
        repo.refresh(byHand = false); assertEquals(0, asked("UUSH"))
        repo.refresh(byHand = true); assertEquals("over half an hour, and asked for", Shorts.sources.size, asked("UUSH"))
        app.time += 3 * 3_600_000L
        repo.refresh(byHand = false); assertEquals("three hours later, by itself", Shorts.sources.size, asked("UUSH"))
    }

    @Test fun `a channel is followed for its longer videos, its Shorts, or whichever it makes`() = runBlocking {
        val add = AddSource(app.net)
        val both = add.find("https://www.youtube.com/@both")
        assertEquals("yt-UCboth000000000000000000", both.source.id)
        assertEquals("sh-UCboth000000000000000000", both.shorts!!.source.id)
        assertEquals(Topic.SHORTS, both.shorts!!.source.topic)
        assertEquals("Someone", both.shorts!!.source.name)
        assertTrue(both.shorts!!.latest.first().startsWith("Short"))
        assertNull(add.find("https://www.youtube.com/@none").shorts)
        val only = add.find("https://www.youtube.com/@only")
        assertEquals("sh-UConly000000000000000000", only.source.id)
        assertEquals("known by name", "yt-UCOT2iLov0V7Re7ku_3UBtcQ", add.find("hank green").source.id)
        app.repository.addSource(both.shorts!!.source)
        assertEquals("Shorts", app.repository.snapshot().posts.first { it.isShort }.about)
    }
}
