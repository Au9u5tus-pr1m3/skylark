package com.prajwal.skylark.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import coil3.serviceLoaderEnabled
import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Story
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.media.VideoStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** How the feed answers a thumb. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w411dp-h914dp-xxhdpi")
class SwipeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun post(id: String, title: String, topic: Topic = Topic.TECH, video: String? = null) = Post(
        id = id, sourceId = "s", sourceName = "A source", topic = topic, title = title, excerpt = "What it says.",
        url = "https://example.com/$id", videoId = video, publishedAt = System.currentTimeMillis(), fetchedAt = 0,
    )

    private val home = (0..9).map { FeedItem.Entry(Story(post("h$it", "Home story $it", video = if (it == 2 || it == 3) "aaaaaaaaaa$it" else null))) }
    private val tech = (0..5).map { FeedItem.Entry(Story(post("t$it", "Only tech $it", video = if (it == 0) "bbbbbbbbbbb" else null))) }
    /** The topic a sideways swipe from Home leads to. */
    private val beside = feeds[1]
    private var state by mutableStateOf(FeedState(feeds = mapOf(null to home, beside to tech)))
    private val stage by lazy { VideoStage(compose.activity, compose.activity) }
    private lateinit var sheet: SheetState
    private lateinit var places: FeedPlaces
    private val seen = mutableListOf<String>()
    private var opened: String? = null
    private var lifted: String? = null
    private var closed = 0
    private var refreshes = 0

    /** Every picture that was asked for, though none ever comes. */
    private val pictures = java.util.concurrent.CopyOnWriteArrayList<String>()

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Before fun noInternet() = coil3.SingletonImageLoader.setUnsafe(coil3.ImageLoader.Builder(compose.activity).serviceLoaderEnabled(false).eventListener(object : coil3.EventListener() {
        override fun onStart(request: coil3.request.ImageRequest) { pictures += request.data.toString() }
    }).build())

    private fun start() {
        val actions = PostActions({ lifted = it.id }, { opened = it.id }, {}, {}, {}, {}, {}, {}, {})
        compose.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            sheet = androidx.compose.runtime.remember { SheetState(scope, false) { closed++ }.apply { travel = 2000f } }
            places = rememberFeedPlaces()
            SkylarkTheme { Screen(actions) }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun Screen(actions: PostActions) = FeedScreen(
        state, places, true, Reel(stage, sheet, actions, emptySet(), null, emptyMap(), PaddingValues(top = 40.dp, bottom = 100.dp)),
        { refreshes++ }, { _, items -> seen += items.map { it.key } }, {}, {}, {},
    )

    private val at get() = places.here!!.currentPage
    private val handle get() = compose.onAllNodesWithText("Read article")[0]
    private val feed get() = compose.onNodeWithTag("feed")
    private fun rest() { compose.waitForIdle(); compose.mainClock.advanceTimeBy(500); compose.waitForIdle() }

    @Test fun `one swipe is one post, however hard the flick`() {
        start()
        feed.performTouchInput { swipe(Offset(centerX, height * .75f), Offset(centerX, height * .02f), durationMillis = 45) }
        rest()
        assertEquals(1, at)
        feed.performTouchInput { swipe(Offset(centerX, height * .6f), Offset(centerX, height * .5f), durationMillis = 60) }
        rest()
        assertEquals("a short flick is enough", 2, at)
        feed.performTouchInput { swipe(Offset(centerX, height * .6f), Offset(centerX, height * .54f), durationMillis = 900) }
        rest()
        assertEquals("a small slow drag falls back", 2, at)
        feed.performTouchInput { swipeDown(durationMillis = 80) }
        rest()
        assertEquals(1, at)
    }

    @Test fun `a thumb's curved swipe stays in the feed, a sideways one changes topic`() {
        start()
        feed.performTouchInput { swipe(Offset(width * .8f, height * .8f), Offset(width * .5f, height * .4f), durationMillis = 160) }
        rest()
        assertEquals(0, places.topics.currentPage)
        assertEquals(1, at)
        feed.performTouchInput { swipe(Offset(width * .9f, height * .5f), Offset(width * .15f, height * .47f), durationMillis = 160) }
        rest()
        assertEquals(1, places.topics.currentPage)
        compose.onAllNodesWithText("Only tech 0")[0].assertExists()
    }

    @Test fun `a video starts by itself when its post comes to rest, and stops on the next`() {
        start()
        rest()
        assertNull(stage.postId)
        repeat(2) { feed.performTouchInput { swipeUp(durationMillis = 100) }; rest() }
        assertEquals("h2", stage.postId)
        feed.performTouchInput { swipeUp(durationMillis = 100) }
        rest()
        assertEquals("the next one takes over", "h3", stage.postId)
        feed.performTouchInput { swipeUp(durationMillis = 100) }
        rest()
        assertNull(stage.postId)
        // And the same when the topic changes.
        feed.performTouchInput { swipe(Offset(width * .9f, height * .5f), Offset(width * .1f, height * .5f), durationMillis = 160) }
        rest()
        assertEquals("t0", stage.postId)
        feed.performTouchInput { swipe(Offset(width * .1f, height * .5f), Offset(width * .9f, height * .5f), durationMillis = 160) }
        rest()
        assertNull(stage.postId)
    }

    @Test fun `a swipe is understood even when a busy phone sees all of it at once`() {
        startWithPlayer()
        val root = compose.onRoot()
        fun jump(by: Offset) { root.performTouchInput { down(Offset(centerX, stage.slot.center.y)); advanceEventTime(120); moveBy(by); advanceEventTime(8); up() }; rest() }
        jump(Offset(60f, -760f))
        assertEquals("up", 3, at)
        compose.runOnUiThread { stage.pretendShowing() }
        rest()
        jump(Offset(-600f, 90f))
        assertEquals("sideways, a little askew", 1, places.topics.currentPage)
        assertEquals("t0", stage.postId)
    }

    /** A swipe as a phone hears of it when it can only draw every [gap] milliseconds: in bundles, each with all that the finger did since the last. */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun androidx.compose.ui.test.TouchInjectionScope.bundled(start: Offset, by: Offset, millis: Int, gap: Long) {
        down(start)
        val bundles = (millis / gap).toInt().coerceAtLeast(1)
        val touches = (gap / 8).toInt()
        repeat(bundles) {
            val from = currentPosition(0)!!
            updatePointerTo(0, from + by / bundles.toFloat())
            moveWithHistory((1 until touches).map { (it - touches) * 8L }, (1 until touches).map { from + by * (it.toFloat() / touches / bundles) }, gap)
        }
        advanceEventTime(8)
        up()
    }

    @Test fun `no swipe on the video is lost when the phone has fallen behind`() {
        startWithPlayer()
        val root = compose.onRoot()
        val y = stage.slot.center.y
        val lost = mutableListOf<String>()
        for (gap in listOf(16L, 48L, 80L, 88L, 96L, 128L)) for (far in listOf(800f, 1200f)) for (millis in listOf(250, 350)) {
            root.performTouchInput { bundled(Offset(centerX, y), Offset(0f, -far), millis, gap) }
            rest()
            if (at != 3) lost += "up $far in $millis, every $gap"
            compose.runOnUiThread { CoroutineScope(Dispatchers.Main.immediate).launch { places.here!!.scrollToPage(3) } }
            rest()
            compose.runOnUiThread { stage.pretendShowing() }
            rest()
            root.performTouchInput { bundled(Offset(centerX, y), Offset(0f, far), millis, gap) }
            rest()
            if (at != 2) lost += "down $far in $millis, every $gap"
            compose.runOnUiThread { CoroutineScope(Dispatchers.Main.immediate).launch { places.here!!.scrollToPage(2) } }
            rest()
            compose.runOnUiThread { stage.pretendShowing() }
            rest()
        }
        assertEquals(emptyList<String>(), lost)
    }

    @Test fun `a long drag goes where it was going, though the video under the finger has gone`() {
        startWithPlayer()
        val root = compose.onRoot()
        fun drag(from: Float, step: Float, steps: Int) { root.performTouchInput { down(Offset(centerX, from)); repeat(steps) { moveBy(Offset(0f, step), 16) }; up() }; rest() }
        drag(stage.slot.center.y, -50f, 32)
        assertEquals("up", 3, at)
        compose.runOnUiThread { stage.pretendShowing() }
        rest()
        drag(stage.slot.center.y, 50f, 32)
        assertEquals("down", 2, at)
        assertEquals("h2", stage.postId)
    }

    @Test fun `a swipe that starts on the row of subjects moves the feed, or the row, or picks one`() {
        val picked = mutableListOf<com.prajwal.skylark.data.Subject?>()
        lateinit var row: androidx.compose.foundation.ScrollState
        val actions = PostActions({}, {}, {}, {}, {}, {}, {}, {}, {})
        compose.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            sheet = androidx.compose.runtime.remember { SheetState(scope, false) {} }
            places = rememberFeedPlaces()
            row = androidx.compose.foundation.rememberScrollState()
            SkylarkTheme {
                androidx.compose.foundation.layout.Box {
                    Screen(actions)
                    SubjectStrip(com.prajwal.skylark.data.Subject.entries, null, row, { picked += it }, androidx.compose.ui.Modifier.offset(y = 700.dp).testTag("row"), feed = places.here)
                }
            }
        }
        rest()
        val strip = compose.onNodeWithTag("row")
        strip.performTouchInput { swipe(center, center - Offset(0f, 900f), durationMillis = 140) }
        rest()
        assertEquals("up", 1, at)
        strip.performTouchInput { swipe(center, center + Offset(0f, 500f), durationMillis = 140) }
        rest()
        assertEquals("and down", 0, at)
        assertEquals(0, row.value)
        strip.performTouchInput { swipe(center, center - Offset(500f, 20f), durationMillis = 200) }
        rest()
        assertTrue("along it", row.value > 300)
        assertEquals(0, at)
        assertEquals("nothing picked by any of that", emptyList<Any?>(), picked)
        compose.runOnUiThread { CoroutineScope(Dispatchers.Main.immediate).launch { row.scrollTo(0) } }
        rest()
        compose.onNodeWithText("Games").performClick()
        assertEquals(listOf(com.prajwal.skylark.data.Subject.GAMES), picked)
    }

    @Test fun `thrown against its end, a feed stays exactly where it is`() {
        state = FeedState(feeds = mapOf(null to listOf(short("s1", "aaaaaaaaaa1"), short("s2", "aaaaaaaaaa2")), beside to tech))
        startWithPlayer()
        val root = compose.onRoot()
        val y = stage.slot.center.y
        fun throwIt(by: Offset) { root.performTouchInput { swipe(Offset(centerX, y), Offset(centerX, y) + by, durationMillis = 90) }; rest(); compose.runOnUiThread { stage.pretendShowing() }; rest() }
        throwIt(Offset(450f, 10f))
        assertEquals("nothing before the first topic", 0f, places.topics.currentPage + places.topics.currentPageOffsetFraction)
        assertEquals("s1", stage.postId)
        throwIt(Offset(0f, -700f))
        assertEquals("s2", stage.postId)
        throwIt(Offset(0f, -700f))
        assertEquals("nothing after the last post", 1f, places.here!!.currentPage + places.here!!.currentPageOffsetFraction)
        assertEquals("s2", stage.postId)
        assertEquals(0f, stage.shift().y)
    }

    @Test fun `an article is thrown shut or slid back, whatever the phone's pace`() {
        lateinit var article: SheetState
        compose.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            article = androidx.compose.runtime.remember { SheetState(scope, true) {}.apply { travel = 2000f } }
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().feelsEveryMove()) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.offset { androidx.compose.ui.unit.IntOffset(0, ((1f - article.progress) * 2000).toInt()) }.fillMaxWidth().height(80.dp).slides(article))
            }
        }
        val root = compose.onRoot()
        val start = Offset(300f, 100f)
        for (gap in listOf(16L, 48L, 80L, 88L, 96L, 128L)) {
            root.performTouchInput { bundled(start, Offset(0f, 330f), 250, gap) }
            rest(); rest()
            assertEquals("thrown, every $gap", 0f, article.progress)
            compose.runOnUiThread { article.open() }
            rest(); rest()
            root.performTouchInput { bundled(start, Offset(0f, 330f), 1500, gap); }
            rest(); rest()
            assertEquals("slid down a little, every $gap", 1f, article.progress)
        }
    }

    @Test fun `a feed keeps its place while another part of the app is open`() {
        var elsewhere by mutableStateOf(false)
        val actions = PostActions({}, {}, {}, {}, {}, {}, {}, {}, {})
        compose.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            sheet = androidx.compose.runtime.remember { SheetState(scope, false) {} }
            places = rememberFeedPlaces()
            val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            SkylarkTheme { pages.SaveableStateProvider(elsewhere) { if (!elsewhere) Screen(actions) } }
        }
        rest()
        fun go(topic: Int) { compose.runOnUiThread { CoroutineScope(Dispatchers.Main.immediate).launch { places.topics.scrollToPage(topic) } }; rest() }
        go(1)
        repeat(3) { feed.performTouchInput { swipeUp(durationMillis = 100) }; rest() }
        assertEquals(3, at)
        go(0)
        feed.performTouchInput { swipeUp(durationMillis = 100) }; rest()
        assertEquals(1, at)
        elsewhere = true; rest()
        elsewhere = false; rest()
        assertEquals("Home", 1, at)
        go(1)
        assertEquals("the other topic", 3, at)
    }

    /** The feed with its player above it, resting on a post that has a video. A web page claims every touch and asks for no interruptions. */
    private fun startWithPlayer(): MutableList<Int> {
        val actions = PostActions({}, {}, {}, {}, {}, {}, {}, {}, {})
        compose.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            sheet = androidx.compose.runtime.remember { SheetState(scope, false) {} }
            places = rememberFeedPlaces()
            SkylarkTheme { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.feelsEveryMove()) { Screen(actions); Player(stage, sheet, 60f, places.here, places) { refreshes++ } } }
        }
        rest()
        repeat(2) { if (stage.postId == null) { feed.performTouchInput { swipeUp(durationMillis = 100) }; rest() } }
        assertNotNull(stage.postId)
        val touches = mutableListOf<Int>()
        fun cover(frame: android.view.View?) = (frame as? android.view.ViewGroup)?.takeIf { it.childCount == 1 }?.addView(object : android.view.View(compose.activity) {
            override fun onTouchEvent(e: android.view.MotionEvent): Boolean { touches += e.actionMasked; if (e.actionMasked == 0) parent.requestDisallowInterceptTouchEvent(true); return true }
        }, android.view.ViewGroup.LayoutParams(-1, -1))
        // The second player comes along once the first is showing something.
        compose.runOnUiThread { stage.pretendShowing() }
        rest()
        compose.runOnUiThread { stage.decks.forEach { cover(it.frame) } }
        rest()
        return touches
    }

    @Test fun `the next video starts once its post is the nearer one, and the swipe goes on under the finger`() {
        startWithPlayer()
        assertEquals("h2", stage.postId)
        assertTrue("the next one is ready", stage.has("h3"))
        val second = stage.decks.single { it.postId == "h3" }
        assertEquals("in its place already", stage.slot, second.slot)
        val pager = places.here!!
        fun part() = pager.currentPage + pager.currentPageOffsetFraction
        val root = compose.onRoot()
        fun move(steps: Int) { root.performTouchInput { repeat(steps) { advanceEventTime(16); moveBy(Offset(0f, -50f)) } }; compose.waitForIdle() }
        root.performTouchInput { down(Offset(centerX, stage.slot.center.y)) }
        move(25)
        assertEquals("it keeps up with the finger", -1250f, stage.shift().y, 60f)
        assertEquals("less than half of the next one is in view", "h2", stage.postId)
        move(4)
        assertEquals("more than half, at ${part()}", "h3", stage.postId)
        assertTrue(stage.isOn(second))
        assertEquals("where its post is just now", (3 - part()) * pager.layoutInfo.pageSize, stage.shift().y, 1f)
        val was = part()
        move(4)
        assertEquals("the finger still has hold of the feed", was + 200f / pager.layoutInfo.pageSize, part(), .002f)
        root.performTouchInput { up() }
        rest()
        assertEquals(3, at)
        assertEquals("h3", stage.postId)
        assertEquals(0f, stage.shift().y, .5f)
    }

    @Test fun `a swipe that starts on the video moves the feed`() {
        val touches = startWithPlayer()
        val y = stage.slot.center.y
        val root = compose.onRoot()
        fun drag(by: Float, ms: Long) { root.performTouchInput { swipe(Offset(centerX, y), Offset(centerX, y + by), durationMillis = ms) }; rest() }
        drag(-700f, 140)
        assertEquals("a flick, after $touches", 3, at)
        drag(700f, 140)
        assertEquals("and back", 2, at)
        drag(-700f, 1800)
        assertEquals("a slow drag, let go a quarter of the way", 3, at)
        drag(700f, 1800)
        assertEquals("and back", 2, at)
        drag(-250f, 1500)
        assertEquals("a small nudge falls back", 2, at)
        drag(-1400f, 60)
        assertEquals("the hardest flick is still one post", 3, at)
        assertEquals("h3", stage.postId)
        // A tap is the player's. A touch let go far from where it began, with nothing in between, is nobody's.
        compose.runOnUiThread { stage.pretendShowing() }
        rest()
        assertEquals("both players had their turn", 2, stage.decks.count { it.frame != null })
        touches.clear()
        root.performTouchInput { down(Offset(centerX, y)); advanceEventTime(60); up() }
        assertEquals(listOf(0, 1), touches)
        touches.clear()
        root.performTouchInput { down(Offset(centerX, y)); advanceEventTime(60); updatePointerTo(0, Offset(centerX, y - 500f)); up() }
        assertEquals(listOf(0, 3), touches)
    }

    @Test fun `a sideways swipe from the video changes topic, except along its timeline`() {
        val touches = startWithPlayer()
        val root = compose.onRoot()
        fun drag(y: Float, by: Offset, ms: Long) { root.performTouchInput { swipe(Offset(centerX, y), Offset(centerX, y) + by, durationMillis = ms) }; rest() }
        val middle = stage.slot.center.y
        val timeline = stage.slot.bottom - 60f
        drag(timeline, Offset(-420f, 12f), 200)
        assertEquals("seeking stays with the player", listOf(0, 2, 1), touches.distinct())
        assertEquals(0, places.topics.currentPage)
        assertEquals("h2", stage.postId)
        drag(middle, Offset(-150f, 5f), 900)
        assertEquals("a small nudge falls back", 0, places.topics.currentPage)
        assertEquals("h2", stage.postId)
        drag(middle, Offset(-330f, -420f), 160)
        assertEquals("a thumb's arc is a swipe up", 0, places.topics.currentPage)
        assertEquals(3, at)
        drag(stage.slot.center.y, Offset(-420f, 20f), 160)
        assertEquals("a flick to the side", 1, places.topics.currentPage)
        assertEquals("the topic's own video takes over", "t0", stage.postId)
        compose.runOnUiThread { stage.pretendShowing() }
        rest()
        drag(stage.slot.center.y, Offset(420f, -20f), 160)
        assertEquals("and back", 0, places.topics.currentPage)
        assertEquals("the feed is where it was", 3, at)
        assertEquals("h3", stage.postId)
    }

    @Test fun `pulling a Short down asks for new ones, and the player comes down with the page`() {
        state = FeedState(feeds = mapOf(null to listOf(short("s1", "aaaaaaaaaa1"), short("s2", "aaaaaaaaaa2"))))
        startWithPlayer()
        val root = compose.onRoot()
        val y = stage.slot.center.y - 300
        root.performTouchInput { down(Offset(centerX, y)); repeat(20) { advanceEventTime(16); moveBy(Offset(0f, 40f)) } }
        compose.waitForIdle()
        assertTrue("with the finger: ${stage.shift()}", stage.shift().y > 100)
        root.performTouchInput { up() }
        rest(); rest(); rest()
        assertEquals(1, refreshes)
        assertEquals("back in its place", 0f, stage.shift().y, .5f)
        assertEquals("s1", stage.postId)
        root.performTouchInput { swipe(Offset(centerX, y), Offset(centerX, y + 60f), durationMillis = 300) }
        rest(); rest()
        assertEquals("a nudge does nothing", 1, refreshes)
        assertEquals(0f, stage.shift().y, .5f)
        root.performTouchInput { swipe(Offset(centerX, y + 300), Offset(centerX, y - 300f), durationMillis = 140) }
        rest()
        assertEquals("and up still goes on", "s2", stage.postId)
    }

    private fun short(id: String, video: String) = FeedItem.Entry(Story(Post(
        id = id, sourceId = "sh-UCLA_DiR1FfKNvjuUpBHmylQ", sourceName = "NASA", topic = Topic.SHORTS, title = "Short $id", excerpt = "What it shows.",
        url = "https://www.youtube.com/shorts/$video", videoId = video, publishedAt = System.currentTimeMillis(), fetchedAt = 0,
    )))

    @Test fun `a Short is upright, nearly as tall as the screen, and the same size as the next`() {
        state = FeedState(feeds = mapOf(null to listOf(short("s1", "aaaaaaaaaa1"), short("s2", "aaaaaaaaaa2")) + home))
        start()
        rest()
        assertEquals("s1", stage.postId)
        val first = stage.slot
        assertEquals("9 to 16", 16f / 9, first.height / first.width, .01f)
        // 411 by 914, less the status bar, the bar at the bottom and the words.
        val density = compose.activity.resources.displayMetrics.density
        assertTrue("${first.height / density} tall", first.height / density > 600)
        assertTrue("all of it on the screen", first.left >= 0 && first.top >= 0)
        compose.onAllNodesWithText("What it shows.")[0].assertExists()
        feed.performTouchInput { swipeUp(durationMillis = 100) }
        rest()
        assertEquals("s2", stage.postId)
        assertEquals(first, stage.slot)
        feed.performTouchInput { swipeUp(durationMillis = 100) }
        rest()
        assertNull("and it stops on a post without one", stage.postId)
    }

    @Test fun `pictures are fetched a few posts ahead, once each`() {
        fun picture(i: Int) = "https://example.com/$i.jpg"
        state = FeedState(feeds = mapOf(null to (0..9).map { FeedItem.Entry(Story(post("p$it", "Post $it").copy(image = picture(it)))) }))
        start()
        rest()
        assertEquals((0..5).map(::picture).toSet(), pictures.toSet())
        repeat(3) { feed.performTouchInput { swipeUp(durationMillis = 100) }; rest() }
        assertEquals((0..8).map(::picture).toSet(), pictures.toSet())
        assertEquals("the last of them only once so far", 1, pictures.count { it == picture(8) })
        // A Short's still picture too, which is the one its page is going to ask for.
        state = FeedState(feeds = mapOf(null to home.take(4) + short("s1", "aaaaaaaaaa1")), edition = 1)
        rest()
        assertTrue("https://i.ytimg.com/vi/aaaaaaaaaa1/oar2.jpg" in pictures)
    }

    @Test fun `flicking past does not count as seen`() {
        compose.mainClock.autoAdvance = false
        val actions = PostActions({}, {}, {}, {}, {}, {}, {}, {}, {})
        compose.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            sheet = androidx.compose.runtime.remember { SheetState(scope, false) {} }
            places = rememberFeedPlaces()
            SkylarkTheme { Screen(actions) }
        }
        compose.mainClock.advanceTimeBy(400)
        assertTrue(seen.isEmpty())
        compose.mainClock.advanceTimeBy(700)
        assertEquals(listOf(home[0].key), seen)
    }

    @Test fun `the article opens with a tap or a slide, and a small nudge falls back`() {
        start()
        handle.performClick()
        assertEquals("h0", opened)
        assertEquals(0f, sheet.progress)
        handle.performTouchInput { swipe(center, center - Offset(0f, 260f), durationMillis = 1500) }
        rest()
        assertEquals("h0", lifted)
        assertEquals("fell back", 0f, sheet.progress)
        assertEquals(1, closed)
        handle.performTouchInput { swipe(center, center - Offset(0f, 700f), durationMillis = 1500) }
        rest()
        assertEquals("open", 1f, sheet.progress)
        assertEquals("the feed stayed put", 0, at)
        // From open, a fifth of the way down is enough to put it away.
        compose.runOnUiThread { sheet.drag(450f); sheet.settle(0f) }
        rest()
        assertEquals(0f, sheet.progress)
    }

    @Test fun `pulling down on the first post asks for news`() {
        start()
        feed.performTouchInput { swipe(Offset(centerX, height * .2f), Offset(centerX, height * .8f), durationMillis = 400) }
        rest()
        assertEquals(1, refreshes)
        assertEquals(0, at)
    }

    @Test fun `a new edition starts from the top`() {
        start()
        repeat(3) { feed.performTouchInput { swipeUp(durationMillis = 100) }; rest() }
        assertEquals(3, at)
        val toTech: () -> Unit = { feed.performTouchInput { swipe(Offset(width * .9f, height * .5f), Offset(width * .1f, height * .5f), durationMillis = 160) }; rest() }
        val toHome: () -> Unit = { feed.performTouchInput { swipe(Offset(width * .1f, height * .5f), Offset(width * .9f, height * .5f), durationMillis = 160) }; rest() }
        toTech()
        toHome()
        assertEquals("a topic keeps its place while the edition lasts", 3, at)
        toTech()
        state = state.copy(edition = state.edition + 1)
        rest()
        toHome()
        assertEquals(0, at)
    }

    @Test fun `hiding a source keeps the reader on a page that exists`() {
        start()
        repeat(9) { feed.performTouchInput { swipeUp(durationMillis = 100) }; rest() }
        assertEquals(9, at)
        state = state.copy(feeds = mapOf(null to home.take(4), beside to tech))
        rest()
        assertEquals(3, at)
        state = state.copy(feeds = mapOf(null to emptyList(), beside to tech))
        rest()
        compose.onNodeWithText("Nothing here right now").assertExists()
    }
}
