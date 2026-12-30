package com.prajwal.skylark.net

import com.prajwal.skylark.data.Kind
import com.prajwal.skylark.data.Post
import com.prajwal.skylark.data.Source
import com.prajwal.skylark.feed.excerptOf
import com.prajwal.skylark.feed.inOurAlphabet
import com.prajwal.skylark.feed.postId
import com.prajwal.skylark.feed.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

class Track(val title: String, val url: String)

/** Draws random works from open collections. */
class Archives(private val net: Net, private val random: Random = Random.Default) {
    suspend fun draw(source: Source, count: Int, now: Long): List<Post> = when (source.kind) {
        Kind.ARTIC -> artic(source, count, now)
        Kind.CLEVELAND -> cleveland(source, count, now)
        Kind.MET -> met(source, count, now)
        Kind.CONCERTS -> concerts(source, count, now)
        else -> error("Not an archive: ${source.kind}")
    }

    private suspend fun json(url: String): JsonObject = Json.parseToJsonElement(net.get(url).body).jsonObject

    private fun artwork(source: Source, key: String, title: String, artist: String?, date: String?, about: String?, image: String, url: String, now: Long) =
        Post(
            id = postId(source.id, key), sourceId = source.id, sourceName = source.name, topic = source.topic,
            title = title,
            excerpt = listOfNotNull(listOfNotNull(artist, date).joinToString(", ").ifEmpty { null }, about?.let { excerptOf(inOurAlphabet(it)) }?.ifEmpty { null }).joinToString("\n"),
            url = url, image = image, publishedAt = now, fetchedAt = now,
        )

    private suspend fun artic(s: Source, count: Int, now: Long): List<Post> {
        // Search results run from best known to least; the first 1,000 paintings are open to paging.
        val page = random.nextInt(1, 1000 / count)
        val url = s.url + "?query[bool][must][0][term][is_public_domain]=true&query[bool][must][1][term][artwork_type_id]=1" +
            "&fields=id,title,image_id,artist_title,date_display,short_description,description&limit=$count&page=$page"
        return json(url)["data"]!!.jsonArray.mapNotNull { row ->
            val o = row.jsonObject
            artwork(
                s, o.str("id")!!, o.str("title") ?: return@mapNotNull null, o.str("artist_title"), o.str("date_display"),
                o.str("short_description") ?: o.str("description"),
                "https://www.artic.edu/iiif/2/${o.str("image_id") ?: return@mapNotNull null}/full/843,/0/default.jpg",
                "https://www.artic.edu/artworks/${o.str("id")}", now,
            )
        }
    }

    private suspend fun cleveland(s: Source, count: Int, now: Long): List<Post> {
        // Only what is hanging in the galleries now: the full 3,900 includes a lot of loose manuscript pages.
        val url = s.url + "?type=Painting&has_image=1&cc0=1&currently_on_view=1&limit=$count&skip=${random.nextInt(430)}"
        return json(url)["data"]!!.jsonArray.mapNotNull { row ->
            val o = row.jsonObject
            val image = (o["images"] as? JsonObject)?.get("web")?.let { it as? JsonObject }?.str("url") ?: return@mapNotNull null
            val artist = o["creators"]?.jsonArray?.firstOrNull()?.jsonObject?.str("description")?.substringBefore(" (")
            artwork(s, o.str("id")!!, o.str("title") ?: return@mapNotNull null, artist, o.str("creation_date"), o.str("did_you_know") ?: o.str("description"), image, o.str("url") ?: return@mapNotNull null, now)
        }
    }

    private suspend fun met(s: Source, count: Int, now: Long): List<Post> {
        val search = s.url + "v1.1/search?hasImages=true&isHighlight=true&isPublicDomain=true&medium=Paintings&q=painting"
        val total = json("$search&offset=0&limit=1")["total"]!!.jsonPrimitive.long.toInt()
        val ids = json("$search&offset=${random.nextInt(maxOf(1, total - count))}&limit=$count")["objectIDs"]!!.jsonArray.map { it.jsonPrimitive.long }
        return ids.mapNotNull { id ->
            val o = runCatching { json(s.url + "v1/objects/$id") }.getOrNull() ?: return@mapNotNull null
            artwork(s, "$id", o.str("title") ?: return@mapNotNull null, o.str("artistDisplayName"), o.str("objectDate"), o.str("medium"), o.str("primaryImageSmall") ?: return@mapNotNull null, o.str("objectURL") ?: return@mapNotNull null, now)
        }
    }

    private suspend fun concerts(s: Source, count: Int, now: Long): List<Post> {
        val url = s.url + "?q=collection%3Aetree+AND+mediatype%3Aetree+AND+NOT+collection%3Astream_only" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=date&fl[]=venue&fl[]=coverage&sort[]=week+desc&rows=$count&page=${random.nextInt(1, 300 / count)}&output=json"
        return json(url)["response"]!!.jsonObject["docs"]!!.jsonArray.mapNotNull { row ->
            val o = row.jsonObject
            val id = o.str("identifier") ?: return@mapNotNull null
            val venue = o.str("venue")
            // Tapers often put the town in both.
            val place = listOfNotNull(venue, o.str("coverage")?.takeUnless { venue?.contains(it, ignoreCase = true) == true }).joinToString(", ")
            Post(
                id = postId(s.id, id), sourceId = s.id, sourceName = s.name, topic = s.topic,
                title = o.str("creator") ?: o.str("title") ?: return@mapNotNull null,
                excerpt = listOfNotNull(place.ifEmpty { null } ?: o.str("title"), o.str("date")?.take(10)?.let(::longDate)).joinToString("\n"),
                url = "https://archive.org/details/$id", concertId = id, publishedAt = now, fetchedAt = now,
            )
        }
    }

    private fun longDate(iso: String) = runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)) }.getOrDefault(iso)

    suspend fun tracks(concertId: String): List<Track> {
        val files = json("https://archive.org/metadata/$concertId")["files"]!!.jsonArray.map { it.jsonObject }
        return files.filter { it.str("name")?.endsWith(".mp3", true) == true }.sortedBy { it.str("name") }.map {
            val name = it.str("name")!!
            Track(it.str("title") ?: name.substringBeforeLast('.'), "https://archive.org/download/$concertId/" + name.split('/').joinToString("/") { p -> java.net.URLEncoder.encode(p, "UTF-8").replace("+", "%20") })
        }
    }
}
