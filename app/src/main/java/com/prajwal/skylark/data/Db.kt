package com.prajwal.skylark.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY topic, name COLLATE NOCASE")
    fun watch(): Flow<List<Source>>

    @Query("SELECT * FROM sources")
    suspend fun all(): List<Source>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(sources: List<Source>)

    @Query("UPDATE sources SET name = :name, topic = :topic, kind = :kind, url = :url, official = :official, note = :note WHERE id = :id AND builtIn = 1")
    suspend fun refreshBuiltIn(id: String, name: String, topic: Topic, kind: Kind, url: String, official: Boolean, note: String?)

    @Query("DELETE FROM sources WHERE builtIn = 1 AND id NOT IN (:keep)")
    suspend fun dropRetired(keep: List<String>)

    @Query("UPDATE sources SET enabled = :on WHERE id = :id")
    suspend fun setEnabled(id: String, on: Boolean)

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
}

@Database(entities = [Source::class, Post::class, Seen::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun sources(): SourceDao
    abstract fun posts(): PostDao
}
