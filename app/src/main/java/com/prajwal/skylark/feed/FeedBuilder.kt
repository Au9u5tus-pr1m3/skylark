package com.prajwal.skylark.feed

import com.prajwal.skylark.data.FeedItem
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.data.Story
import com.prajwal.skylark.data.Topic
import kotlin.random.Random

object FeedBuilder {
    const val NEWS_WINDOW = 48 * 3_600_000L
    private const val HOUR = 3_600_000L
    private const val BOOST_PER_OUTLET = 3 * HOUR
    private const val MAX_BOOST = 12 * HOUR
    private const val PER_SOURCE = 10
    private const val NEWS_PER_INSPIRATION = 2

    /** Newest first, with each extra outlet covering a story worth three hours of freshness. */
    fun score(s: Story): Long =
        s.all.minOf { it.publishedAt } + minOf((s.outlets.size - 1) * BOOST_PER_OUTLET, MAX_BOOST)

    fun news(posts: List<Post>, sources: List<Source>, now: Long): List<Story> {
        val official = sources.filter { it.official }.map { it.id }.toSet()
        // A project that releases every day is news once: only its latest version matters.
        val latest = posts.filter { it.sourceId.startsWith("gh-") && it.url.contains("/releases/") }.groupBy { it.sourceId }.mapValues { (_, ps) -> ps.maxOf { it.publishedAt } }
        val recent = posts.filter { it.topic.isNews && now - it.publishedAt <= NEWS_WINDOW && it.publishedAt == (latest[it.sourceId] ?: it.publishedAt) }
        val perSource = HashMap<String, Int>()
        return Grouping.group(recent, official).sortedByDescending(::score)
            .filter { s -> s.outlets.size > 1 || perSource.merge(s.lead.sourceId, 1, Int::plus)!! <= PER_SOURCE }
    }

    /** Takes turns between topics, and between sources within a topic, so a busy site cannot crowd out a quiet one. */
    fun inspiration(posts: List<Post>, seed: Int): List<Story> {
        fun <T> turns(lists: List<List<T>>): List<T> {
            val longest = lists.maxOfOrNull { it.size } ?: 0
            return (0 until longest).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
        }
        val random = Random(seed)
        val byTopic = Topic.entries.filter { !it.isNews }.shuffled(random).map { topic ->
            turns(posts.filter { it.topic == topic }.groupBy { it.sourceId }.values
                .map { ps -> ps.sortedByDescending { it.publishedAt } }.shuffled(random))
        }
        return turns(byTopic).map { Story(it) }
    }

    fun home(posts: List<Post>, sources: List<Source>, seen: Set<String>, now: Long, seed: Int): List<FeedItem> {
        val news = news(posts, sources, now).filter { s -> s.all.none { it.id in seen } }
        val ideas = ArrayDeque(inspiration(posts.filter { it.id !in seen }, seed))
        val out = ArrayList<FeedItem>()
        news.forEachIndexed { i, s ->
            out += FeedItem.Entry(s)
            if ((i + 1) % NEWS_PER_INSPIRATION == 0) ideas.removeFirstOrNull()?.let { out += FeedItem.Entry(it) }
        }
        out += FeedItem.CaughtUp
        ideas.forEach { out += FeedItem.Entry(it) }
        return out
    }

    /** Adds inspiration a feed doesn't have yet to its end, leaving everything already in it where it was. */
    fun extend(feed: List<FeedItem>, topic: Topic?, posts: List<Post>, seen: Set<String>, seed: Int): List<FeedItem> {
        val have = feed.map { it.key }.toSet()
        return feed + inspiration(posts.filter { (topic == null || it.topic == topic) && it.id !in have && it.id !in seen }, seed).map { FeedItem.Entry(it) }
    }

    /** A topic tab shows everything recent, seen or not, so a story can be found again. */
    fun topic(topic: Topic, posts: List<Post>, sources: List<Source>, now: Long): List<FeedItem> {
        val mine = posts.filter { it.topic == topic }
        return if (topic.isNews) news(mine, sources, now).map { FeedItem.Entry(it) } + FeedItem.CaughtUp
        else inspiration(mine, now.floorDiv(24 * HOUR).toInt()).map { FeedItem.Entry(it) }
    }
}
