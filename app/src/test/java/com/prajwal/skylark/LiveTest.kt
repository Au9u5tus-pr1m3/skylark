package com.prajwal.skylark

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.prajwal.skylark.data.*
import com.prajwal.skylark.feed.FeedBuilder
import com.prajwal.skylark.net.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Runs the real pipeline against the real sites: ./gradlew testDebugUnitTest -Dlive=true --tests '*LiveTest*' */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LiveTest {
    @Test fun live() = runBlocking {
        assumeTrue(System.getProperty("live") == "true")
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Db::class.java).build()
        val net = Net()
        val repo = Repository(db, net)
        repo.seed()
        val t = System.currentTimeMillis()
        val r = repo.refresh()
        val out = File("build/live.txt").printWriter()
        out.println("refresh ${System.currentTimeMillis() - t} ms, tried ${r.tried}, failed ${r.failed}")
        val s = repo.snapshot()
        s.sources.filter { it.lastError != null }.forEach { out.println("FAIL ${it.id}: ${it.lastError}") }
        s.sources.filter { it.enabled && it.lastError == null }.forEach { src -> val ps = s.posts.filter { it.sourceId == src.id }; if (ps.isEmpty() || ps.any { it.publishedAt == 0L }) out.println("ODD ${src.id}: ${ps.size} posts, ${ps.count { it.publishedAt == 0L }} undated") }
        val now = System.currentTimeMillis()
        FeedBuilder.home(s.posts, s.sources, emptySet(), now, 1).take(260).forEach {
            when (it) {
                FeedItem.CaughtUp -> out.println("======== CAUGHT UP")
                is FeedItem.Entry -> { val p = it.story.lead; out.println("${if (p.topic.isNews) "" else "    "}[${p.sourceName}] ${(now - p.publishedAt) / 3_600_000}h ${if (p.image == null) "NOIMG " else ""}${p.title} :: ${p.excerpt.take(90).replace("\n", " / ")}"); it.story.also.forEach { a -> out.println("        + [${a.sourceName}] ${a.title}") } }
            }
        }
        File("build/news.tsv").writeText(s.posts.filter { it.topic.isNews && now - it.publishedAt < FeedBuilder.NEWS_WINDOW }
            .joinToString("\n") { listOf(it.sourceId, it.url, it.publishedAt / 1000, it.title, it.excerpt.replace("\n", " ")).joinToString("\t") })
        val c = s.posts.firstOrNull { it.concertId != null }
        out.println("TRACKS ${c?.title}: ${c?.let { Archives(net).tracks(it.concertId!!) }?.take(2)?.map { it.title + " " + it.url }}")
        out.println("HN by the second route: " + runCatching { HackerNews(net).database(s.sources.first { it.id == "hn" }, now) }.fold({ "${it.size} stories, e.g. ${it.firstOrNull()?.title}" }, { "ERR $it" }))
        val found = s.posts.filter { it.topic.isNews && now - it.publishedAt < FeedBuilder.NEWS_WINDOW || !it.topic.isNews }.filter { it.hasArticle && it.videoId == null }.groupBy { it.sourceId }.values.flatMap { it.take(4) }
        val t2 = System.currentTimeMillis()
        val videos = found.map { p -> async(Dispatchers.IO) { p to runCatching { repo.videoIn(p) }.getOrNull() } }.awaitAll()
        out.println("LOOKED in ${found.size} articles, ${System.currentTimeMillis() - t2} ms, videos: " + videos.count { it.second != null })
        videos.filter { it.second != null }.forEach { (p, v) -> out.println("   VIDEO $v [${p.sourceName}] ${p.title} ${p.url}") }
        s.posts.filter { it.videoId != null && !it.isYouTube }.forEach { out.println("   FEEDVIDEO ${it.videoId} [${it.sourceName}] ${it.title}") }
        fun load(url: String?): String = if (url == null) "none" else runCatching { net.client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r -> "${r.code} ${r.header("Content-Type")}" } }.getOrElse { it.toString() }
        val icons = s.sources.map { src -> async(Dispatchers.IO) { src.id to load(src.icon) } }.awaitAll()
        out.println("ICONS not loading: " + icons.filter { !it.second.startsWith("200 image") })
        for (q in listOf("Johnny Harris", "infographics show", "the infographics show", "veritasium", "Tom Scott", "linus tech tips", "marques brownlee", "Primer", "real life lore", "wendover", "Not A Channel Anyone Would Make", "Nobody By This Name 123", "@kexp", "https://www.youtube.com/@Fireship/videos", "theverge.com", "https://simonwillison.net", "example.com"))
            out.println("ADD $q -> " + runCatching { AddSource(net).find(q) }.fold({ it.source.name + " | " + it.source.icon?.take(60) + " | " + it.source.url + " | " + it.latest.firstOrNull() }, { "ERR " + it.message }))
        out.close()
    }
}
