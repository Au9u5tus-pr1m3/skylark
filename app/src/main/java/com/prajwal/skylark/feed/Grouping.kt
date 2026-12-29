package com.prajwal.skylark.feed

import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Story
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Puts posts about the same event together. Two posts match when they link to the same article,
 * or when their headlines, backed up by their summaries, share enough unusual words: a word most
 * headlines use counts for little, a name only two of them use counts for a lot.
 *
 * The limits were set on 162 real headlines from 29 December 2026, where every pair above them was
 * the same story and the first false match sat well below.
 */
object Grouping {
    private const val WINDOW = 36 * 3_600_000L
    private const val MIN_HEADLINE = 0.30
    private const val MIN_TOTAL = 0.52
    private const val MIN_SHARED = 3
    private val stop = ("a an the of to in on for and or but with from by at as is are was were be been has have had will would can could may might " +
        "it its this that these those he she they we you i his her their our your my not no new says say said after before over under into out up down " +
        "how why what when who where which more most than then about just now all also amid via us uk get gets first year years day week").split(" ").toSet()

    fun tokens(title: String): Set<String> = title.lowercase()
        .replace(Regex("[’']s\\b"), "").replace(Regex("(?<=\\d)[,.](?=\\d)"), "_")
        .split(Regex("[^\\p{L}\\p{N}_]+")).filter { it.isNotEmpty() }
        .filter { (it.length > 1 || it[0].isDigit()) && it !in stop }
        .map { if (it.length > 4 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }
        .toSet()

    fun group(posts: List<Post>, official: Set<String> = emptySet()): List<Story> {
        val headlines = Similarity(posts.associate { it.id to tokens(it.title) })
        val full = Similarity(posts.associate { it.id to tokens(it.title + " " + if (it.sourceId == "hn" || it.sourceId.endsWith("-trending")) "" else it.excerpt) })
        val url = posts.associate { it.id to canonicalUrl(it.url) }

        fun same(a: Post, b: Post): Boolean {
            if (url[a.id] == url[b.id]) return true
            if (a.sourceId == b.sourceId) return a.title == b.title
            if (abs(a.publishedAt - b.publishedAt) > WINDOW) return false
            if (headlines.shared(a.id, b.id) < MIN_SHARED) return false
            val h = headlines.of(a.id, b.id)
            return h >= MIN_HEADLINE && h + full.of(a.id, b.id) >= MIN_TOTAL
        }

        // Compare only with a group's first post, so a chain of loose matches cannot run different stories together.
        val groups = ArrayList<MutableList<Post>>()
        for (p in posts.sortedBy { it.publishedAt }) {
            val home = groups.firstOrNull { same(it.first(), p) }
            if (home != null) home += p else groups += mutableListOf(p)
        }
        return groups.map { g ->
            val lead = g.sortedWith(
                compareByDescending<Post> { it.sourceId in official }.thenBy { it.sourceId == "hn" }
                    .thenByDescending { it.image != null }.thenBy { it.publishedAt },
            ).first()
            Story(lead, g.filter { it.sourceId != lead.sourceId }.distinctBy { it.sourceId })
        }
    }

    /** How alike two word sets are, from 0 to 1, with rarer words weighing more. */
    private class Similarity(private val words: Map<String, Set<String>>) {
        private val seenIn = HashMap<String, Int>().apply { words.values.forEach { ts -> ts.forEach { merge(it, 1, Int::plus) } } }
        private val n = words.size.coerceAtLeast(20).toDouble()
        private fun weight(t: String) = ln(1 + n / (seenIn[t] ?: 1)).let { it * it }
        private val size = words.mapValues { (_, ts) -> sqrt(ts.sumOf(::weight)) }

        fun shared(a: String, b: String) = (words.getValue(a) intersect words.getValue(b)).size
        fun of(a: String, b: String): Double {
            val total = size.getValue(a) * size.getValue(b)
            return if (total == 0.0) 0.0 else (words.getValue(a) intersect words.getValue(b)).sumOf(::weight) / total
        }
    }
}
