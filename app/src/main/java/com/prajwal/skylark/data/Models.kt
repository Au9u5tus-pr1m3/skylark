package com.prajwal.skylark.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class Topic(val label: String, val isNews: Boolean) {
    SHORTS("Shorts", false),
    TECH("Tech & AI", true),
    MARKETS("Markets", true),
    LEARN("Learn", false),
    ART("Art", false),
    MUSIC("Music", false),
    ADVENTURE("Adventure", false),
    FILM("Photo & film", false),
}

enum class Kind {
    RSS, YOUTUBE, PAPERS, HACKER_NEWS,

    /** Projects and models that people are taking to right now. */
    TRENDING_REPOS, TRENDING_MODELS,

    /** Collections with no "newest": each refresh draws a few works at random. */
    ARTIC, CLEVELAND, MET, CONCERTS;

    val isArchive get() = this in setOf(ARTIC, CLEVELAND, MET, CONCERTS)
}

@Entity(tableName = "sources")
data class Source(
    @PrimaryKey val id: String,
    val name: String,
    val topic: Topic,
    val kind: Kind,
    val url: String,
    val enabled: Boolean = true,
    val builtIn: Boolean = true,
    /** The organisation that made the news, rather than one reporting it. Leads a grouped story. */
    val official: Boolean = false,
    val note: String? = null,
    val lastOk: Long = 0,
    val lastError: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val icon: String? = null,
)

@Entity(tableName = "posts", indices = [Index("sourceId"), Index("publishedAt"), Index("savedAt")])
data class Post(
    @PrimaryKey val id: String,
    val sourceId: String,
    val sourceName: String,
    val topic: Topic,
    val title: String,
    val excerpt: String,
    val url: String,
    val image: String? = null,
    val videoId: String? = null,
    /** Internet Archive item whose recordings can be played in the app. */
    val concertId: String? = null,
    val commentsUrl: String? = null,
    val publishedAt: Long,
    val fetchedAt: Long,
    val savedAt: Long? = null,
    /** The article page has already been checked for a missing picture or excerpt. */
    val enriched: Boolean = false,
    /** The article page has been checked for a video. */
    @ColumnInfo(defaultValue = "0") val looked: Boolean = false,
) {
    /** An upright YouTube video of three minutes at most. */
    val isShort get() = url.startsWith("https://www.youtube.com/shorts/")
    val isYouTube get() = isShort || url.startsWith("https://www.youtube.com/watch")
    val host get() = url.substringAfter("://").substringBefore('/').removePrefix("www.")
    val publisher get() = if (sourceId == "hn" || isYouTube) sourceId else host

    /** There is a page to read, beyond what the post itself shows or plays. */
    val hasArticle get() = !isYouTube && concertId == null

    /** What it's about, in a word or two. */
    val about get() = Shorts.subjectOf(sourceId).takeIf { topic == Topic.SHORTS && it != Subject.YOURS }?.label ?: topic.label
}

/** Kept apart from posts so that a post deleted to save space still counts as seen if it is fetched again. */
@Entity(tableName = "seen")
data class Seen(@PrimaryKey val postId: String, val at: Long)

/** One story, as told by one or more outlets. */
data class Story(val lead: Post, val also: List<Post> = emptyList()) {
    val all get() = listOf(lead) + also

    /** One entry per publisher: two sections of the same paper running one article is not wider coverage. */
    val outlets get() = all.distinctBy { it.publisher }
}

sealed interface FeedItem {
    val key: String

    data class Entry(val story: Story) : FeedItem {
        override val key get() = story.lead.id
    }

    data object CaughtUp : FeedItem {
        override val key = "caught-up"
    }
}
