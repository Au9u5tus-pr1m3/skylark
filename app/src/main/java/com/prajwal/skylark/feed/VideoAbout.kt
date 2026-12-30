package com.prajwal.skylark.feed

private val hashtags = Regex("""(^|\s)#[\p{L}\p{N}_]+""")
private val link = Regex("""https?://|\bwww\.|\b[a-z0-9-]+\.(com|org|co|tv|ly|link)/|\S@\S+\.\w""", RegexOption.IGNORE_CASE)
private val timestamp = Regex("""^\W*\d{1,2}:\d\d\b.*""")
private val sentenceEnd = Regex("(?<=[.!?…])\\s+")

/** A heading or a line of thanks: neither it nor the lines straight after it say what the video is about. */
private val aside = Regex("""^\W*(sources?|chapters|credits|timestamps|references|contributors|patrons|links|music|note|correction)\b.{0,24}$|^\W*(note|correction)\b.*|^.{0,40}\bthanks?\b.*|.*\bgrateful to\b.*""", RegexOption.IGNORE_CASE)

private val asking = """\d% off\b|\bsponsor|\bpromo|\buse (my )?(code|link)\b|\bsubscrib|\bpatreon\b|\bmerch\b|\bkickstarter\b|\bnewsletter\b|\bfollow (us|me)\b|\bjoin (this|our|the) (channel|discord)|""" +
    """\bclick (below|here|this|the)\b|\b(support|help) (me|us|my|our|the channel)\b|\bform of support\b|\bcheck out\b|\bsign up\b|\bpre-?order|\bmy (new )?book\b|^also available\b|\bshare (the|this) video|\bif you (really )?(like|enjoy|feel like)|""" +
    """\byour questions\b|\bwhat do you want to (know|ask)\b|\blinks? (above|below)\b|\bdescription below\b|\bpinned comment\b|\bfull (video|interview|episode)\b"""
private const val SMALL_PRINT = """\bdisclaimer\b|\b(financial|investment) advi[cs]|\bregistered advis|\bdoes not own\b|\bno warrant|\baffiliates?\b|\bpurchase using\b|\bcost you extra\b|^not (an official|approved)|^my name is\b"""
private const val CREDITS = """^this video (was|is) (made|filmed|edited|produced|shot)|^(written|edited|produced|directed|narrated|filmed|music|audio|sound|video|animation|footage|editing|thumbnail|research|script|presented|storyboard\w*)\b.{0,30}\b(by|from|on)\b"""
private val unwanted = Regex("$asking|$SMALL_PRINT|$CREDITS", RegexOption.IGNORE_CASE)

/** A list of names, or a title, rather than a sentence. */
private fun mostlyCapitals(text: String) = text.split(' ').filter { it.firstOrNull()?.isLetter() == true }.let { w -> w.size >= 6 && w.count { it[0].isUpperCase() } > w.size * .62 }

/** Long enough to say something, and either finished like a sentence or too long to be a heading or a credit. */
private fun saysSomething(text: String) = text.length >= 20 && !text.endsWith(':') && text.any { it.isLowerCase() } && (text.length >= 60 || text.last() in ".!?…\"”’)")

/**
 * What a video is about, in its maker's own words: the first real sentences of its description, past the links,
 * sponsors, chapters and credits that surround them. Empty when there are none.
 *
 * @param usual lines this channel puts under most of its videos, from [usualLines].
 */
fun aboutVideo(description: String, usual: Set<String> = emptySet()): String {
    val about = StringBuilder()
    var skipping = false
    for (raw in description.lineSequence()) {
        val line = raw.replace(hashtags, "").trim()
        if (line.isEmpty()) { skipping = false; continue }
        if (raw.trim() in usual || line.startsWith('(')) continue
        if (aside.matches(line)) skipping = true
        val kept = if (skipping || line.contains(link) || timestamp.matches(line) || mostlyCapitals(line)) "" else line.split(sentenceEnd).filterNot { it.contains(unwanted) }.joinToString(" ")
        if (saysSomething(kept)) about.append(if (about.isEmpty()) "" else if (about.last().isLetterOrDigit()) ". " else " ").append(kept)
        else if (about.length >= 70) break
    }
    return about.toString()
}

/** Lines found under more than half of a channel's videos say something about the channel, not the video. */
fun usualLines(descriptions: List<String>): Set<String> =
    if (descriptions.size < 4) emptySet()
    else descriptions.flatMap { d -> d.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct() }.groupingBy { it }.eachCount().filterValues { it > descriptions.size / 2 }.keys
