package com.prajwal.skylark.media

import android.content.ComponentName
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.prajwal.skylark.net.Archives
import com.prajwal.skylark.net.Net
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MediaTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun `the player's page is given a height, or the video plays unseen`() {
        val stage = VideoStage(compose.activity, compose.activity)
        compose.runOnUiThread { stage.play("post", "dQw4w9WgXcQ") }
        val web = (stage.frame as android.view.ViewGroup).getChildAt(0) as android.webkit.WebView
        assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, web.layoutParams.height)
        assertEquals("post", stage.postId)
        compose.runOnUiThread { stage.stop() }
        assertNull(stage.postId)
    }

    @Test fun `a bad video id never reaches the page`() {
        assertFalse(isVideoId("abc');alert("))
        assertFalse(isVideoId("dQw4w9WgXcQ\n"))
        assertTrue(playerPage("dQw4w9WgXcQ", false, true).contains("{ id: 'dQw4w9WgXcQ', quiet: false, again: true }"))
        val stage = VideoStage(compose.activity, compose.activity)
        compose.runOnUiThread { stage.play("post", "nope") }
        assertNull(stage.postId)
    }

    @Test fun `explains why a video can't play`() {
        for (code in listOf("101", "150", "153")) assertEquals(Problem.NOT_HERE, Problem.of(code))
        assertEquals(Problem.GONE, Problem.of("100"))
        assertEquals(Problem.FAILED, Problem.of("offline"))
    }

    @Test fun `skips a broken track but not a lost connection`() {
        fun callsAfter(code: Int, hasNext: Boolean): List<String> {
            val calls = mutableListOf<String>()
            val player = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
                if (method.name == "hasNextMediaItem") hasNext else { calls += method.name; null }
            } as Player
            SkipBroken(player).onPlayerError(PlaybackException("", null, code))
            return calls
        }
        assertEquals(listOf("seekToNextMediaItem", "prepare"), callsAfter(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, hasNext = true))
        assertEquals(emptyList<String>(), callsAfter(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, hasNext = false))
        assertEquals(emptyList<String>(), callsAfter(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, hasNext = true))
    }

    private fun player(answer: () -> String) = ConcertPlayer(app, Archives(Net(OkHttpClient.Builder().addInterceptor {
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(answer().toResponseBody()).build()
    }.build())))

    private fun ConcertPlayer.await(until: (NowPlaying?) -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!until(now.value)) {
            check(System.currentTimeMillis() < end) { "Still ${now.value}" }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test fun `a failed fetch sets an error`() {
        val asked = java.util.concurrent.CountDownLatch(1)
        val player = player { asked.await(); throw IOException("offline") }
        player.play("gd1977", "Grateful Dead")
        assertTrue(player.now.value!!.loading)
        asked.countDown()
        player.await { it?.error != null }
        assertFalse(player.now.value!!.loading)
        player.stop()
        assertNull(player.now.value)
    }

    @Test fun `an empty concert sets an error`() {
        val player = player { """{"files":[{"name":"notes.txt"}]}""" }
        player.play("gd1977", "Grateful Dead")
        player.await { it?.error == "This concert has no recordings that can be played here." }
    }

    @Test fun `queues every track in the service`() {
        val service = Robolectric.buildService(ConcertService::class.java).create()
        val intent = Intent("androidx.media3.session.MediaSessionService").setComponent(ComponentName(app, ConcertService::class.java))
        shadowOf(app).setComponentNameAndServiceForBindService(intent.component, service.get().onBind(intent))
        var fetches = 0
        val player = player { fetches++; """{"files":[{"name":"t01.mp3","title":"Bertha"},{"name":"t02.mp3","title":"Loser"}]}""" }
        player.play("gd1977", "Grateful Dead")
        player.await { it?.count == 2 }
        assertEquals("Bertha", player.now.value!!.track)
        player.next()
        player.await { it?.index == 1 && it.track == "Loser" }
        player.toggle()
        player.play("gd1977", "Grateful Dead")
        assertEquals("playing the loaded concert again resumes it", 1, fetches)
        player.stop()
        assertNull(player.now.value)
        service.destroy()
    }
}
