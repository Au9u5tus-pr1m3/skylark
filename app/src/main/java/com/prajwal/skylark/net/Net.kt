package com.prajwal.skylark.net

import com.prajwal.skylark.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class Fetched(val body: String, val etag: String?, val lastModified: String?, val finalUrl: String)

/** The server answered that nothing has changed since last time. */
class NotModified : IOException()

class Net(base: OkHttpClient = OkHttpClient()) {
    val client: OkHttpClient = base.newBuilder()
        // YouTube alone is nearly three hundred requests, and it answers them side by side.
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 20 })
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS)
        .addInterceptor { c ->
            val r = c.request()
            c.proceed(if (r.header("User-Agent") == null) r.newBuilder().header("User-Agent", USER_AGENT).build() else r)
        }.build()

    suspend fun get(url: String, etag: String? = null, lastModified: String? = null, maxBytes: Long = 4_000_000): Fetched {
        val req = Request.Builder().url(url).header("Accept-Language", "en-GB,en;q=0.9").apply {
            etag?.let { header("If-None-Match", it) }
            lastModified?.let { header("If-Modified-Since", it) }
        }.build()
        val res = client.newCall(req).await()
        return withContext(Dispatchers.IO) {
            res.use {
                if (it.code == 304) throw NotModified()
                if (!it.isSuccessful) throw IOException(when (it.code) { 401, 403 -> "the site refused (${it.code})"; 404, 410 -> "the page is gone (${it.code})"; 429 -> "the site is busy (429). It will try again later"; else -> "the site is having problems (${it.code})" })
                val source = it.body.source()
                source.request(maxBytes)
                val bytes = source.buffer.readByteArray(minOf(source.buffer.size, maxBytes))
                val charset = it.body.contentType()?.charset() ?: declaredCharset(bytes)
                Fetched(String(bytes, charset), it.header("ETag"), it.header("Last-Modified"), it.request.url.toString())
            }
        }
    }

    private fun declaredCharset(bytes: ByteArray) =
        Regex("""(?:encoding|charset)=["']?([A-Za-z0-9_-]+)""").find(String(bytes, 0, minOf(bytes.size, 600), Charsets.ISO_8859_1))
            ?.let { runCatching { charset(it.groupValues[1]) }.getOrNull() } ?: Charsets.UTF_8

    companion object {
        val USER_AGENT = "Skylark/${BuildConfig.VERSION_NAME} (personal feed reader; Android)"
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { if (cont.isActive) cont.resume(response) else response.close() }
    })
}
