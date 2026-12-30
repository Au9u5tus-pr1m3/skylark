package com.prajwal.skylark.feed

import org.jsoup.Jsoup
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

fun postId(sourceId: String, key: String): String =
    MessageDigest.getInstance("SHA-1").digest("$sourceId|$key".toByteArray())
        .take(10).joinToString("") { "%02x".format(it) }

/** Plain text from feed HTML, cut at a sentence or word so it never ends mid-word. */
fun excerptOf(html: String, max: Int = 420): String {
    val body = Jsoup.parse(html).body()
    body.select("script,style,figure,figcaption,iframe,table").remove()
    // A standfirst often has no full stop, and would run straight into the paragraph after it.
    body.select("p").filter { it.nextElementSibling() != null && it.text().lastOrNull()?.isLetterOrDigit() == true }.forEach { it.appendText(".") }
    val text = body.text()
        .replace(Regex("""\s*(The (post|article) .{0,300} (appeared first|first appeared) on .{0,80}|Continue reading\.*|Read more\.*|Read the full (story|article).{0,60})\s*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""(?<=[.!?…])\s*\[\s*(…|\.\.\.)\s*]\s*$"""), "").replace(Regex("""\s*\[\s*(…|\.\.\.)\s*]\s*$"""), "…").trim()
    if (text.length <= max) return text
    val cut = text.substring(0, max)
    val sentence = cut.lastIndexOfAny(charArrayOf('.', '!', '?')).takeIf { it > max / 2 && (it + 1 == cut.length || cut[it + 1] == ' ') }
    if (sentence != null) return cut.substring(0, sentence + 1)
    return cut.substringBeforeLast(' ').trimEnd(',', ';', ':', '-', '–', '—') + "…"
}

/** Some museums give a text in several languages, a paragraph each. Keeps the ones in our own alphabet. */
fun inOurAlphabet(html: String): String {
    val body = Jsoup.parse(html).body()
    return body.select("p").map { it.text() }.ifEmpty { listOf(body.text()) }
        .map { it.replace(Regex("</?[A-Za-z][^<>]{0,40}>"), "") }
        .filter { p -> p.count { it.code in 0x0370..0x1DFF || it.code in 0x2E80..0xFFEF } <= p.length / 6 }.joinToString(" ")
}

fun plain(html: String): String = Jsoup.parse(html).text().trim()

/** The same article reached through different links should compare equal. */
fun canonicalUrl(url: String): String = url.trim()
    .substringBefore('#')
    .replace(Regex("^https?://(www\\.|m\\.|amp\\.)?", RegexOption.IGNORE_CASE), "")
    .let { u ->
        val query = u.substringAfter('?', "").split('&')
            .filter { it.isNotEmpty() && !it.matches(Regex("(utm_|at_|fbclid|gclid|ref=|ref_|source=|cmp=|mod=|guccounter|ncid).*", RegexOption.IGNORE_CASE)) }
        u.substringBefore('?').trimEnd('/') + if (query.isEmpty()) "" else "?" + query.joinToString("&")
    }

private val zoneNames = mapOf("EST" to "-0500", "EDT" to "-0400", "CST" to "-0600", "CDT" to "-0500", "PST" to "-0800", "PDT" to "-0700", "BST" to "+0100", "UT" to "+0000", "UTC" to "+0000", "Z" to "+0000", "CET" to "+0100", "CEST" to "+0200")
private val rfc822 = listOf("d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm Z", "d MMM yyyy HH:mm:ss z", "d MMM yyyy HH:mm z")
    .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }
private val fca = DateTimeFormatter.ofPattern("MMMM d, yyyy - HH:mm", Locale.ENGLISH)

/** Feeds disagree about dates. Returns null rather than guessing when none of the known forms fit. */
fun parseDate(raw: String): Long? {
    val s = raw.trim().replace(Regex("\\s+"), " ")
    if (s.isEmpty()) return null
    fun <T> attempt(f: () -> T): T? = runCatching(f).getOrNull()
    attempt { OffsetDateTime.parse(s).toInstant() }?.let { return it.toEpochMilli() }
    attempt { Instant.parse(s) }?.let { return it.toEpochMilli() }
    attempt { LocalDateTime.parse(s.replace(' ', 'T')).toInstant(ZoneOffset.UTC) }?.let { return it.toEpochMilli() }
    attempt { java.time.LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant() }?.let { return it.toEpochMilli() }
    val noDay = s.replace(Regex("^[A-Za-z]{3,9},?\\s+(?=\\S)"), "")
    val zoned = noDay.substringBeforeLast(' ') + " " + noDay.substringAfterLast(' ').let { zoneNames[it.uppercase()] ?: it }
    for (f in rfc822) attempt { ZonedDateTime.parse(zoned, f).toInstant() }?.let { return it.toEpochMilli() }
    attempt { LocalDateTime.parse(noDay, fca).atZone(ZoneId.of("Europe/London")).toInstant() }?.let { return it.toEpochMilli() }
    return null
}
