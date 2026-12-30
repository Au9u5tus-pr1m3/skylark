package com.prajwal.skylark.net

import com.prajwal.skylark.data.Catalog
import com.prajwal.skylark.data.Kind
import com.prajwal.skylark.data.Shorts
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Topic
import com.prajwal.skylark.feed.FeedParser
import com.prajwal.skylark.feed.canonicalUrl
import org.jsoup.Jsoup
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException

/** @param shorts the same channel's Shorts, where it makes any. */
class Candidate(val source: Source, val latest: List<String>, val shorts: Candidate? = null)

/** Turns whatever was typed or pasted into a source: a YouTube channel by name or link, a website, or a feed address. */
class AddSource(private val net: Net) {
    suspend fun find(pasted: String): Candidate {
        val text = pasted.trim()
        val url = when {
            text.startsWith("@") -> "https://www.youtube.com/$text"
            text.startsWith("http://") -> text.replaceFirst("http", "https")
            text.startsWith("https://") -> text
            text.contains('.') && !text.contains(' ') -> "https://$text"
            text.isEmpty() -> throw IOException("Type a YouTube channel’s name, or paste a link.")
            else -> return byName(text)
        }
        return if (Regex("^https://(www\\.|m\\.)?youtube\\.com/").containsMatchIn(url)) youtube(url) else website(url)
    }

    /** Most channels' addresses are their names run together: Johnny Harris is youtube.com/@johnnyharris. */
    private suspend fun byName(name: String): Candidate {
        fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 && it != "the" }.toSet()
        fun run(s: String) = s.lowercase().filter { it.isLetterOrDigit() }.removePrefix("the")
        // The channels Skylark already knows go by names that aren't always their addresses: Hank Green is youtube.com/@hankschannel.
        Catalog.sources.firstOrNull { it.kind == Kind.YOUTUBE && run(it.name) == run(name) }?.let { return youtube("https://www.youtube.com/channel/" + it.id.drop(3)) }
        val typed = words(name)
        val handle = name.filter { it.isLetterOrDigit() || it in "._-" }
        var near: Candidate? = null
        for (guess in listOf(handle, "the$handle", handle + "official", handle + "channel")) {
            val found = try { youtube("https://www.youtube.com/@$guess") } catch (e: IOException) { if (e is UnknownHostException || e is InterruptedIOException) throw e else continue }
            // A stranger may hold that address, so the channel's own name has to bear it out.
            val its = found.source.name
            if (run(its) == run(name) || typed.isNotEmpty() && words(its).containsAll(typed)) return found
            if (near == null && words(its).any { it in typed || run(name).contains(it) }) near = found
        }
        return near ?: throw IOException("No YouTube channel goes by exactly that name. Open the channel on YouTube, copy its link and paste it here.")
    }

    private suspend fun youtube(url: String): Candidate {
        val direct = Regex("/channel/(UC[A-Za-z0-9_-]{22})").find(url)?.groupValues?.get(1)
        val page = runCatching { net.get(url).body }.getOrElse { if (direct == null) throw it else "" }
        // Phones are sent the mobile page, which writes its quotes as \x22.
        val id = direct ?: Regex("""externalId(?:"|\\x22):\s*(?:"|\\x22)(UC[A-Za-z0-9_-]{22})""")
            .find(page)?.groupValues?.get(1)
            ?: throw IOException("Couldn’t find a channel there. Open the channel’s own page on YouTube and copy that link.")
        // The plain channel feed carries the channel's name. The ones for longer videos and for Shorts are titled only "Videos" and "Short videos".
        val named = FeedParser.parse(draft("yt-$id", Kind.YOUTUBE, url), net.get("https://www.youtube.com/feeds/videos.xml?channel_id=$id").body, System.currentTimeMillis())
        val name = named.title.ifEmpty { "YouTube channel" }
        val icon = Regex("""property="og:image" content="(https://yt3\.[^"=]+)""").find(page)?.groupValues?.get(1)?.let { "$it=s176-c-k-c0x00ffffff-no-rj" }
        // YouTube has no such feed for a channel that makes only one of the two.
        suspend fun check(s: Source) = try {
            FeedParser.parse(s, net.get(s.url).body, System.currentTimeMillis()).posts.takeIf { it.isNotEmpty() }?.let { ps -> Candidate(s, ps.take(3).map { it.title }) }
        } catch (e: IOException) { null }
        val shorts = check(Shorts.source(id, name, icon, builtIn = false))
        val longer = check(draft("yt-$id", Kind.YOUTUBE, Catalog.youtubeFeed(id)).copy(name = name, icon = icon))
        return longer?.let { Candidate(it.source, it.latest, shorts) } ?: shorts ?: throw IOException("$name hasn’t posted any videos.")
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
        return Candidate(draft.copy(icon = "https://www.google.com/s2/favicons?domain=${canonicalUrl(f.finalUrl).substringBefore('/')}&sz=128", name = parsed.title.ifEmpty { canonicalUrl(f.finalUrl).substringBefore('/') }.take(60)), parsed.posts.take(3).map { it.title })
    }

    private fun draft(id: String, kind: Kind, url: String) = Source(id, "", Topic.TECH, kind, url, builtIn = false)
}
