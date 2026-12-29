package com.prajwal.skylark.data

import com.prajwal.skylark.feed.FeedBuilder
import com.prajwal.skylark.feed.FeedParser
import com.prajwal.skylark.feed.excerptOf
import com.prajwal.skylark.net.Archives
import com.prajwal.skylark.net.Net
import com.prajwal.skylark.net.NotModified
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.Jsoup

class Snapshot(val posts: List<Post>, val sources: List<Source>, val seen: Set<String>)

/** How a refresh went, so the screen can say so when everything failed. */
class RefreshResult(val tried: Int, val failed: Int)

class Repository(private val db: Db, private val net: Net, private val archives: Archives = Archives(net), private val clock: () -> Long = System::currentTimeMillis) {
    val sources = db.sources().watch()
    val saved = db.posts().watchSaved()

    suspend fun seed() {
        db.sources().add(Catalog.sources)
        Catalog.sources.forEach { db.sources().refreshBuiltIn(it.id, it.name, it.topic, it.kind, it.url, it.official, it.note) }
        db.sources().dropRetired(Catalog.sources.map { it.id })
        db.posts().prune(clock() - 7 * DAY)
    }

    suspend fun snapshot() = Snapshot(db.posts().live(), db.sources().all(), db.posts().seenIds().toSet())

    suspend fun refresh(): RefreshResult {
        val targets = db.sources().all().filter { it.enabled }
        val gate = Semaphore(8)
        val failed = coroutineScope {
            targets.map { s -> async { gate.withPermit { !fetch(s, ARCHIVE_DRAW) } } }.awaitAll().count { it }
        }
        withTimeoutOrNull(12_000) { fillGaps() }
        return RefreshResult(targets.size, failed)
    }

    /** More art and concerts, for when the inspiration below the news is running out. */
    suspend fun moreInspiration(): Boolean = coroutineScope {
        db.sources().all().filter { it.enabled && it.kind.isArchive }.map { async { fetch(it, 5) } }.awaitAll().any { it }
    }

    suspend fun fetch(s: Source, draw: Int = ARCHIVE_DRAW): Boolean = withContext(Dispatchers.Default) {
        val now = clock()
        try {
            if (s.kind.isArchive) {
                db.posts().add(archives.draw(s, draw, now))
                db.sources().succeeded(s.id, now, null, null)
            } else {
                val got = net.get(s.url, s.etag, s.lastModified)
                db.posts().add(FeedParser.parse(s, got.body, now).posts)
                db.sources().succeeded(s.id, now, got.etag, got.lastModified)
            }
            true
        } catch (_: NotModified) {
            db.sources().succeeded(s.id, now, s.etag, s.lastModified)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The posts from last time stay in the database, so one bad fetch never empties the feed.
            db.sources().failed(s.id, e.message ?: e.javaClass.simpleName)
            false
        }
    }

    /** Some feeds carry no picture or summary. Their article pages declare both, for exactly this kind of preview. */
    private suspend fun fillGaps() = coroutineScope {
        val now = clock()
        val gate = Semaphore(6)
        db.posts().live().filter {
            !it.enriched && it.concertId == null && (it.image == null || (it.excerpt.isEmpty() && it.videoId == null)) &&
                (now - it.publishedAt < if (it.topic.isNews) FeedBuilder.NEWS_WINDOW else 14 * DAY)
        }.sortedByDescending { it.publishedAt }.take(60).forEach { p ->
            launch(Dispatchers.Default) {
                gate.withPermit {
                    val doc = runCatching { net.get(p.url, maxBytes = 300_000) }.getOrElse { if (it is CancellationException) throw it else null }
                        ?.let { Jsoup.parse(it.body, it.finalUrl) }
                    fun meta(vararg names: String) = names.firstNotNullOfOrNull { n ->
                        doc?.selectFirst("meta[property=$n], meta[name=$n]")?.let { if (n.endsWith("image")) it.absUrl("content") else it.attr("content") }?.takeIf { it.isNotBlank() }
                    }
                    val excerpt = if (p.sourceId == "hn" || p.excerpt.isEmpty()) meta("og:description", "description")?.let { excerptOf(it) }?.takeIf { it != p.title } else null
                    db.posts().enrich(p.id, p.image ?: meta("og:image", "twitter:image")?.replaceFirst("http://", "https://"), listOfNotNull(excerpt, p.excerpt.ifEmpty { null }).joinToString("\n"))
                }
            }
        }
    }

    suspend fun markSeen(ids: Collection<String>) = db.posts().markSeen(ids.map { Seen(it, clock()) })
    suspend fun setSaved(post: Post, saved: Boolean) = db.posts().setSaved(post.id, if (saved) clock() else null)
    suspend fun setEnabled(sourceId: String, on: Boolean) = db.sources().setEnabled(sourceId, on)

    suspend fun addSource(s: Source): Boolean {
        db.sources().add(listOf(s))
        db.sources().setEnabled(s.id, true)
        return fetch(s)
    }

    suspend fun removeSource(s: Source) {
        db.posts().deleteFrom(s.id)
        db.sources().delete(s.id)
    }

    private companion object {
        const val DAY = 24 * 3_600_000L
        const val ARCHIVE_DRAW = 3
    }
}
