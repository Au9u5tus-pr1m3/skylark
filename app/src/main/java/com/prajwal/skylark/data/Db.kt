package com.prajwal.skylark.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY topic, name COLLATE NOCASE")
    fun watch(): Flow<List<Source>>

    @Query("SELECT * FROM sources")
    suspend fun all(): List<Source>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(sources: List<Source>)

    @Query("UPDATE sources SET name = :name, topic = :topic, kind = :kind, url = :url, official = :official, note = :note, icon = :icon WHERE id = :id AND builtIn = 1")
    suspend fun refreshBuiltIn(id: String, name: String, topic: Topic, kind: Kind, url: String, official: Boolean, note: String?, icon: String?)

    @Query("DELETE FROM sources WHERE builtIn = 1 AND id NOT IN (:keep)")
    suspend fun dropRetired(keep: List<String>)

    @Query("UPDATE sources SET enabled = :on WHERE id IN (:ids)")
    suspend fun setEnabled(ids: List<String>, on: Boolean)

    @Query("UPDATE sources SET lastOk = :at, lastError = NULL, etag = :etag, lastModified = :modified WHERE id = :id")
    suspend fun succeeded(id: String, at: Long, etag: String?, modified: String?)

    @Query("UPDATE sources SET lastError = :error WHERE id = :id")
    suspend fun failed(id: String, error: String)

    @Query("DELETE FROM sources WHERE id = :id AND builtIn = 0")
    suspend fun delete(id: String)
}

@Dao
interface PostDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(posts: List<Post>)

    @Query("SELECT posts.* FROM posts JOIN sources ON sources.id = posts.sourceId WHERE sources.enabled = 1")
    suspend fun live(): List<Post>

    @Query("SELECT * FROM posts WHERE savedAt IS NOT NULL ORDER BY savedAt DESC")
    fun watchSaved(): Flow<List<Post>>

    @Query("UPDATE posts SET savedAt = :at WHERE id = :id")
    suspend fun setSaved(id: String, at: Long?)

    @Query("UPDATE posts SET image = :image, excerpt = :excerpt, enriched = 1 WHERE id = :id")
    suspend fun enrich(id: String, image: String?, excerpt: String)

    @Query("UPDATE posts SET videoId = :videoId, looked = 1 WHERE id = :id")
    suspend fun looked(id: String, videoId: String?)

    @Query("SELECT postId FROM seen")
    suspend fun seenIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markSeen(seen: List<Seen>)

    @Query("DELETE FROM posts WHERE savedAt IS NULL AND sourceId = :sourceId")
    suspend fun deleteFrom(sourceId: String)

    /** News ages out after a week; inspiration goes a week after it was seen. Saved posts always stay. */
    @Query(
        """DELETE FROM posts WHERE savedAt IS NULL AND (
            (topic IN ('TECH','MARKETS') AND publishedAt < :cutoff AND fetchedAt < :cutoff)
            OR (topic NOT IN ('TECH','MARKETS') AND id IN (SELECT postId FROM seen WHERE at < :cutoff)))""",
    )
    suspend fun prune(cutoff: Long)

    /** What nobody has got round to would otherwise pile up for ever, so each source keeps only its latest. */
    @Query(
        """DELETE FROM posts WHERE savedAt IS NULL AND topic NOT IN ('TECH','MARKETS')
            AND (SELECT COUNT(*) FROM posts AS newer WHERE newer.sourceId = posts.sourceId AND newer.publishedAt > posts.publishedAt) >= :each""",
    )
    suspend fun keepLatest(each: Int)
}

@Database(entities = [Source::class, Post::class, Seen::class], version = 2, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun sources(): SourceDao
    abstract fun posts(): PostDao

    companion object {
        /** From 0.1: source icons, and whether an article has been checked for a video. Saved posts carry over untouched. */
        val FROM_1_TO_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sources ADD COLUMN icon TEXT")
                db.execSQL("ALTER TABLE posts ADD COLUMN looked INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
