package com.prajwal.skylark

import android.graphics.Bitmap
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.prajwal.skylark.media.playerView
import com.prajwal.skylark.reader.FullScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Is the blank video box caused by the web view's layout size? The first player is as shipped, the second has its size set. */
@RunWith(AndroidJUnit4::class)
class PlayerVisibleTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun compare() {
        lateinit var shipped: WebView
        lateinit var sized: WebView
        val full = FullScreen(rule.activity)
        rule.setContent {
            Column(Modifier.fillMaxSize().background(Color(0xFF26303A)), verticalArrangement = Arrangement.spacedBy(40.dp, androidx.compose.ui.Alignment.CenterVertically)) {
                AndroidView({ playerView(it, "M7lc1UVf-VE", full) {}.also { w -> shipped = w } }, Modifier.fillMaxWidth().aspectRatio(16f / 9))
                AndroidView({ playerView(it, "M7lc1UVf-VE", full) {}.also { w -> sized = w; w.layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT) } }, Modifier.fillMaxWidth().aspectRatio(16f / 9))
            }
        }
        rule.waitForIdle()
        Thread.sleep(15_000)
        val js = "(function(){var f=document.querySelector('iframe'),r=f&&f.getBoundingClientRect();return JSON.stringify({window:[innerWidth,innerHeight],iframe:r&&[r.width,r.height],state:window.player&&player.getPlayerState&&player.getPlayerState()})})()"
        val out = StringBuilder()
        for ((name, web) in listOf("shipped" to shipped, "sized" to sized)) {
            val done = CountDownLatch(1)
            rule.runOnUiThread { web.evaluateJavascript(js) { out.appendLine("$name view=${web.width}x${web.height} $it"); done.countDown() } }
            done.await(10, TimeUnit.SECONDS)
        }
        val ui = InstrumentationRegistry.getInstrumentation()
        val dir = File(ui.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }
        File(dir, "probe.txt").writeText(out.toString())
        File(dir, "probe.png").outputStream().use { ui.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
