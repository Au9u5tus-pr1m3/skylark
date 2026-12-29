package com.prajwal.skylark.feed

import org.jsoup.Jsoup

/** Finds the YouTube video inside an article, so that it can play on the post itself. */
object Embeds {
    private val frame = Regex("""youtube(?:-nocookie)?\.com/embed/([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])""", RegexOption.IGNORE_CASE)
    private val lite = Regex("""<lite-youtube[^>]+videoid=["']([A-Za-z0-9_-]{11})["']""", RegexOption.IGNORE_CASE)
    private val link = Regex("""^https?://(?:(?:www\.|m\.)?youtube\.com/watch\?(?:[^#]*&)?v=|youtu\.be/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])""")

    /** Playlists and live streams use a word of the same length where a video's id would be. */
    private val notVideos = setOf("videoseries", "live_stream")

    private fun ids(html: String): List<String> = html.replace("\\/", "/").let { h ->
        (frame.findAll(h) + lite.findAll(h)).map { it.groupValues[1] }.filter { it.lowercase() !in notVideos }.distinct().toList()
    }

    /** For a post that is itself a link to a video. */
    fun ofLink(url: String): String? = link.find(url)?.groupValues?.get(1)

    /** For the article text some feeds carry. */
    fun inText(html: String): String? = if (html.contains("youtube", true)) ids(html).firstOrNull() else null

    /** For a whole web page: a video in the article itself, not one the site shows beside every story. */
    fun inPage(html: String): String? {
        if (!html.contains("youtube", true)) return null
        val doc = Jsoup.parse(html)
        doc.select("aside, nav, footer, [class*=related], [class*=sidebar], [class*=recirc], [class*=newsletter]").remove()
        doc.select("article, [itemprop=articleBody], main, [role=main]").forEach { a -> ids(a.outerHtml()).firstOrNull()?.let { return it } }
        return ids(doc.outerHtml()).singleOrNull()
    }
}
