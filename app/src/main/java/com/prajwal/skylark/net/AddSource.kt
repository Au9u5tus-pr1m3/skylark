package com.prajwal.skylark.net

import com.prajwal.skylark.data.Catalog
import com.prajwal.skylark.data.Kind
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.feed.FeedParser
import com.prajwal.skylark.feed.canonicalUrl
import org.jsoup.Jsoup
import java.io.IOException

class Candidate(val source: Source, val latest: List<String>)

/** Turns whatever link was pasted into a feed: a feed address, a website, or a YouTube channel. */
class AddSource(private val net: Net) {
    suspend fun find(pasted: String): Candidate {
        val text = pasted.trim()
        val url = when {
            text.startsWith("@") -> "https://www.youtube.com/$text"
            text.startsWith("http://") -> text.replaceFirst("http", "https")
            text.startsWith("https://") -> text
            text.contains('.') && !text.contains(' ') -> "https://$text"
            else -> throw IOException("That doesn’t look like a link. Paste a website, feed or YouTube channel address.")
        }
        return if (Regex("^https://(www\\.|m\\.)?youtube\\.com/").containsMatchIn(url)) youtube(url) else website(url)
    }

    private suspend fun youtube(url: String): Candidate {
        val direct = Regex("/channel/(UC[A-Za-z0-9_-]{22})").find(url)?.groupValues?.get(1)
        // Phones are sent the mobile page, which writes its quotes as \x22.
        val id = direct ?: Regex("""externalId(?:"|\\x22):\s*(?:"|\\x22)(UC[A-Za-z0-9_-]{22})""")
            .find(net.get(url).body)?.groupValues?.get(1)
            ?: throw IOException("Couldn’t find a channel there. Open the channel’s own page on YouTube and copy that link.")
        // The plain channel feed carries the channel's name; the Shorts-free one is titled only "Videos".
        val named = FeedParser.parse(draft("yt-$id", Kind.YOUTUBE, url), net.get("https://www.youtube.com/feeds/videos.xml?channel_id=$id").body, System.currentTimeMillis())
        return Candidate(draft("yt-$id", Kind.YOUTUBE, Catalog.youtubeFeed(id)).copy(name = named.title.ifEmpty { "YouTube channel" }), named.posts.take(3).map { it.title })
    }

    private suspend fun website(url: String): Candidate {
        val page = net.get(url)
        candidate(page)?.let { return it }
        val linked = Jsoup.parse(page.body, page.finalUrl)
            .select("link[rel=alternate][type=application/rss+xml], link[rel=alternate][type=application/atom+xml]")
            .map { it.attr("abs:href") }.filter { !it.contains("comments", true) }
        val root = Regex("^https://[^/]+").find(page.finalUrl)?.value ?: url
        for (guess in (linked + listOf("$root/feed", "$root/rss.xml", "$root/rss")).distinct().take(6))
            runCatching { net.get(guess) }.getOrNull()?.let(::candidate)?.let { return it }
        throw IOException("This site doesn’t seem to offer a feed, so Skylark can’t follow it.")
    }

    private fun candidate(f: Fetched): Candidate? {
        if (!FeedParser.looksLikeFeed(f.body)) return null
        val draft = draft("my-" + canonicalUrl(f.finalUrl), Kind.RSS, f.finalUrl)
        val parsed = FeedParser.parse(draft, f.body, System.currentTimeMillis())
        if (parsed.posts.isEmpty()) return null
        return Candidate(draft.copy(name = parsed.title.ifEmpty { canonicalUrl(f.finalUrl).substringBefore('/') }.take(60)), parsed.posts.take(3).map { it.title })
    }

    private fun draft(id: String, kind: Kind, url: String) = Source(id, "", Topic.TECH, kind, url, builtIn = false)
}
