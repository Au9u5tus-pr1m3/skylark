package com.prajwal.skylark.net

import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.feed.Embeds
import com.prajwal.skylark.feed.FeedBuilder
import com.prajwal.skylark.feed.FeedParser
import com.prajwal.skylark.feed.excerptOf
import com.prajwal.skylark.feed.plain
import com.prajwal.skylark.feed.postId
import com.prajwal.skylark.feed.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * The stories Hacker News has voted up in the last two days. Its search service answers in one request;
 * some networks block addresses with "hacker" in them, so if one route fails the other is tried.
 */
class HackerNews(private val net: Net) {
    suspend fun top(source: Source, now: Long): List<Post> = try {
        search(source, now)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        try { database(source, now) } catch (c: CancellationException) { throw c } catch (_: Exception) { throw e }
    }

    internal suspend fun search(source: Source, now: Long): List<Post> {
        val since = (now - FeedBuilder.NEWS_WINDOW) / 1000
        val url = source.url + "?tags=story&hitsPerPage=60&numericFilters=points%3E%3D$MIN_POINTS,created_at_i%3E$since"
        return Json.parseToJsonElement(net.get(url).body).jsonObject["hits"]!!.jsonArray.mapNotNull { row ->
            val o = row.jsonObject
            post(source, o.str("objectID") ?: return@mapNotNull null, o.str("title"), o.str("url"), o.str("story_text"), o.int("points"), o.int("num_comments"), o["created_at_i"]!!.jsonPrimitive.long, now)
        }
    }

    internal suspend fun database(source: Source, now: Long): List<Post> = coroutineScope {
        val root = "https://hacker-news.firebaseio.com/v0"
        Json.parseToJsonElement(net.get("$root/topstories.json").body).jsonArray.take(40).map { id ->
            async { runCatching { Json.parseToJsonElement(net.get("$root/item/${id.jsonPrimitive.content}.json").body).jsonObject }.getOrElse { if (it is CancellationException) throw it else null } }
        }.awaitAll().filterNotNull().filter { it.int("score") >= MIN_POINTS && it.str("type") == "story" }
            .mapNotNull { o -> post(source, o.str("id")!!, o.str("title"), o.str("url"), o.str("text"), o.int("score"), o.int("descendants"), o["time"]!!.jsonPrimitive.long, now) }
    }

    private fun post(source: Source, id: String, title: String?, link: String?, text: String?, points: Int, comments: Int, time: Long, now: Long): Post? {
        val thread = "https://news.ycombinator.com/item?id=$id"
        val url = link?.replaceFirst("http://", "https://") ?: thread
        val video = Embeds.ofLink(url)
        return Post(
            id = postId(source.id, thread), sourceId = source.id, sourceName = source.name, topic = source.topic,
            title = plain(title ?: return null),
            excerpt = listOfNotNull(text?.let { excerptOf(it) }?.ifEmpty { null }, "$points points and $comments comments on Hacker News").joinToString("\n"),
            url = url, image = video?.let(FeedParser::thumbnail), videoId = video, commentsUrl = thread,
            publishedAt = minOf(time * 1000, now), fetchedAt = now,
        )
    }

    private fun JsonObject.int(key: String) = this[key]?.jsonPrimitive?.intOrNull ?: 0

    private companion object { const val MIN_POINTS = 150 }
}
