package com.prajwal.skylark

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.prajwal.skylark.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Installing this version over an older one must keep what was saved, hidden, added and seen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdateTest {
    /** The tables exactly as 0.1 made them. */
    private val old = listOf(
        "CREATE TABLE IF NOT EXISTS `sources` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `topic` TEXT NOT NULL, `kind` TEXT NOT NULL, `url` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `builtIn` INTEGER NOT NULL, `official` INTEGER NOT NULL, `note` TEXT, `lastOk` INTEGER NOT NULL, `lastError` TEXT, `etag` TEXT, `lastModified` TEXT, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `posts` (`id` TEXT NOT NULL, `sourceId` TEXT NOT NULL, `sourceName` TEXT NOT NULL, `topic` TEXT NOT NULL, `title` TEXT NOT NULL, `excerpt` TEXT NOT NULL, `url` TEXT NOT NULL, `image` TEXT, `videoId` TEXT, `concertId` TEXT, `commentsUrl` TEXT, `publishedAt` INTEGER NOT NULL, `fetchedAt` INTEGER NOT NULL, `savedAt` INTEGER, `enriched` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_posts_sourceId` ON `posts` (`sourceId`)",
        "CREATE INDEX IF NOT EXISTS `index_posts_publishedAt` ON `posts` (`publishedAt`)",
        "CREATE INDEX IF NOT EXISTS `index_posts_savedAt` ON `posts` (`savedAt`)",
        "CREATE TABLE IF NOT EXISTS `seen` (`postId` TEXT NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`postId`))",
        "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
        "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '31d2be5f30f8752738f27ae29eb71874')",
        "INSERT INTO sources VALUES('hn','Hacker News','TECH','RSS','https://hnrss.org/frontpage?points=150',1,1,0,NULL,0,'Failure in SSL library',NULL,NULL)",
        "INSERT INTO sources VALUES('petapixel','PetaPixel','FILM','RSS','https://petapixel.com/feed/',0,1,0,NULL,5,NULL,NULL,NULL)",
        "INSERT INTO sources VALUES('my-site.com/feed','My site','ART','RSS','https://site.com/feed',1,0,0,NULL,5,NULL,NULL,NULL)",
        "INSERT INTO posts VALUES('p1','bjp','British Journal of Photography','FILM','Kept','Words','https://1854.photography/x',NULL,NULL,NULL,NULL,1,1,99,1)",
        "INSERT INTO seen VALUES('p1',7)",
    )

    /** What 0.2 made of them, with its own mark in place of the older one. */
    private val newer = listOf(
        "ALTER TABLE sources ADD COLUMN icon TEXT", "ALTER TABLE posts ADD COLUMN looked INTEGER NOT NULL DEFAULT 0",
        "UPDATE sources SET kind = 'HACKER_NEWS' WHERE id = 'hn'", "UPDATE room_master_table SET identity_hash = '0bbbe318284b57053ed241cc14839fc0'",
    )

    @Test fun `an update from version 0_1 keeps everything`() = update(old, 1)
    @Test fun `an update from version 0_2 keeps everything`() = update(old + newer, 2)

    private fun update(made: List<String>, version: Int) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("skylark.db")
        context.getDatabasePath("skylark.db").apply { parentFile!!.mkdirs() }.let { SQLiteDatabase.openOrCreateDatabase(it, null) }.use { db ->
            made.forEach(db::execSQL)
            db.version = version
        }
        val db = Room.databaseBuilder(context, Db::class.java, "skylark.db").addMigrations(Db.FROM_1_TO_2).build()
        Repository(db, com.prajwal.skylark.net.Net(), clock = { 100 }).seed()
        val sources = db.sources().all().associateBy { it.id }
        assertEquals(Kind.HACKER_NEWS, sources.getValue("hn").kind)
        assertFalse("a hidden source stays hidden", sources.getValue("petapixel").enabled)
        assertTrue("an added source stays", "my-site.com/feed" in sources)
        assertTrue("new sources arrive switched on", sources.getValue("yt-UCHnyfMqiRRG1u-2MsSQLbXA").enabled)
        assertTrue("and so do Shorts", sources.getValue("sh-UCHnyfMqiRRG1u-2MsSQLbXA").let { it.enabled && it.topic == Topic.SHORTS })
        assertNotNull(sources.getValue("petapixel").icon)
        assertEquals(listOf("p1"), db.posts().seenIds())
        db.openHelper.readableDatabase.query("SELECT title, savedAt, looked FROM posts").use { it.moveToFirst(); assertEquals("Kept", it.getString(0)); assertEquals(99, it.getLong(1)); assertEquals(0, it.getInt(2)) }
        db.close()
    }

    @Test fun `each source keeps only its latest, but news and saved posts are left alone`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Db::class.java).build()
        fun post(source: String, n: Int, topic: Topic) = Post("$source$n", source, source, topic, "t", "", "https://a.b/$source$n", publishedAt = n.toLong(), fetchedAt = 1)
        db.posts().add((1..50).flatMap { listOf(post("short", it, Topic.SHORTS), post("news", it, Topic.TECH)) } + post("quiet", 1, Topic.ART))
        db.posts().setSaved("short3", 9)
        db.sources().add(listOf("short", "news", "quiet").map { Source(it, it, Topic.TECH, Kind.RSS, "https://a.b") })
        db.posts().keepLatest(40)
        val left = db.posts().live().groupBy { it.sourceId }
        assertEquals((11..50).toList() + 3, left.getValue("short").sortedBy { it.savedAt != null }.map { it.publishedAt.toInt() }.let { it.dropLast(1).sorted() + it.last() })
        assertEquals(50, left.getValue("news").size)
        assertEquals(1, left.getValue("quiet").size)
        db.close()
    }
}
