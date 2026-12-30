package com.prajwal.skylark.feed

/** A hashtag has a letter in it, so "#1 rule" is left alone. */
private const val TAG = """#(?=[\p{N}_]*\p{L})[\p{L}\p{N}_]+"""
private val tags = Regex(TAG)
private val tagsAtEnd = Regex("""(\s*$TAG)+\s*$""")
private val loose = charArrayOf(' ', '|', '-', '–', '—', '·', ':', ',', '\u00A0')

/** Where a title is divided from whatever its channel puts after it. */
private val divider = Regex("""\s*\|\s*|\s+[-–—]\s+""")

private fun withoutTags(title: String) = title.replace(tagsAtEnd, "").replace(tags) { it.value.drop(1) }.trim(*loose)

private fun ending(title: String) = divider.findAll(title).lastOrNull()?.let { title.substring(it.range.last + 1) }

/** What a channel puts after most of its titles, such as its own name or the name of a series. */
fun usualEndings(titles: List<String>): Set<String> =
    if (titles.size < 4) emptySet()
    else titles.mapNotNull { ending(withoutTags(it)) }.groupingBy { it }.eachCount().filterValues { it >= titles.size * .4 }.keys

private fun words(text: String) = text.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() && it != "the" }

/** "BBC Earth", "Criterion Closet Picks" by Criterion Collection, or simply "Shorts". */
private fun isSignature(ending: String, channel: String): Boolean {
    val its = words(ending)
    val name = words(channel)
    return its.isNotEmpty() && name.isNotEmpty() && (its.containsAll(name) || name.containsAll(its) || its[0] == name[0] && name[0].length > 4 || its.last() == "shorts")
}

/** A Short's title as a headline: without the hashtags after it, or the channel's name or usual ending. Empty if hashtags were all there was. */
fun shortTitle(title: String, channel: String = "", usual: Set<String> = emptySet()): String {
    val text = withoutTags(title)
    val end = ending(text)?.takeIf { it in usual || isSignature(it, channel) } ?: return text
    return text.removeSuffix(end).trim(*loose)
}

private val advert = Regex("""#(ad|ads|sponsored|paidpartnership|paidpromotion|\w*partner)\b|\bpaid content for\b|\bsponsored by\b|\bgiveaway\b""", RegexOption.IGNORE_CASE)

/** Its own maker says that somebody paid for it. */
fun isAdvert(title: String, description: String) = advert.containsMatchIn(title) || advert.containsMatchIn(description)
