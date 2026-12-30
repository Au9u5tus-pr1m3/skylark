package com.prajwal.skylark.feed

import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Shorts
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Story
import com.prajwal.skylark.data.Subject
import com.prajwal.skylark.data.Topic
import kotlin.random.Random

object FeedBuilder {
    const val NEWS_WINDOW = 48 * 3_600_000L
    private const val HOUR = 3_600_000L
    private const val BOOST_PER_OUTLET = 3 * HOUR
    private const val MAX_BOOST = 12 * HOUR
    private const val PER_SOURCE = 10

    /** A channel with a Short from the last three days has its turn before the ones without. */
    private const val FRESH = 72 * HOUR

    /** GitHub lists the marks a project's build machines leave among its releases, such as "trunk/555a33747e07". */
    private val buildMark = Regex("^(trunk|ciflow|viable|nightly|main|master)/|[0-9a-f]{12,}", RegexOption.IGNORE_CASE)

    /** Newest first, with each extra outlet covering a story worth three hours of freshness. */
    fun score(s: Story): Long =
        s.all.minOf { it.publishedAt } + minOf((s.outlets.size - 1) * BOOST_PER_OUTLET, MAX_BOOST)

    fun news(posts: List<Post>, sources: List<Source>, now: Long): List<Story> {
        val official = sources.filter { it.official }.map { it.id }.toSet()
        val real = posts.filterNot { it.sourceId.startsWith("gh-") && buildMark.containsMatchIn(it.title) }
        // A project that releases every day is news once: only its latest version matters.
        val latest = real.filter { it.sourceId.startsWith("gh-") && it.url.contains("/releases/") }.groupBy { it.sourceId }.mapValues { (_, ps) -> ps.maxOf { it.publishedAt } }
        val recent = real.filter { it.topic.isNews && now - it.publishedAt <= NEWS_WINDOW && it.publishedAt == (latest[it.sourceId] ?: it.publishedAt) }
        val perSource = HashMap<String, Int>()
        return Grouping.group(recent, official).sortedByDescending(::score)
            .filter { s -> s.outlets.size > 1 || perSource.merge(s.lead.sourceId, 1, Int::plus)!! <= PER_SOURCE }
    }

    private fun <T> turns(lists: List<List<T>>): List<T> =
        (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }

    /** Each source's posts, newest first, with the sources in an order that is the same for the same [random]. */
    private fun bySource(posts: List<Post>, random: Random) =
        posts.groupBy { it.sourceId }.toSortedMap().values.map { ps -> ps.sortedByDescending { it.publishedAt } }.shuffled(random)

    /** Takes turns between topics, and between sources within a topic, so a busy site cannot crowd out a quiet one. Shorts have rules of their own. */
    fun inspiration(posts: List<Post>, seed: Int): List<Story> {
        val random = Random(seed)
        val byTopic = Topic.entries.filter { !it.isNews && it != Topic.SHORTS }.shuffled(random).map { topic -> turns(bySource(posts.filter { it.topic == topic }, random)) }
        return turns(byTopic).map { Story(it) }
    }

    /**
     * Goes round the subjects, and in each one round its channels, so that every channel comes up once before any comes
     * up twice. Each main subject has a place in every round. The others share two.
     */
    fun shorts(posts: List<Post>, now: Long, seed: Int): List<Story> {
        val random = Random(seed)
        val (main, others) = posts.filter { it.topic == Topic.SHORTS }.groupBy { Shorts.subjectOf(it.sourceId) }.toSortedMap().toList().shuffled(random)
            .map { (subject, ps) -> subject to turns(bySource(ps, random).sortedBy { now - it.first().publishedAt > FRESH }) }
            .partition { it.first.main }
        val rest = ArrayDeque(turns(others.map { it.second }))
        fun one() = listOfNotNull(rest.removeFirstOrNull())
        val rounds = (0 until (main.maxOfOrNull { it.second.size } ?: 0)).flatMap { i ->
            val round = main.mapNotNull { it.second.getOrNull(i) }
            round.take(3) + one() + round.drop(3) + one()
        }
        return (rounds + rest).map { Story(it) }
    }

    /** A Short after every story, and after every second story something from the other topics too. */
    fun home(posts: List<Post>, sources: List<Source>, seen: Set<String>, now: Long, seed: Int): List<FeedItem> {
        val news = news(posts, sources, now).filter { s -> s.all.none { it.id in seen } }
        val unseen = posts.filter { it.id !in seen }
        val shorts = ArrayDeque(shorts(unseen, now, seed))
        val ideas = ArrayDeque(inspiration(unseen, seed))
        val out = ArrayList<FeedItem>()
        fun next(from: ArrayDeque<Story>) { from.removeFirstOrNull()?.let { out += FeedItem.Entry(it) } }
        news.forEachIndexed { i, s ->
            out += FeedItem.Entry(s)
            next(shorts)
            if (i % 2 == 1) next(ideas)
        }
        out += FeedItem.CaughtUp
        while (shorts.isNotEmpty() || ideas.isNotEmpty()) { next(shorts); next(shorts); next(ideas) }
        return out
    }

    /** Adds inspiration a feed doesn't have yet to its end, leaving everything already in it where it was. */
    fun extend(feed: List<FeedItem>, topic: Topic?, posts: List<Post>, seen: Set<String>, seed: Int): List<FeedItem> {
        val have = feed.map { it.key }.toSet()
        return feed + inspiration(posts.filter { (topic == null || it.topic == topic) && it.id !in have && it.id !in seen }, seed).map { FeedItem.Entry(it) }
    }

    /**
     * A newly made feed, put in behind the first [shown] posts of the one on screen. Nothing moves under the thumb,
     * nothing comes round twice, and what has just arrived turns up straight away.
     */
    fun carryOn(old: List<FeedItem>, shown: Int, new: List<FeedItem>): List<FeedItem> {
        val kept = old.take(shown)
        val have = kept.mapTo(HashSet()) { it.key }
        return kept + new.filter { it.key !in have }
    }

    /**
     * Takes [seen] posts out of a feed, except among its first [shown], where its reader has already been. Later Shorts
     * move up into the places of the ones taken out, so that there are as many of them ahead as before.
     */
    fun without(feed: List<FeedItem>, shown: Int, seen: Set<String>): List<FeedItem> {
        val ahead = feed.drop(shown).filter { item -> item !is FeedItem.Entry || item.story.lead.isShort || item.story.all.none { it.id in seen } }
        val shorts = ahead.filter { it is FeedItem.Entry && it.story.lead.isShort && it.key !in seen }.iterator()
        return feed.take(shown) + ahead.mapNotNull { if (it is FeedItem.Entry && it.story.lead.isShort) (if (shorts.hasNext()) shorts.next() else null) else it }
    }

    /**
     * A topic shows everything recent, seen or not, so a story can be found again. Shorts are the exception: there are
     * always more, so the seen ones wait at the very end.
     *
     * @param subject for Shorts, the only subject wanted.
     */
    fun topic(topic: Topic, posts: List<Post>, sources: List<Source>, seen: Set<String>, now: Long, seed: Int, subject: Subject? = null): List<FeedItem> {
        val mine = posts.filter { it.topic == topic && (subject == null || topic != Topic.SHORTS || Shorts.subjectOf(it.sourceId) == subject) }
        return when {
            topic.isNews -> news(mine, sources, now).map { FeedItem.Entry(it) } + FeedItem.CaughtUp
            topic == Topic.SHORTS -> mine.partition { it.id !in seen }.let { (new, old) -> shorts(new, now, seed) + shorts(old, now, seed) }.map { FeedItem.Entry(it) }
            else -> inspiration(mine, now.floorDiv(24 * HOUR).toInt()).map { FeedItem.Entry(it) }
        }
    }
}
