package com.prajwal.skylark.feed

import com.prajwal.skylark.data.Kind
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Source
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

class ParsedFeed(val title: String, val posts: List<Post>)

object FeedParser {
    private const val KEEP = 30
    private val videoLink = Regex("""(?:youtube(?:-nocookie)?\.com/(?:watch\?v=|embed/)|youtu\.be/)([A-Za-z0-9_-]{11})""")

    fun looksLikeFeed(body: String) = Regex("<(rss|feed|rdf:RDF)[\\s>]", RegexOption.IGNORE_CASE).containsMatchIn(body.take(2000))

    fun parse(source: Source, body: String, now: Long): ParsedFeed {
        if (source.kind == Kind.PAPERS) return ParsedFeed(source.name, papers(source, body, now))
        require(looksLikeFeed(body)) { "Not a feed" }
        val doc = Jsoup.parse(body, source.url, Parser.xmlParser())
        val title = plain((doc.selectFirst("channel > title") ?: doc.selectFirst("feed > title"))?.text().orEmpty())
        val posts = doc.select("item, entry").mapNotNull { runCatching { post(source, it, now) }.getOrNull() }
            .distinctBy { it.id }.sortedByDescending { it.publishedAt }.take(KEEP)
        return ParsedFeed(title, posts)
    }

    private fun Element.child(vararg names: String): String? =
        names.firstNotNullOfOrNull { n -> children().firstOrNull { it.tagName().equals(n, true) }?.let { it.wholeText().trim() }?.takeIf { it.isNotEmpty() } }

    private fun post(source: Source, e: Element, now: Long): Post? {
        val title = plain(e.child("title") ?: return null).trimStart(':', ' ').ifEmpty { return null }
        val link = (e.children().filter { it.tagName() == "link" && it.hasAttr("href") }
            .let { ls -> ls.firstOrNull { it.attr("rel") in setOf("", "alternate") } ?: ls.firstOrNull() }?.attr("abs:href")
            ?: e.child("link") ?: e.child("guid")).orEmpty().trim()
        if (!link.startsWith("http")) return null
        val html = e.child("content:encoded", "content").orEmpty()
        val summary = e.child("description", "summary", "media:description")
            ?: e.getElementsByTag("media:description").firstOrNull()?.wholeText().orEmpty()
        // An undated item is treated as old: showing a source's whole back catalogue as news would be worse than missing it.
        val date = e.child("pubDate", "published", "dc:date", "updated")?.let(::parseDate) ?: 0L
        val isHn = source.id == "hn"
        val videoId = if (source.kind == Kind.YOUTUBE) e.child("yt:videoId") ?: videoLink.find(link)?.groupValues?.get(1)
        else videoLink.find(html)?.groupValues?.get(1)?.takeIf { source.id == "sotw" || source.id == "open-culture" }
        return Post(
            id = postId(source.id, e.child("guid", "id") ?: link),
            sourceId = source.id, sourceName = source.name, topic = source.topic,
            title = title,
            excerpt = when {
                isHn -> hackerNewsLine(summary)
                source.kind == Kind.YOUTUBE -> excerptOf(videoAbout(summary), 200)
                else -> excerptOf(summary).ifEmpty { excerptOf(html) }.removePrefix(title).trimStart()
            },
            url = link.replaceFirst("http://", "https://"),
            image = if (source.kind == Kind.YOUTUBE) "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" else image(e, html, summary, link),
            videoId = videoId,
            commentsUrl = e.child("comments")?.takeIf { it.startsWith("http") && isHn },
            publishedAt = minOf(date, now), fetchedAt = now,
        )
    }

    /** The opening lines of a video description, before the links and sponsors start. */
    private fun videoAbout(text: String) = text.lineSequence().map { it.trim() }
        .takeWhile { !it.contains(Regex("https?://|\\d% off|sponsor|squarespace|subscribe|patreon", RegexOption.IGNORE_CASE)) }
        .filter { it.isNotEmpty() }.joinToString(" ").replace(Regex("(^|\\s)#[\\p{L}\\p{N}_]+"), "").trim().let { if (it.endsWith(':')) "" else it }

    private fun hackerNewsLine(html: String): String {
        val t = plain(html)
        val points = Regex("Points: (\\d+)").find(t)?.groupValues?.get(1) ?: return ""
        val comments = Regex("# Comments: (\\d+)").find(t)?.groupValues?.get(1) ?: "0"
        return "$points points and $comments comments on Hacker News"
    }

    /** Biggest declared picture first, then the first real one inside the article text. */
    private fun image(e: Element, html: String, summary: String, base: String): String? {
        val declared = e.getAllElements().filter { it.tagName() in setOf("media:content", "media:thumbnail", "enclosure") && it.hasAttr("url") }
            .filter { m ->
                val type = m.attr("type") + m.attr("medium")
                type.contains("image") || (type.isEmpty() && !m.attr("url").contains(Regex("\\.(mp3|mp4|m4a|webm)", RegexOption.IGNORE_CASE)))
            }
            .maxByOrNull { (it.attr("width").toIntOrNull() ?: 0) + if (it.tagName() == "media:thumbnail") 0 else 1 }?.attr("url")
        val found = declared ?: sequenceOf(html, summary).filter { it.contains("<img") }
            .flatMap { Jsoup.parse(it, base).select("img[src]").asSequence() }
            .firstOrNull { img ->
                val w = img.attr("width").toIntOrNull()
                (w == null || w >= 200) && !img.attr("src").contains(Regex("pixel|tracker|feedburner|gravatar|emoji|\\.svg|1x1|/smilies/", RegexOption.IGNORE_CASE))
            }?.attr("abs:src")
        return found?.trim()?.replaceFirst("http://", "https://")?.takeIf { it.startsWith("https://") }
            // BBC and the Guardian hand out thumbnails; both serve the same picture larger.
            ?.replace(Regex("(ichef\\.bbci\\.co\\.uk/(?:ace/standard|news))/\\d+/"), "$1/976/")
    }

    private fun papers(source: Source, body: String, now: Long): List<Post> =
        Json.parseToJsonElement(body).jsonArray.mapNotNull { row ->
            val o = row.jsonObject
            val p = o["paper"]!!.jsonObject
            val id = p.str("id") ?: return@mapNotNull null
            val votes = p["upvotes"]?.jsonPrimitive?.intOrNull ?: 0
            votes to Post(
                id = postId(source.id, id), sourceId = source.id, sourceName = source.name, topic = source.topic,
                title = plain(p.str("title") ?: return@mapNotNull null),
                excerpt = excerptOf(p.str("summary").orEmpty()),
                url = "https://arxiv.org/abs/$id",
                image = o.str("thumbnail"),
                publishedAt = minOf((p.str("submittedOnDailyAt") ?: o.str("publishedAt"))?.let(::parseDate) ?: 0L, now), fetchedAt = now,
            )
        }.sortedByDescending { it.first }.take(5).map { it.second }
}

fun JsonObject.str(key: String): String? = (this[key] as? JsonElement)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }?.takeIf { it.isNotBlank() }
