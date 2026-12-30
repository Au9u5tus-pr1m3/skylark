package com.prajwal.skylark.reader

import android.net.http.SslCertificate
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebView
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.prajwal.skylark.ui.SheetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ReaderTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun `the bundled list blocks trackers and leaves ordinary sites alone`() {
        val blocker = AdBlocker(ApplicationProvider.getApplicationContext())
        fun blocks(host: String) = blocker.blocks(host, "example.org", "https://example.org/")
        for (host in listOf("doubleclick.net", "securepubads.g.doubleclick.net", "google-analytics.com", "www.google-analytics.com"))
            assertTrue(host, blocks(host))
        for (host in listOf(
            "bbc.co.uk", "ichef.bbci.co.uk", "theguardian.com", "i.guim.co.uk", "techcrunch.com", "archive.org", "ia800100.us.archive.org",
            "ytimg.com", "i.ytimg.com", "googlevideo.com", "wp.com", "i0.wp.com", "cloudfront.net", "gstatic.com", "fonts.gstatic.com",
            "piano.io", "cdn.tinypass.com",
        )) assertFalse(host, blocks(host))
    }

    @Test fun `opens, switches blocking per site and closes`() {
        var open by mutableStateOf(true)
        var saves = 0
        compose.setContent {
            val sheet = remember { SheetState(CoroutineScope(Dispatchers.Main), true) { open = false } }
            MaterialTheme { if (open) ArticleSheet("http://www.example.com/story", "A story", false, sheet, false, { saves++ }, Modifier.fillMaxSize()) }
        }
        compose.onNodeWithText("example.com").assertIsDisplayed()
        compose.onNodeWithContentDescription("Save").performClick()
        compose.onNodeWithContentDescription("Blocking ads and trackers. Tap to allow them on example.com").performClick()
        compose.onNodeWithContentDescription("Ads allowed on example.com. Tap to block them").assertIsDisplayed()
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Open in browser").assertIsDisplayed()
        compose.runOnUiThread { open = false }
        compose.waitForIdle()
        compose.onNodeWithText("example.com").assertDoesNotExist()
        assertEquals(1, saves)
    }

    @Test fun `blocks in the page and never bypasses a certificate error`() {
        compose.setContent { val sheet = remember { SheetState(CoroutineScope(Dispatchers.Main), true) {} }; MaterialTheme { ArticleSheet("https://www.example.com/story", "A story", false, sheet, false, {}, Modifier.fillMaxSize()) } }
        compose.waitForIdle()
        val web = compose.runOnUiThread { compose.activity.window.decorView.find()!! }
        val client = shadowOf(web).webViewClient
        compose.runOnUiThread {
            assertEquals(403, client.shouldInterceptRequest(web, request("https://ads.doubleclick.net/x.js", false))!!.statusCode)
            assertEquals(null, client.shouldInterceptRequest(web, request("https://www.example.com/x.js", false)))
        }
        compose.onNodeWithText("1").assertExists()
        val handler = ReflectionHelpers.callConstructor(SslErrorHandler::class.java)
        compose.runOnUiThread { client.onReceivedSslError(web, handler, SslError(SslError.SSL_EXPIRED, SslCertificate("", "", Date(), Date()), "https://www.example.com/story")) }
        assertTrue(shadowOf(handler).wasCancelCalled())
        compose.onNodeWithText("The connection to www.example.com isn't secure, so the page wasn't opened.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("Try again").assertDoesNotExist()
    }

    private fun request(link: String, main: Boolean) = object : android.webkit.WebResourceRequest {
        override fun getUrl() = android.net.Uri.parse(link)
        override fun isForMainFrame() = main
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = mutableMapOf("Referer" to "https://www.example.com/")
    }

    private fun android.view.View.find(): WebView? = this as? WebView
        ?: (this as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { g.getChildAt(it).find() } }
}
