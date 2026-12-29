package com.prajwal.skylark.data

/** The starting sources. Every address here was fetched successfully on 29 December 2026, except as noted. */
object Catalog {
    private const val PAYWALL = "Some articles need a subscription"

    private fun rss(id: String, name: String, topic: Topic, url: String, official: Boolean = false, on: Boolean = true, note: String? = null) =
        Source(id, name, topic, Kind.RSS, url, enabled = on, official = official, note = note)

    /** The UULF playlist is a channel's full-length uploads, which leaves out Shorts. */
    fun youtubeFeed(channelId: String) =
        "https://www.youtube.com/feeds/videos.xml?playlist_id=UULF${channelId.removePrefix("UC")}"

    private fun yt(name: String, topic: Topic, channelId: String) =
        Source("yt-$channelId", name, topic, Kind.YOUTUBE, youtubeFeed(channelId))

    val sources: List<Source> = listOf(
        // Tech & AI: straight from the people making it
        rss("openai", "OpenAI", Topic.TECH, "https://openai.com/news/rss.xml", official = true),
        rss("google-ai", "Google AI", Topic.TECH, "https://blog.google/technology/ai/rss/", official = true),
        rss("deepmind", "Google DeepMind", Topic.TECH, "https://deepmind.google/blog/rss.xml", official = true),
        rss("google-research", "Google Research", Topic.TECH, "https://research.google/blog/rss/", official = true),
        rss("microsoft", "Microsoft", Topic.TECH, "https://blogs.microsoft.com/feed/", official = true),
        rss("meta-eng", "Engineering at Meta", Topic.TECH, "https://engineering.fb.com/feed/", official = true),
        rss("nvidia", "NVIDIA", Topic.TECH, "https://blogs.nvidia.com/feed/", official = true),
        rss("apple", "Apple", Topic.TECH, "https://www.apple.com/newsroom/rss-feed.rss", official = true),
        rss("apple-ml", "Apple ML Research", Topic.TECH, "https://machinelearning.apple.com/rss.xml", official = true),
        rss("aws", "AWS", Topic.TECH, "https://aws.amazon.com/blogs/aws/feed/", official = true),
        rss("mistral", "Mistral AI", Topic.TECH, "https://mistral.ai/rss.xml", official = true),
        rss("huggingface", "Hugging Face", Topic.TECH, "https://huggingface.co/blog/feed.xml", official = true),
        rss("github", "GitHub", Topic.TECH, "https://github.blog/feed/", official = true),
        rss("android-dev", "Android Developers", Topic.TECH, "https://android-developers.googleblog.com/feeds/posts/default", official = true),
        // Release feeds use GitHub's standard address; they could not be fetched from the build machine.
        rss("gh-ollama", "Ollama releases", Topic.TECH, "https://github.com/ollama/ollama/releases.atom", official = true),
        rss("gh-transformers", "Transformers releases", Topic.TECH, "https://github.com/huggingface/transformers/releases.atom", official = true),
        rss("gh-pytorch", "PyTorch releases", Topic.TECH, "https://github.com/pytorch/pytorch/releases.atom", official = true),
        // Where things surface early
        rss("hn", "Hacker News", Topic.TECH, "https://hnrss.org/frontpage?points=150"),
        Source("arxiv", "arXiv", Topic.TECH, Kind.PAPERS, "https://huggingface.co/api/daily_papers?limit=50", note = "The day's most upvoted AI papers"),
        rss("willison", "Simon Willison", Topic.TECH, "https://simonwillison.net/atom/everything/"),
        // Reporting
        rss("techcrunch", "TechCrunch", Topic.TECH, "https://techcrunch.com/feed/"),
        rss("verge", "The Verge", Topic.TECH, "https://www.theverge.com/rss/index.xml", note = PAYWALL),
        rss("ars", "Ars Technica", Topic.TECH, "https://feeds.arstechnica.com/arstechnica/index"),
        rss("register", "The Register", Topic.TECH, "https://www.theregister.com/headlines.atom"),
        rss("bbc-tech", "BBC Technology", Topic.TECH, "https://feeds.bbci.co.uk/news/technology/rss.xml"),
        rss("guardian-tech", "Guardian Technology", Topic.TECH, "https://www.theguardian.com/technology/rss"),
        rss("mit-tr", "MIT Technology Review", Topic.TECH, "https://www.technologyreview.com/feed/", on = false, note = PAYWALL),
        rss("wired", "WIRED", Topic.TECH, "https://www.wired.com/feed/rss", on = false, note = PAYWALL),
        yt("Fireship", Topic.TECH, "UCsBjURrPoezykLs9EqgamOA"),
        yt("Two Minute Papers", Topic.TECH, "UCbfYPyITQ-7l4upoX8nvctg"),
        yt("AI Explained", Topic.TECH, "UCNJ1Ymd5yFuUPtn21xtRbbw"),
        yt("Computerphile", Topic.TECH, "UC9-y-6csu5WGm29I7JiwpnA"),

        // Markets
        rss("boe", "Bank of England", Topic.MARKETS, "https://www.bankofengland.co.uk/rss/news", official = true),
        rss("fed", "Federal Reserve", Topic.MARKETS, "https://www.federalreserve.gov/feeds/press_all.xml", official = true),
        rss("ecb", "European Central Bank", Topic.MARKETS, "https://www.ecb.europa.eu/rss/press.html", official = true),
        rss("sec", "SEC", Topic.MARKETS, "https://www.sec.gov/news/pressreleases.rss", official = true),
        rss("fca", "FCA", Topic.MARKETS, "https://www.fca.org.uk/news/rss.xml", official = true),
        rss("bbc-business", "BBC Business", Topic.MARKETS, "https://feeds.bbci.co.uk/news/business/rss.xml"),
        rss("guardian-business", "Guardian Business", Topic.MARKETS, "https://www.theguardian.com/uk/business/rss"),
        rss("sky-business", "Sky News Business", Topic.MARKETS, "https://feeds.skynews.com/feeds/rss/business.xml"),
        rss("cityam", "City AM", Topic.MARKETS, "https://www.cityam.com/feed/"),
        // The economy section; Investing.com's main feed is mostly automated stock write-ups.
        rss("investing", "Investing.com", Topic.MARKETS, "https://www.investing.com/rss/news_14.rss"),
        rss("marketwatch", "MarketWatch", Topic.MARKETS, "https://feeds.content.dowjones.io/public/rss/mw_topstories", on = false, note = PAYWALL),
        yt("Bloomberg Originals", Topic.MARKETS, "UCUMZ7gohGI9HcU9VNsr2FJQ"),
        yt("Patrick Boyle", Topic.MARKETS, "UCASM0cgfkJxQ1ICmRilfHLw"),
        yt("The Plain Bagel", Topic.MARKETS, "UCFCEuCsyWP0YkP3CZ3Mr01Q"),

        // Art
        Source("artic", "Art Institute of Chicago", Topic.ART, Kind.ARTIC, "https://api.artic.edu/api/v1/artworks/search"),
        Source("cleveland", "Cleveland Museum of Art", Topic.ART, Kind.CLEVELAND, "https://openaccess-api.clevelandart.org/api/artworks/"),
        Source("met", "The Met", Topic.ART, Kind.MET, "https://collectionapi.metmuseum.org/public/collection/"),
        rss("colossal", "Colossal", Topic.ART, "https://www.thisiscolossal.com/feed/"),
        rss("pdr", "The Public Domain Review", Topic.ART, "https://publicdomainreview.org/rss.xml"),
        rss("open-culture", "Open Culture", Topic.ART, "https://www.openculture.com/feed"),
        rss("modern-met", "My Modern Met", Topic.ART, "https://mymodernmet.com/feed/"),
        yt("Great Art Explained", Topic.ART, "UCePDFpCr78_qmVtpoB1Axaw"),
        yt("The National Gallery", Topic.ART, "UCrPOgNsUldOtQsTf9Kjlm_A"),
        yt("Nerdwriter", Topic.ART, "UCJkMlOu7faDgqh4PfzbpLdg"),

        // Live music
        Source("concerts", "Internet Archive", Topic.MUSIC, Kind.CONCERTS, "https://archive.org/advancedsearch.php", note = "Full live recordings, no ads"),
        yt("KEXP", Topic.MUSIC, "UC3I2GFN_F8WudD_2jUZbojA"),
        yt("NPR Music", Topic.MUSIC, "UC4eYXhJI4-7wSWc8UNRwD4A"),
        yt("COLORS", Topic.MUSIC, "UC2Qw1dzXDBAZPwS7zm37g8g"),
        yt("Audiotree", Topic.MUSIC, "UCWjmAUHmajb1-eo5WKk_22A"),
        yt("La Blogothèque", Topic.MUSIC, "UCFAKGci5lneha2x4XMbzYrQ"),
        yt("Cercle", Topic.MUSIC, "UCPKT_csvP72boVX0XrMtagQ"),
        yt("Coke Studio India", Topic.MUSIC, "UCXuO_AmrcE16fDoNiq9JZZg"),
        yt("Coke Studio Pakistan", Topic.MUSIC, "UCM1VesJtJ9vTXcMLLr_FfdQ"),
        yt("GemsOnVHS", Topic.MUSIC, "UCmjd-FtrrqlYiAnHlaArU9Q"),

        // Adventure
        rss("explorersweb", "ExplorersWeb", Topic.ADVENTURE, "https://explorersweb.com/feed/"),
        rss("atlas-obscura", "Atlas Obscura", Topic.ADVENTURE, "https://www.atlasobscura.com/feeds/latest"),
        rss("climbing", "Climbing", Topic.ADVENTURE, "https://www.climbing.com/feed/"),
        rss("bikepacking", "Bikepacking", Topic.ADVENTURE, "https://bikepacking.com/feed/"),
        rss("sidetracked", "Sidetracked", Topic.ADVENTURE, "https://www.sidetracked.com/feed/"),
        rss("xcmag", "Cross Country", Topic.ADVENTURE, "https://xcmag.com/feed/", note = "Paragliding"),
        yt("Patagonia", Topic.ADVENTURE, "UCl3xZ-f3cQhOHvH6f-7-ssQ"),
        yt("The North Face", Topic.ADVENTURE, "UCNfWDbERpf34FsSWIpqGD0Q"),
        yt("Salomon TV", Topic.ADVENTURE, "UCCH7Ny59oLRGfw3imhL0d7A"),
        yt("Kraig Adams", Topic.ADVENTURE, "UCpnuadQ_w3r6f4Q_NRlqd-w"),
        yt("National Geographic", Topic.ADVENTURE, "UCpVm7bg6pXKo1Pr6k5kxG9A"),

        // Photo & film
        rss("nasa", "NASA Image of the Day", Topic.FILM, "https://www.nasa.gov/feeds/iotd-feed/"),
        rss("petapixel", "PetaPixel", Topic.FILM, "https://petapixel.com/feed/"),
        rss("bjp", "British Journal of Photography", Topic.FILM, "https://www.1854.photography/feed/"),
        rss("magnum", "Magnum Photos", Topic.FILM, "https://www.magnumphotos.com/feed/"),
        rss("sotw", "Short of the Week", Topic.FILM, "https://www.shortoftheweek.com/feed/"),
        rss("nofilmschool", "No Film School", Topic.FILM, "https://nofilmschool.com/rss.xml"),
        yt("Omeleto", Topic.FILM, "UCTMt7iMWa7jy0fNXIktwyLA"),
        yt("StudioBinder", Topic.FILM, "UCUFoQUaVRt3MVFxqwPUMLCQ"),
        yt("In Depth Cine", Topic.FILM, "UCUodELQsFwF8dq0X-bK9FQQ"),
        yt("Every Frame a Painting", Topic.FILM, "UCjFqcJQXGZ6T6sxyFB-5i6A"),
        yt("Sean Tucker", Topic.FILM, "UC_43mQmHwHPTBBqImFrWU3Q"),
    )
}
