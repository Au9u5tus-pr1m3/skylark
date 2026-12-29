package com.prajwal.skylark

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.room.Room
import com.prajwal.skylark.data.*
import com.prajwal.skylark.feed.FeedBuilder
import com.prajwal.skylark.media.NowPlaying
import com.prajwal.skylark.net.Net
import com.prajwal.skylark.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import coil3.imageDecoderEnabled
import coil3.request.bitmapConfig
import java.io.File

/** Draws the real screens with today's real posts into build/shots. Run with -Dlive=true. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w400dp-h860dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val none = PostActions({}, {}, {}, {}, {}, {}, {})

    private fun shot(name: String) {
        repeat(12) { Thread.sleep(500); rule.mainClock.advanceTimeBy(500); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
        val f = File("build/shots/$name.png").apply { parentFile!!.mkdirs() }
        rule.runOnUiThread {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    @Test fun screens() {
        assumeTrue(System.getProperty("live") == "true")
        coil3.SingletonImageLoader.setSafe { c -> coil3.ImageLoader.Builder(c).components { add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { Net().client }, connectivityChecker = { coil3.network.ConnectivityChecker.ONLINE })) }.bitmapConfig(Bitmap.Config.ARGB_8888).imageDecoderEnabled(false).build() }
        val db = Room.inMemoryDatabaseBuilder(rule.activity, Db::class.java).build()
        val repo = Repository(db, Net())
        val snap = runBlocking { repo.seed(); repo.refresh(); repo.snapshot() }
        val t = System.currentTimeMillis()
        val feeds = buildMap<Topic?, List<FeedItem>> {
            put(null, FeedBuilder.home(snap.posts, snap.sources, emptySet(), t, 1))
            Topic.entries.forEach { put(it, FeedBuilder.topic(it, snap.posts, snap.sources, t)) }
        }
        val home = feeds.getValue(null)
        fun at(p: (Story) -> Boolean) = home.indexOfFirst { it is FeedItem.Entry && p(it.story) }.coerceAtLeast(0)
        val concert = home.filterIsInstance<FeedItem.Entry>().first { it.story.lead.concertId != null }.story.lead
        val screen = androidx.compose.runtime.mutableStateOf<Pair<Boolean, @Composable () -> Unit>>(false to {})
        rule.setContent { SkylarkTheme(screen.value.first) { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { screen.value.second() } } } }
        val feed: @Composable () -> Unit = {
            FeedScreen(FeedState(feeds, waiting = 3), setOf(home.first().key), NowPlaying(concert.concertId!!, concert.title, "Happy Together", 1, 14, true, false), none, 0, {}, {}, {}, {}, {})
        }
        screen.value = false to feed; shot("home-light")
        for ((name, i) in listOf("grouped" to at { it.outlets.size > 2 }, "art" to at { it.lead.isArtwork }, "concert" to at { it.lead.concertId != null }, "video" to at { it.lead.videoId != null }, "caughtup" to home.indexOf(FeedItem.CaughtUp), "words" to at { it.lead.image == null && it.lead.concertId == null && it.lead.topic.isNews })) {
            rule.onNodeWithTag("feed").performScrollToIndex(i); shot(name)
        }
        screen.value = true to feed; shot("dark-words")
        rule.onNodeWithTag("feed").performScrollToIndex(at { it.lead.isArtwork }); shot("dark-art")
        screen.value = false to { SavedScreen(home.filterIsInstance<FeedItem.Entry>().take(9).map { it.story.lead }, {}, {}) }; shot("saved")
        screen.value = true to { SourcesScreen(snap.sources.sortedWith(compareBy({ it.topic }, { it.name.lowercase() })), { _, _ -> }, {}, { error("") }, {}) }; shot("sources-dark")
    }
}
