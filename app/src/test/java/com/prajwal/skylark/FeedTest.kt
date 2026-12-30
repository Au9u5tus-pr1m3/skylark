package com.prajwal.skylark

import com.prajwal.skylark.data.*
import com.prajwal.skylark.feed.*
import org.junit.Assert.*
import org.junit.Test

private const val H = 3_600_000L
private const val NOW = 1_798_578_000_000L // 29 Dec 2026, 21:00 UTC

private fun post(source: String, title: String, hoursAgo: Number = 1, topic: Topic = Topic.TECH, url: String = "https://$source.com/${title.hashCode()}", image: String? = null) =
    Post(postId(source, url), source, source, topic, title, "", url, image, publishedAt = NOW - (hoursAgo.toDouble() * H).toLong(), fetchedAt = NOW)

private fun source(id: String, topic: Topic = Topic.TECH, kind: Kind = Kind.RSS, official: Boolean = false) =
    Source(id, id, topic, kind, "https://$id.com/feed", official = official)

class FeedTest {
    @Test fun `reads every date style the sources use`() {
        val nine = 1_798_534_800_000L // 29 Dec 2026, 09:00 UTC
        listOf(
            "Tue, 29 Dec 2026 09:00:00 GMT", "Tue, 29 Dec 2026 09:00:00 +0000", "Tue, 29 Dec 2026 04:00:00 EST", "29 Dec 2026 09:00:00 +0000",
            "2026-12-29T09:00:00Z", "2026-12-29T09:00:00.000Z", "2026-12-29T10:00:00+01:00", "2026-12-29 09:00:00", "Tuesday, December 29, 2026 - 09:00",
        ).forEach { assertEquals(it, nine, parseDate(it)) }
        assertNull(parseDate("last Tuesday"))
    }

    @Test fun `reads RSS with a CDATA date, tracking link and picture`() {
        val xml = """<?xml version="1.0"?><rss xmlns:media="http://search.yahoo.com/mrss/"><channel><title>Site</title><item><title>A &amp; B</title>
            <link>http://site.com/a?utm_source=rss</link><description><![CDATA[<p>First line.</p><p>The post A appeared first on Site.</p>]]></description>
            <media:content url="http://site.com/small.jpg" width="100" medium="image"/><media:content url="http://site.com/big.jpg" width="900" medium="image"/>
            <pubDate><![CDATA[Tue, 29 Dec 2026 09:00:00 GMT]]></pubDate></item></channel></rss>"""
        val p = FeedParser.parse(source("s"), xml, NOW).posts.single()
        assertEquals("A & B", p.title)
        assertEquals("First line.", p.excerpt)
        assertEquals("https://site.com/big.jpg", p.image)
        assertEquals("site.com/a", canonicalUrl(p.url))
    }

    @Test fun `an undated item is old, and a future one is now`() {
        val xml = "<rss><channel><item><title>None</title><link>https://a.com/1</link></item><item><title>Next</title><link>https://a.com/2</link><pubDate>Fri, 01 Jan 2027 09:00:00 GMT</pubDate></item></channel></rss>"
        val byTitle = FeedParser.parse(source("s"), xml, NOW).posts.associateBy { it.title }
        assertEquals(0L, byTitle.getValue("None").publishedAt)
        assertEquals(NOW, byTitle.getValue("Next").publishedAt)
    }

    @Test fun `reads a YouTube feed`() {
        val xml = """<feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/"><title>Videos</title><entry><id>yt:video:abcdefghijk</id>
            <yt:videoId>abcdefghijk</yt:videoId><title>Live set</title><link rel="alternate" href="https://www.youtube.com/watch?v=abcdefghijk"/><published>2026-12-29T09:00:00+00:00</published>
            <media:group><media:description>Recorded in Seattle.
https://shop.example.com</media:description></media:group></entry></feed>"""
        val p = FeedParser.parse(source("s", Topic.MUSIC, Kind.YOUTUBE), xml, NOW).posts.single()
        assertEquals("abcdefghijk", p.videoId)
        assertEquals("Recorded in Seattle.", p.excerpt)
    }

    @Test fun `rejects a web page pretending to be a feed`() {
        assertThrows(IllegalArgumentException::class.java) { FeedParser.parse(source("s"), "<!doctype html><html><body>Blocked</body></html>", NOW) }
    }

    @Test fun `groups the same story and leads with the official source`() {
        val posts = listOf(
            post("techcrunch", "OpenAI launches Atlas 3 browser for Android phones", 5), post("verge", "OpenAI’s Atlas 3 browser arrives on Android", 4),
            post("openai", "Introducing Atlas 3 for Android", 6), post("ars", "SpaceX delays Starship launch again", 4),
        )
        val stories = Grouping.group(posts, setOf("openai"))
        assertEquals(2, stories.size)
        val atlas = stories.first { it.all.size == 3 }
        assertEquals("openai", atlas.lead.sourceId)
    }

    @Test fun `does not group different news about one company, or the same site twice`() {
        assertEquals(2, Grouping.group(listOf(post("a", "Apple raises prices of Mac laptops in India"), post("b", "Apple sued over App Store fees in Texas"))).size)
        assertEquals(2, Grouping.group(listOf(post("a", "Apple raises prices of Mac laptops"), post("a", "Apple raises prices of Mac laptops again"))).size)
    }

    @Test fun `groups a Hacker News post with the article it links to`() {
        val link = "https://blog.com/thing"
        val s = Grouping.group(listOf(post("hn", "Thing", 1, url = "$link/"), post("blog", "We built a thing", 2, url = "$link?utm_source=x"))).single()
        assertEquals("blog", s.lead.sourceId)
    }

    @Test fun `each extra outlet is worth three hours`() {
        val posts = listOf(post("a", "Quake strikes northern Chile coast tonight", 4), post("b", "Quake strikes northern Chile coast", 3.5), post("c", "Lone story about widgets", 2))
        val news = FeedBuilder.news(posts, emptyList(), NOW)
        assertEquals(2, news.first().outlets.size)
    }

    @Test fun `home gives one idea after two stories, then caught up, then only ideas`() {
        val news = (1..7).map { post("n$it", "Entirely${it}x unique${it}y headline${it}z", it) }
        val ideas = (1..6).map { post("i$it", "Idea $it", 500, listOf(Topic.LEARN, Topic.ART, Topic.MUSIC, Topic.ADVENTURE, Topic.FILM)[it % 5]) }
        val home = FeedBuilder.home(news + ideas, emptyList(), emptySet(), NOW, 1)
        val shape = home.joinToString("") { if (it is FeedItem.Entry) if (it.story.lead.topic.isNews) "N" else "i" else "|" }
        assertEquals("NNiNNiNNiN|iii", shape)
        assertEquals(home.size, home.map { it.key }.toSet().size)
    }

    private fun shorts(name: String, count: Int, daysAgo: Int = 9) = Shorts.sources.first { it.name == name }.let { s ->
        (1..count).map { post(s.id, "$name $it", (daysAgo + it) * 24, Topic.SHORTS, "https://www.youtube.com/shorts/${s.id.takeLast(8)}$it") }
    }

    @Test fun `with Shorts, home gives one after every story and two at a time once the news has run out`() {
        val news = (1..5).map { post("n$it", "Entirely${it}x unique${it}y headline${it}z", it) }
        val ideas = (1..6).map { post("i$it", "Idea $it", 500, listOf(Topic.LEARN, Topic.ART, Topic.MUSIC, Topic.ADVENTURE, Topic.FILM)[it % 5]) }
        val home = FeedBuilder.home(news + ideas + shorts("NASA", 12), emptyList(), emptySet(), NOW, 1)
        val shape = home.joinToString("") { if (it is FeedItem.Entry) it.story.lead.topic.let { t -> if (t.isNews) "N" else if (t == Topic.SHORTS) "s" else "i" } else "|" }
        assertEquals("NsNsiNsNsiNs|ssississisi", shape)
        assertEquals(home.size, home.map { it.key }.toSet().size)
    }

    @Test fun `Shorts go round the subjects and the channels, mostly the main ones`() {
        val names = listOf("Veritasium", "NileRed", "NASA", "Astrum", "Tate", "MoMA", "OpenAI", "NVIDIA", "Unity", "Blender", "Integza", "MIT", "KEXP", "GoPro", "Film Riot", "Tasting History")
        val all = names.flatMap { shorts(it, 5) }
        val order = FeedBuilder.shorts(all, NOW, 7).map { it.lead }
        assertEquals(all.map { it.id }.toSet(), order.map { it.id }.toSet())
        val channels = order.map { it.sourceId }
        assertEquals("every channel once before any twice", names.size, channels.take(names.size).toSet().size)
        val subjects = channels.take(24).map { Shorts.subjectOf(it) }
        assertEquals("three in four are about a main subject", 18, subjects.count { it.main })
        assertTrue("never the same subject twice running", subjects.zipWithNext().none { (a, b) -> a == b })
        assertEquals("the same each time it is made", order, FeedBuilder.shorts(all.shuffled(), NOW, 7).map { it.lead })
        // A channel with something new comes first among its subject's.
        val fresh = FeedBuilder.shorts(all + shorts("NASA JPL", 2, 0), NOW, 7).map { it.lead }.filter { Shorts.subjectOf(it.sourceId) == Subject.SPACE }
        assertEquals("NASA JPL 1", fresh.first().title)
    }

    @Test fun `Shorts seen before wait at the end`() {
        val all = shorts("NASA", 4) + shorts("Tate", 4)
        val seen = setOf(all[0].id, all[4].id)
        val feed = FeedBuilder.topic(Topic.SHORTS, all, emptyList(), seen, NOW, 1)
        assertEquals(8, feed.size)
        assertEquals(seen, feed.takeLast(2).map { it.key }.toSet())
    }

    @Test fun `a newer feed goes in behind what has been shown`() {
        fun feed(vararg names: String) = names.map { FeedItem.Entry(Story(post("s", it))) }
        fun List<FeedItem>.names() = map { (it as FeedItem.Entry).story.lead.title }
        assertEquals(listOf("a", "b", "x", "d", "c"), FeedBuilder.carryOn(feed("a", "b", "c", "d"), 2, feed("x", "b", "d", "a", "c")).names())
        assertEquals(listOf("x"), FeedBuilder.carryOn(emptyList(), 2, feed("x")).names())
        val old = feed("a", "b", "c", "d")
        assertEquals("only what is still to come is taken out", listOf("a", "b", "d"), FeedBuilder.without(old, 2, setOf(old[0].key, old[2].key)).names())
        // Shorts seen elsewhere leave no gaps.
        val (s, t, u, v) = shorts("NASA", 4).map { FeedItem.Entry(Story(it)) }
        val mixed = listOf(old[0], s, old[1], t, old[2], u, old[3], v)
        assertEquals(listOf("a", "NASA 1", "b", "NASA 4", "c", "d"), FeedBuilder.without(mixed, 2, setOf(s.key, t.key, u.key)).names())
    }

    @Test fun `reads a channel's Shorts`() {
        fun entry(id: String, title: String, about: String) = """<entry><id>yt:video:$id</id><yt:videoId>$id</yt:videoId><title>$title</title><link rel="alternate" href="https://www.youtube.com/shorts/$id"/>
            <published>2026-12-29T09:00:00+00:00</published><media:group><media:description>$about</media:description></media:group></entry>"""
        val xml = """<feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/"><title>Short videos</title>
            ${entry("aaaaaaaaaaa", "What&apos;s hiding in this nebula? | NASA #shorts #space", "A new picture shows thousands of young stars.")}
            ${entry("bbbbbbbbbbb", "Why does #Starship land twice? | NASA #shorts", "#space")}
            ${entry("ccccccccccc", "Breaking the #1 rule | NASA", "Breaking the #1 rule!")}
            ${entry("ddddddddddd", "This pen is great | NASA #ad", "")}
            ${entry("eeeeeeeeeee", "This pen is also great | NASA", "#PenPartner")}
            ${entry("fffffffffff", "#videogames #gta6", "")}</feed>"""
        val nasa = Shorts.sources.first { it.name == "NASA" }
        val posts = FeedParser.parse(nasa, xml, NOW).posts
        assertEquals("hashtags, the channel's own name, adverts and Shorts without a title are gone", listOf("What's hiding in this nebula?", "Why does Starship land twice?", "Breaking the #1 rule"), posts.map { it.title })
        assertEquals(listOf("A new picture shows thousands of young stars.", "", ""), posts.map { it.excerpt })
        assertTrue(posts.all { it.isShort && it.isYouTube && !it.hasArticle && it.about == "Space" })
        assertEquals("https://i.ytimg.com/vi/aaaaaaaaaaa/oar2.jpg", posts[0].image)
        assertEquals("aaaaaaaaaaa", posts[0].videoId)
    }

    @Test fun `only an ending most titles share is taken off`() {
        val titles = listOf("One - Sergey Levine", "Two - Sergey Levine", "Three - Terence Tao", "Four – how it began", "Five", "Six", "Seven", "Eight")
        assertEquals(emptySet<String>(), usualEndings(titles))
        assertEquals("One - Sergey Levine", shortTitle(titles[0], "Dwarkesh Patel", usualEndings(titles)))
        assertEquals("Can this fly?", shortTitle("Can this fly? | FT #shorts", "Financial Times", setOf("FT")))
        assertEquals("Amy Poehler on BODY HEAT", shortTitle("Amy Poehler on BODY HEAT | Criterion Closet Picks", "Criterion Collection"))
        assertEquals("A Monet mural", shortTitle("A Monet mural | SHORTS", "Tate"))
        assertEquals("Who's saving whom? | Kent Monkman", shortTitle("Who's saving whom? | Kent Monkman #art", "HENI Talks"))
    }

    @Test fun `every channel of Shorts has its own feed, subject and picture`() {
        assertTrue(Shorts.sources.size >= 200)
        for (s in Shorts.sources) {
            assertTrue(s.name, Regex("sh-UC[A-Za-z0-9_-]{22}").matches(s.id) && s.url.endsWith("UUSH" + s.id.drop(5)) && s.icon != null)
            assertNotEquals(s.name, Subject.YOURS, Shorts.subjectOf(s.id))
        }
        assertEquals(Subject.YOURS, Shorts.subjectOf("sh-UC0000000000000000000000"))
    }

    @Test fun `Shorts can be had one subject at a time, with channels added by hand in the subject they were given`() {
        val id = "UC" + "x".repeat(22)
        val mine = Shorts.source(id, "A friend", null, builtIn = false, Subject.GAMES)
        assertEquals(Subject.GAMES, Shorts.subjectOf(mine.id))
        assertEquals(Shorts.feed(id), mine.url)
        val plain = Shorts.source(id, "A friend", null, builtIn = false)
        assertEquals("sh-$id", plain.id)
        assertEquals(Subject.YOURS, Shorts.subjectOf(plain.id))
        assertEquals("a name that means nothing", Subject.YOURS, Shorts.subjectOf("sh-$id~NOPE"))

        val theirs = (1..2).map { post(mine.id, "A friend $it", it, Topic.SHORTS) }
        val all = shorts("NASA", 3) + shorts("Rockstar Games", 3) + shorts("Taskmaster", 3) + theirs
        fun feed(subject: Subject?, topic: Topic = Topic.SHORTS) = FeedBuilder.topic(topic, all, emptyList(), setOf(theirs[0].id), NOW, 1, subject).map { (it as FeedItem.Entry).story.lead }
        assertEquals(all.toSet(), feed(null).toSet())
        assertEquals((shorts("Rockstar Games", 3) + theirs).toSet(), feed(Subject.GAMES).toSet())
        assertEquals("the one seen before still waits at the end", theirs[0], feed(Subject.GAMES).last())
        assertEquals(3, feed(Subject.COMEDY).size)
        assertEquals(emptyList<Post>(), feed(Subject.MONEY))
        assertEquals("the other topics take no notice", emptyList<Post>(), feed(Subject.GAMES, Topic.ART))
    }

    @Test fun `new inspiration joins the end without moving anything`() {
        val home = FeedBuilder.home(listOf(post("a", "News one", 1)), emptyList(), emptySet(), NOW, 1)
        val posts = listOf(post("m", "Seen song", 9, Topic.MUSIC), post("m", "New song", 9, Topic.MUSIC), post("t", "More news", 1))
        val longer = FeedBuilder.extend(home, null, posts, setOf(posts[0].id), 1)
        assertEquals(home, longer.take(home.size))
        assertEquals(listOf(posts[1].id), longer.drop(home.size).map { it.key })
    }

    @Test fun `seen stories stay away, even when another outlet picks them up later`() {
        val first = post("a", "Quake strikes northern Chile coast tonight", 4)
        val later = post("b", "Quake strikes northern Chile coast", 1)
        assertEquals(listOf(FeedItem.CaughtUp), FeedBuilder.home(listOf(first, later), emptyList(), setOf(first.id), NOW, 1))
    }

    @Test fun `two sections of one paper count as one outlet`() {
        val posts = listOf(
            post("guardian-tech", "Regulator fines chip maker over secret deal", url = "https://www.theguardian.com/t/1"),
            post("guardian-business", "Regulator fines chip maker over secret deal", url = "https://www.theguardian.com/t/1"),
        )
        assertEquals(1, Grouping.group(posts).single().outlets.size)
    }

    @Test fun `news older than two days is left out`() {
        assertTrue(FeedBuilder.news(listOf(post("a", "Old", 49)), emptyList(), NOW).isEmpty())
    }

    @Test fun `excerpts end cleanly`() {
        val long = "Word ".repeat(200)
        assertTrue(excerptOf(long).let { it.length <= 421 && it.endsWith("Word…") })
        assertEquals("", excerptOf(""))
    }

    @Test fun `finds the video in an article but not a playlist or one beside every story`() {
        assertEquals("dQw4w9WgXcQ", Embeds.inPage("""<article><p>Watch</p><iframe src="https://www.youtube.com/embed/dQw4w9WgXcQ?feature=oembed"></iframe></article>"""))
        assertEquals("dQw4w9WgXcQ", Embeds.inPage("""<main><lite-youtube videoid="dQw4w9WgXcQ"></lite-youtube> youtube</main>"""))
        assertEquals("dQw4w9WgXcQ", Embeds.inPage("""<script type="application/ld+json">{"embedUrl":"https:\/\/www.youtube.com\/embed\/dQw4w9WgXcQ"}</script>"""))
        assertNull(Embeds.inPage("""<article>Text</article><aside><iframe src="https://www.youtube.com/embed/dQw4w9WgXcQ"></iframe></aside>"""))
        assertNull(Embeds.inPage("""<article><iframe src="https://www.youtube.com/embed/videoseries?list=PL123"></iframe></article>"""))
        assertNull(Embeds.inPage("""<div><iframe src="https://www.youtube.com/embed/aaaaaaaaaaa"></iframe><iframe src="https://www.youtube.com/embed/bbbbbbbbbbb"></iframe></div>"""))
        assertEquals("dQw4w9WgXcQ", Embeds.ofLink("https://youtu.be/dQw4w9WgXcQ?t=4"))
        assertEquals("dQw4w9WgXcQ", Embeds.ofLink("https://m.youtube.com/watch?app=desktop&v=dQw4w9WgXcQ"))
        assertNull(Embeds.ofLink("https://www.youtube.com/@kexp"))
    }

    @Test fun `trending projects keep only the ones about AI`() {
        fun item(name: String, about: String) = "<item><title>$name</title><link>https://github.com/$name</link><description>&lt;p&gt;$about&lt;/p&gt;&lt;hr&gt;&lt;h1&gt;Readme with ai in it&lt;/h1&gt;</description></item>"
        val xml = "<rss><channel><title>T</title><pubDate>Tue, 29 Dec 2026 07:56:21 GMT</pubDate>${item("a/agent-kit", "Tools 🌅 https://x.dev")}${item("b/tool", "Runs LLMs at home")}${item("c/or-tools", "Operations research")}${item("d/mail", "A better email client")}</channel></rss>"
        val posts = FeedParser.parse(source("gh-trending", kind = Kind.TRENDING_REPOS), xml, NOW).posts
        assertEquals(listOf("agent-kit", "tool"), posts.map { it.title })
        assertEquals("Tools\nBy a. One of today’s most starred projects on GitHub.", posts[0].excerpt)
    }

    @Test fun `only a project's latest release is news`() {
        val posts = listOf(post("gh-x", "v1", 30, url = "https://github.com/x/x/releases/tag/1"), post("gh-x", "v2", 2, url = "https://github.com/x/x/releases/tag/2"))
        assertEquals(listOf("v2"), FeedBuilder.news(posts, emptyList(), NOW).map { it.lead.title })
        // Marks left by build machines are newer, but they are not releases.
        val marks = listOf("trunk/555a33747e071fe77195d443fe413b4768454014", "viable/strict/1735550000", "ciflow/trunk/171234").mapIndexed { i, t -> post("gh-x", t, .1 * (i + 1), url = "https://github.com/x/x/releases/tag/m$i") }
        assertEquals(listOf("v2"), FeedBuilder.news(posts + marks, emptyList(), NOW).map { it.lead.title })
        assertEquals(1, FeedBuilder.news(listOf(post("gh-x", "PyTorch 2.12.0 Release", url = "https://github.com/x/x/releases/tag/3")), emptyList(), NOW).size)
    }

    @Test fun `source ids are unique`() = assertEquals(Catalog.sources.size, Catalog.sources.map { it.id }.toSet().size)

    @Test fun `a video's description is read past its links, sponsors and credits`() {
        assertEquals(
            "A walk through an old desert town, to meet the people who look after its libraries. The sand rises every year.",
            aboutVideo("EPISODE 1: https://youtu.be/abc\nGet 60% off with code SAND at https://example.com/sand\n\nA walk through an old desert town, to meet the people who look after its libraries. The sand rises every year. Subscribe for more!\n\nProduced by Ana Reyes\n#desert #travel"),
        )
        assertEquals("How a star can be eaten from the inside out, and what that looks like from here.", aboutVideo("Sources & further reading:\nhttps://example.com\nThis video was made possible by a grant.\n\nHow a star can be eaten from the inside out, and what that looks like from here."))
        assertEquals("", aboutVideo("0:00 Intro\n1:20 How does it work?\n\nSpecial thanks to our patrons:\nAna Reyes, Bo Lind, Carl Otto, Dee Park, Ed Moss, Flo Ray, Gus Hale\nMusic by: Someone\nHopeful Song - A Composer"))
        assertEquals("", aboutVideo(""))
    }

    @Test fun `lines under most of a channel's videos are not about this one`() {
        val about = "This channel is where I explain how numbers work, one drawing at a time."
        val usual = usualLines((1..6).map { "Video number $it looks at something new about the number $it, slowly.\n\n$about" })
        assertEquals(setOf(about), usual)
        assertEquals("Video number 3 looks at something new about the number 3, slowly.", aboutVideo("$about\n\nVideo number 3 looks at something new about the number 3, slowly.", usual))
    }

    @Test fun `tidies a cut-off excerpt and a text in two languages`() {
        assertEquals("The capital awaits the likes of the Tour…", excerptOf("<p>The capital awaits the likes of the Tour [&#8230;]</p>"))
        assertEquals("According to figures from the bank.", excerptOf("<p>According to figures from the bank. [&#8230;]</p>"))
        assertEquals("The proofs kept coming.", excerptOf("<p>The proofs kept coming.</p><p>The post The Year in Proofs first appeared on A Magazine</p>"))
        assertEquals("A Portuguese ship nears Nagasaki.", inOurAlphabet("<p>&lt;BIG&gt;一隻の巨大なポルトガルの商船が、船員を満載し、今にも長崎港に入ろうとしている。&lt;/BIG&gt;</p><p>A Portuguese ship nears Nagasaki.</p>"))
        assertEquals("Café, Müller & naïve art", inOurAlphabet("Café, Müller &amp; naïve art"))
    }
}
