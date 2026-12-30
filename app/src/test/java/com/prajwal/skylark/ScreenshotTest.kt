package com.prajwal.skylark

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.prajwal.skylark.data.*
import com.prajwal.skylark.feed.FeedBuilder
import com.prajwal.skylark.media.NowPlaying
import com.prajwal.skylark.media.VideoStage
import com.prajwal.skylark.net.Net
import com.prajwal.skylark.ui.*
import kotlinx.coroutines.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File
import coil3.imageDecoderEnabled
import coil3.request.bitmapConfig

/**
 * Draws the real screens with today's real posts into build/shots, glass and all. Run with -Dlive=true, and with
 * -Dshots=name,name for only some of them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w520dp-h1158dp-night-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        repeat(9) { Thread.sleep(400); rule.mainClock.advanceTimeBy(400); ShadowLooper.idleMainLooper() }
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { PixelCopy.request(rule.activity.window, bitmap, {}, Handler(Looper.getMainLooper())) }
        ShadowLooper.idleMainLooper()
        File("build/shots/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private class Scene(val name: String, val dark: Boolean = true, val fonts: Float = .86f, val content: @Composable (PaddingValues) -> Unit)

    @Test fun screens() = draw("", null)
    @Test @Config(qualifiers = "w411dp-h914dp-xhdpi") fun standardLight() = draw("std-", 1f, dark = false)
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun smallWithLargeText() = draw("small-", 1.35f)

    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    private fun draw(prefix: String, allFonts: Float?, dark: Boolean? = null) {
        assumeTrue(System.getProperty("live") == "true")
        coil3.SingletonImageLoader.setSafe { c -> coil3.ImageLoader.Builder(c).components { add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { Net().client }, connectivityChecker = { coil3.network.ConnectivityChecker.ONLINE })) }.bitmapConfig(Bitmap.Config.ARGB_8888).imageDecoderEnabled(false).build() }
        val db = Room.inMemoryDatabaseBuilder(rule.activity, Db::class.java).build()
        val repo = Repository(db, Net())
        val snap = runBlocking { repo.seed(); repo.refresh(); repo.snapshot() }
        val t = System.currentTimeMillis()
        val home = FeedBuilder.home(snap.posts, snap.sources, emptySet(), t, 1).filterIsInstance<FeedItem.Entry>().map { it.story }
        val shorts = FeedBuilder.shorts(snap.posts, t, 1)
        val film = snap.posts.filter { it.isYouTube && !it.isShort }.sortedByDescending { it.publishedAt }
        val quiet = PostActions({}, {}, {}, {}, {}, {}, {}, {}, {})
        val stage = VideoStage(rule.activity, rule.activity)
        val sheet = SheetState(CoroutineScope(Dispatchers.Main), false) {}
        val concert = home.firstOrNull { it.lead.concertId != null }
        fun reel(room: PaddingValues, now: NowPlaying? = null) = Reel(stage, sheet, quiet, setOf(home[1].lead.id), now, emptyMap(), room)
        fun post(name: String, story: Story?, dark: Boolean = true, fonts: Float = .86f) = story?.let { Scene(name, dark, fonts) { room -> PostPage(it, reel(room)) } }
        val scenes = listOfNotNull(
            post("news", home.firstOrNull { it.lead.image != null && it.lead.videoId == null && it.lead.topic.isNews && it.lead.excerpt.length > 120 }),
            post("grouped", home.firstOrNull { it.outlets.size > 1 }),
            post("video", film.firstOrNull { it.sourceName == "Johnny Harris" }?.let { Story(it) }),
            post("short", shorts.firstOrNull { it.lead.excerpt.length > 90 && it.lead.title.length in 60..90 }),
            post("short-2", shorts.firstOrNull { it.lead.sourceName == "Tate" }),
            post("short-3", shorts.firstOrNull { it.lead.sourceName == "Astrum" }),
            post("shorts", shorts.firstOrNull { it.lead.sourceName == "Alan Becker" || it.lead.sourceName == "Rockstar Games" }),
            post("shorts-light", shorts.firstOrNull { it.lead.sourceName == "Taskmaster" }, dark = false),
            post("short-light", shorts.firstOrNull { it.lead.excerpt.length > 90 && it.lead.title.length < 40 }, dark = false),
            post("art", home.firstOrNull { it.lead.sourceId == "artic" || it.lead.sourceId == "met" }),
            post("words", home.firstOrNull { it.lead.sourceId == "hn" && it.lead.image == null }),
            concert?.let { c -> Scene("concert") { room -> PostPage(c, reel(room, NowPlaying(c.lead.concertId!!, c.lead.title, "Happy Together", 1, 14, true, false))) } },
            post("repo", home.firstOrNull { it.lead.sourceId == "gh-trending" }),
            post("news-light", home.filter { it.lead.image != null && it.lead.videoId == null && it.lead.topic.isNews }.getOrNull(3), dark = false),
            post("art-light", home.lastOrNull { it.lead.isArtwork && it.lead.sourceId != "cleveland" }, dark = false),
            Scene("saved") { room -> SavedScreen(home.take(9).map { it.lead }, room, 0, { _, _ -> }, {}) },
            Scene("sources") { room -> SourcesScreen(snap.sources.sortedWith(compareBy({ it.topic }, { it.name.lowercase() })), room, false, {}, { _, _ -> }, {}, { error("") }, {}) },
            Scene("sources-folder") { room -> SourcesScreen(snap.sources.sortedWith(compareBy({ it.topic }, { it.name.lowercase() })), room, false, {}, { _, _ -> }, {}, { error("") }, {}) },
            Scene("sources-light", dark = false) { room -> SourcesScreen(snap.sources.filter { it.topic == Topic.LEARN }.sortedBy { it.name.lowercase() }, room, false, {}, { _, _ -> }, {}, { error("") }, {}) },
            Scene("menu") { room -> PostPage(home[2], reel(room)) },
            Scene("caught-up") { room -> FeedScreen(FeedState(feeds = mapOf(null to listOf(FeedItem.CaughtUp, FeedItem.Entry(home[0])))), rememberFeedPlaces(), true, reel(room), {}, { _, _ -> }, {}, {}, {}) },
            Scene("first-launch") { room -> FeedScreen(FeedState(refreshing = true), rememberFeedPlaces(), true, reel(room), {}, { _, _ -> }, {}, {}, {}) },
            Scene("offline") { room -> FeedScreen(FeedState(feeds = emptyMap(), offline = true), rememberFeedPlaces(), true, reel(room), {}, { _, _ -> }, {}, {}, {}) },
            post("big-text", home.firstOrNull { it.lead.image != null && it.lead.excerpt.length > 200 }, fonts = 1.5f),
        ).let { all -> System.getProperty("shots")?.takeIf { it.isNotEmpty() }?.split(',')?.let { want -> all.filter { it.name in want } } ?: all }

        var now by mutableStateOf(scenes.first())
        rule.setContent {
            val scene = now
            // Among the Shorts, a row of subjects sits above the bar.
            val strip = scene.name.startsWith("shorts")
            val room = PaddingValues(top = 46.dp, bottom = 24.dp + BarHeight + 16.dp + if (strip) StripHeight + 8.dp else 0.dp)
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, allFonts ?: scene.fonts), LocalIcons provides snap.sources.mapNotNull { s -> s.icon?.let { s.id to it } }.toMap()) {
                SkylarkTheme(dark ?: scene.dark) {
                    val pane = rememberLayerBackdrop()
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        Box(Modifier.fillMaxSize().layerBackdrop(pane)) { key(scene) { scene.content(room) } }
                        CompositionLocalProvider(LocalPane provides pane) {
                            val place = when { scene.name.startsWith("saved") -> Place.SAVED; scene.name.startsWith("sources") -> Place.SOURCES; else -> Place.HOME }
                            FloatingBar(place, {}, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) {
                                GlassButton(when (place) { Place.HOME -> null.icon; Place.SAVED -> R.drawable.ic_search; else -> R.drawable.ic_add }, "", size = BarHeight, tint = if (place == Place.HOME) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) {}
                            }
                            if (strip) key(scene) { Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp + BarHeight + 8.dp)) {
                                SubjectStrip(Subject.entries - Subject.YOURS, if (scene.dark) Subject.GAMES else null, androidx.compose.foundation.rememberScrollState(), {})
                            } }
                            if (scene.name == "menu") Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 98.dp).widthIn(max = 470.dp).fillMaxWidth().padding(horizontal = 18.dp), contentAlignment = Alignment.BottomEnd) { TopicMenu(true, 0, {}) }
                            if (scene.name == "news") Pill("3 new stories", Modifier.align(Alignment.TopCenter).padding(top = 46.dp), R.drawable.ic_up) {}
                        }
                    }
                }
            }
        }
        for (s in scenes) {
            now = s
            if (s.name == "sources-folder") { rule.waitForIdle(); rule.onNodeWithText("Space").performSemanticsAction(SemanticsActions.OnClick) }
            shot(prefix + s.name)
        }
    }
}
