package com.prajwal.skylark.reader

import android.content.Context
import android.util.Log
import java.util.concurrent.FutureTask
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread

/** Cheap to create: the list is read once per process, on its own thread. */
class AdBlocker(context: Context) {
    private val rules = shared(context.applicationContext)

    /** Waits for the list if it is still loading, so call it from the WebView's request thread rather than the main one. */
    fun blocks(requestHost: String, pageHost: String, referer: String?): Boolean =
        rules.get().blocks(requestHost, pageHost, referer)

    private companion object {
        var loading: FutureTask<BlockRules>? = null

        @Synchronized
        fun shared(context: Context) = loading ?: FutureTask { load(context) }.also {
            loading = it
            thread(name = "blocklist", block = it::run)
        }

        /** Pages still work without the list, so a failure here only means nothing is blocked. */
        fun load(context: Context) = BlockRules(
            runCatching {
                GZIPInputStream(context.assets.open("blocklist.bin")).bufferedReader().useLines { it.toHashSet() }
            }.onFailure { Log.w("AdBlocker", "Couldn't read the blocklist", it) }.getOrDefault(emptySet()),
        )
    }
}
