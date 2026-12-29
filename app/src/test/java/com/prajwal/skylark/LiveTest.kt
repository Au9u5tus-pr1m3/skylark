package com.prajwal.skylark

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.prajwal.skylark.data.*
import com.prajwal.skylark.feed.FeedBuilder
import com.prajwal.skylark.net.*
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
        for (q in listOf("@kexp", "https://www.youtube.com/@Fireship/videos", "theverge.com", "https://simonwillison.net", "example.com"))
            out.println("ADD $q -> " + runCatching { AddSource(net).find(q) }.fold({ it.source.name + " | " + it.source.url + " | " + it.latest.firstOrNull() }, { "ERR " + it.message }))
        out.close()
    }
}
