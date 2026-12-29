package com.prajwal.skylark.reader

/** Decides which requests are ads or trackers. Free of Android so it can be tested on its own. */
class BlockRules(private val domains: Set<String>) {
    fun blocks(requestHost: String, pageHost: String, referer: String?): Boolean {
        val host = normalise(requestHost)
        val page = normalise(pageHost)
        if (isYouTube(page) || referer != null && isYouTube(hostOf(referer))) return false
        if (siteOf(host) == siteOf(page)) return false
        return host.withParents().any { it in domains }
    }

    companion object {
        private val YOUTUBE = setOf("youtube.com", "youtube-nocookie.com")

        /** Second-level names that registries sell under, as in bbc.co.uk or abc.net.au. */
        private val SHARED_SECOND_LEVEL =
            setOf("ac", "co", "com", "edu", "go", "gob", "gov", "gouv", "govt", "ltd", "me", "ne", "net", "nhs", "nic", "or", "org", "plc", "sch")

        fun isYouTube(host: String) = normalise(host).withParents().any { it in YOUTUBE }

        /** The registrable domain, near enough: www.bbc.co.uk and ichef.bbc.co.uk are both bbc.co.uk. */
        fun siteOf(host: String): String {
            val labels = normalise(host).split('.')
            if (labels.all { l -> l.all(Char::isDigit) }) return labels.joinToString(".")
            val shared = labels.size > 2 && labels.last().length == 2 && labels[labels.size - 2] in SHARED_SECOND_LEVEL
            return labels.takeLast(if (shared) 3 else 2).joinToString(".")
        }

        fun hostOf(url: String) = normalise(
            url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
                .substringAfterLast('@').substringBefore(':'),
        )

        private fun normalise(host: String) = host.lowercase().trimEnd('.')

        private fun String.withParents() = generateSequence(this) { it.substringAfter('.', "").ifEmpty { null } }
    }
}
