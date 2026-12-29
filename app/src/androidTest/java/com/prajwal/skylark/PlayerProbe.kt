package com.prajwal.skylark

import android.os.Handler
import android.os.Looper
import android.webkit.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.prajwal.skylark.media.playerPage
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PlayerProbe {
    @Test fun probe() {
        val out = StringBuilder()
        val origin = "https://com.prajwal.skylark"
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            for (id in listOf("M7lc1UVf-VE")) for (how in listOf("data")) {
                lateinit var web: WebView
                s.onActivity { a ->
                    web = WebView(a)
                    web.settings.javaScriptEnabled = true; web.settings.domStorageEnabled = true; web.settings.mediaPlaybackRequiresUserGesture = false
                    web.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                            if (r.url.toString().contains("/embed/")) synchronized(out) { out.appendLine("$id $how embed referer=${r.requestHeaders["Referer"]} ${r.url.toString().take(260)}") }
                            return if (how == "url" && r.url.host == "com.prajwal.skylark") WebResourceResponse("text/html", "utf-8", playerPage(id).byteInputStream()) else null
                        }
                        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                            if (r.url.scheme == "skylark") { synchronized(out) { out.appendLine("$id $how ERROR ${r.url}") }; return true }
                            return false
                        }
                    }
                    a.addContentView(web, android.widget.FrameLayout.LayoutParams(900, 600))
                    if (how == "data") web.loadDataWithBaseURL(origin, playerPage(id), "text/html", "utf-8", null) else web.loadUrl("$origin/")
                }
                Thread.sleep(12_000)
                InstrumentationRegistry.getInstrumentation().let { i -> File(i.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }.resolve("probe.png").outputStream().use { i.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
                s.onActivity { web.evaluateJavascript("JSON.stringify([window.player&&player.getPlayerState&&player.getPlayerState(),window.player&&player.getCurrentTime&&player.getCurrentTime(),document.referrer,location.href])") { r -> synchronized(out) { out.appendLine("$id $how state $r") } } }
                Thread.sleep(1000)
                s.onActivity { web.destroy() }
            }
        }
        out.appendLine("webview " + WebView.getCurrentWebViewPackage()?.versionName)
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }.resolve("probe.txt").writeText(out.toString())
    }
}
