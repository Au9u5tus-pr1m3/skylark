package com.prajwal.skylark.reader

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal enum class LinkAction { LOAD, OPEN_OUTSIDE, IGNORE }

/** What to do with a link followed inside an article. */
internal fun linkAction(scheme: String?, mainFrame: Boolean, tapped: Boolean) = when (scheme?.lowercase()) {
    "http", "https" -> LinkAction.LOAD
    "about", "data", "blob" -> if (mainFrame) LinkAction.IGNORE else LinkAction.LOAD
    "mailto", "tel", "market" -> if (tapped) LinkAction.OPEN_OUTSIDE else LinkAction.IGNORE
    else -> LinkAction.IGNORE
}

internal fun Context.openOutside(uri: Uri) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "No app on this phone can open that", Toast.LENGTH_SHORT).show()
    }
}

internal fun WebSettings.harden() {
    allowFileAccess = false
    allowContentAccess = false
    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    safeBrowsingEnabled = true
    setGeolocationEnabled(false)
}

internal fun WebView.dispose() {
    stopLoading()
    (parent as? ViewGroup)?.removeView(this)
    destroy()
}

/** Shows a page's full-screen video over the whole window, including anything Compose has drawn. */
internal class FullScreen(private val activity: Activity?) {
    var active by mutableStateOf(false)
        private set
    private var frame: FrameLayout? = null
    private var callback: WebChromeClient.CustomViewCallback? = null
    private var orientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    fun enter(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (activity == null || active) return callback.onCustomViewHidden()
        this.callback = callback
        frame = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            (activity.window.decorView as ViewGroup).addView(this, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        orientation = activity.requestedOrientation
        // Lets the picture turn with the phone even when the rest of the phone is locked to portrait.
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        bars(activity).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        active = true
    }

    fun exit() {
        if (activity == null || !active) return
        active = false
        frame?.let { it.removeAllViews(); (it.parent as? ViewGroup)?.removeView(it) }
        frame = null
        activity.requestedOrientation = orientation
        bars(activity).show(WindowInsetsCompat.Type.systemBars())
        callback?.onCustomViewHidden()
        callback = null
    }

    private fun bars(activity: Activity) = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
}
