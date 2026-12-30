package com.prajwal.skylark.feed

import com.prajwal.skylark.data.Kind
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Topic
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

    /** What marks a project as being about AI, in its name or its one-line description. */
    private val aboutAi = Regex(
        """\b(ai|a\.i\.|agi|llms?|gpt|agents?|agentic|claude|codex|gemini|openai|anthropic|mcp|rag|prompts?|chatbots?|copilot|inference|embeddings?|diffusion|transformers?|neural|""" +
            """machine learning|deep learning|reinforcement learning|fine-?tun\w*|text-to-\w+|speech[- ]recognition|tts|vision[- ]language|multimodal|language models?)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun looksLikeFeed(body: String) = Regex("<(rss|feed|rdf:RDF)[\\s>]", RegexOption.IGNORE_CASE).containsMatchIn(body.take(2000))

    fun parse(source: Source, body: String, now: Long): ParsedFeed {
        when (source.kind) {
            Kind.PAPERS -> return ParsedFeed(source.name, papers(source, body, now))
            Kind.TRENDING_MODELS -> return ParsedFeed(source.name, models(source, body, now))
            else -> Unit
        }
        require(looksLikeFeed(body)) { "Not a feed" }
        val doc = Jsoup.parse(body, source.url, Parser.xmlParser())
        if (source.kind == Kind.TRENDING_REPOS) return ParsedFeed(source.name, repos(source, doc, now))
        val title = plain((doc.selectFirst("channel > title") ?: doc.selectFirst("feed > title"))?.text().orEmpty())
        val usual = if (source.kind == Kind.YOUTUBE) usualLines(doc.getElementsByTag("media:description").map { it.wholeText() }) else emptySet()
        val endings = if (source.topic == Topic.SHORTS) usualEndings(doc.select("entry").mapNotNull { it.child("title")?.let(::plain) }) else null
        val posts = doc.select("item, entry").mapNotNull { runCatching { if (endings != null) short(source, it, now, usual, endings) else post(source, it, now, usual) }.getOrNull() }
            .distinctBy { it.id }.sortedByDescending { it.publishedAt }.take(KEEP)
        return ParsedFeed(title, posts)
    }

    private fun Element.child(vararg names: String): String? =
        names.firstNotNullOfOrNull { n -> children().firstOrNull { it.tagName().equals(n, true) }?.let { it.wholeText().trim() }?.takeIf { it.isNotEmpty() } }

    private fun post(source: Source, e: Element, now: Long, usual: Set<String>): Post? {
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
        val videoId = e.child("yt:videoId") ?: Embeds.ofLink(link) ?: Embeds.inText(html) ?: Embeds.inText(summary)
        return Post(
            id = postId(source.id, e.child("guid", "id") ?: link),
            sourceId = source.id, sourceName = source.name, topic = source.topic,
            title = title,
            excerpt = if (source.kind == Kind.YOUTUBE) excerptOf(aboutVideo(summary, usual), 260)
            else excerptOf(summary).ifEmpty { excerptOf(html) }.removePrefix(title).trimStart(),
            url = link.replaceFirst("http://", "https://"),
            image = if (source.kind == Kind.YOUTUBE) thumbnail(videoId!!) else image(e, html, summary, link),
            videoId = videoId,
            publishedAt = minOf(date, now), fetchedAt = now,
        )
    }

    /** There are plenty more where the ones that are really adverts came from. */
    private fun short(source: Source, e: Element, now: Long, usual: Set<String>, endings: Set<String>): Post? {
        val p = post(source, e, now, usual) ?: return null
        if (isAdvert(p.title, e.getElementsByTag("media:description").firstOrNull()?.wholeText().orEmpty())) return null
        val title = shortTitle(p.title, source.name, endings).ifEmpty { return null }
        return p.copy(title = title, excerpt = p.excerpt.takeUnless { it.trimEnd('.', '!', '?').equals(title.trimEnd('.', '!', '?'), ignoreCase = true) }.orEmpty(), image = uprightThumbnail(p.videoId!!))
    }

    fun thumbnail(videoId: String) = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    /** The whole upright picture. Nearly every Short has one. */
    fun uprightThumbnail(videoId: String) = "https://i.ytimg.com/vi/$videoId/oar2.jpg"

    /** The day's most starred projects, keeping the ones about AI. */
    private fun repos(source: Source, doc: Element, now: Long): List<Post> {
        val day = doc.selectFirst("channel > pubDate, channel > lastBuildDate")?.text()?.let(::parseDate) ?: now
        return doc.select("item").mapNotNull { e ->
            val name = e.child("title") ?: return@mapNotNull null
            val about = Jsoup.parse(e.child("description").orEmpty()).selectFirst("p")?.text().orEmpty()
                .replace(Regex("""https?://\S+|[\p{So}\p{Cn}\uFE0F]"""), "").replace(Regex("\\s+"), " ").trim()
            if (!aboutAi.containsMatchIn(name.replace('-', ' ') + " " + about)) return@mapNotNull null
            Post(
                id = postId(source.id, name), sourceId = source.id, sourceName = source.name, topic = source.topic,
                title = name.substringAfter('/'), excerpt = listOf(excerptOf(about), "By ${name.substringBefore('/')}. One of today’s most starred projects on GitHub.").filter { it.isNotEmpty() }.joinToString("\n"),
                url = e.child("link") ?: "https://github.com/$name", image = "https://opengraph.githubassets.com/1/$name",
                publishedAt = minOf(day, now), fetchedAt = now,
            )
        }.take(6).spreadOut(now, 2)
    }

    /** Models under a fortnight old that are climbing. One is news on the day it first shows up here, not on the day it was uploaded. */
    private fun models(source: Source, body: String, now: Long): List<Post> = Json.parseToJsonElement(body).jsonArray.mapNotNull { row ->
        val o = row.jsonObject
        val name = o.str("id") ?: return@mapNotNull null
        val made = o.str("createdAt")?.let(::parseDate) ?: return@mapNotNull null
        if (now - made > 14 * 86_400_000L) return@mapNotNull null
        val task = o.str("pipeline_tag")?.replace('-', ' ')?.replace(Regex("^image text to text$"), "text and image")?.replaceFirstChar(Char::uppercase)
        Post(
            id = postId(source.id, name), sourceId = source.id, sourceName = source.name, topic = source.topic,
            title = name.substringAfter('/'),
            excerpt = "${task ?: "AI"} model by ${name.substringBefore('/')}. ${"%,d".format(o["likes"]?.jsonPrimitive?.intOrNull ?: 0)} likes, and trending on Hugging Face.",
            url = "https://huggingface.co/$name", image = "https://cdn-thumbnails.huggingface.co/social-thumbnails/models/$name.png",
            publishedAt = now, fetchedAt = now,
        )
    }.take(4).spreadOut(now, 1)

    /** A trending list has an order but no times. Placing its entries hours apart mixes them in with the day's news instead of stacking them on top of it. */
    private fun List<Post>.spreadOut(now: Long, firstHour: Int) = mapIndexed { i, p -> p.copy(publishedAt = minOf(p.publishedAt, now - (firstHour + 3 * i) * 3_600_000L)) }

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
