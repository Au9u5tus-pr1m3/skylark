# Skylark

A personal Android app that replaces Instagram and YouTube for news, knowledge and inspiration. One post to a screen: tech, AI and markets news, with Shorts, things to learn, art, live music, adventure and film woven in. News runs out; inspiration carries on.

No accounts, no server, no notifications, no running cost. The phone collects everything itself from free, open feeds.

## Install

1. On your phone, open [Releases](../../releases) and download the newest `skylark-….apk`.
2. Open it. Android asks once for permission to install apps from your browser.
3. To update, install a newer release over the top. Saved posts and sources are kept.

Only install Skylark from this repository's Releases page. The signing key (`app/sideload.jks`) is public because the repository is, so a file from anywhere else could carry the same signature.

## Using it

- Swipe up for the next post. However hard the flick, it moves one post.
- Videos start by themselves and stop when you move on. They start silently if the phone is on silent or something else is playing.
- Shorts fill most of the screen and start over when they end. In the Shorts topic, the row above the bar keeps to one subject, such as games, AI, art or comedy.
- Tap **Read article**, or slide it up, to read on the site itself with ads and trackers blocked. A post's video moves to the top and keeps playing. So does a video in the page itself.
- The round button beside the bar switches topic, and so does a sideways swipe. On a video, a sideways drag along the bottom edge is for its timeline.
- To add a source, open Sources and tap **+**. A YouTube channel's name is usually enough; a link to a channel, website or feed always works. A channel's Shorts and its longer videos are followed separately: choose **Shorts** under "Show it under" for the former, and the category they belong in.
- The Shorts channels are kept in folders by subject. Switch off a whole subject, or open it and switch off single channels.

## How the feed works

- News covers the last 48 hours, newest first. Each extra outlet covering a story counts as three hours of freshness, up to twelve.
- Posts about the same story are grouped, led by the organisation that made the news where there is one.
- After every news post comes a Short, and after every second one also something from the other topics, taking turns between topics and sources.
- Shorts go round the subjects, and every channel comes up once before any comes up twice. Games, AI, art, space, science and engineering have a place in every round; comedy, film, music, nature, history and money share two.
- Shorts whose maker marks them as advertising are left out.
- Articles about to come up are checked for a YouTube video, so that it can play on the post.
- While a video plays, a second player gets the next one ready. It starts once more than half of its post is in view. YouTube's player fetches the video itself only once it plays, so on a slow connection the still picture can stay a moment longer.
- A post counts as seen once it has been on screen for most of a second. Seen posts leave the main feed but stay in their topic, except Shorts, which move to the very end.

## Code

| Folder | What it does |
| --- | --- |
| `data` | Database, starting sources (`Catalog.kt`, `Shorts.kt`), refresh |
| `feed` | Reading feeds, grouping stories, ordering the feed |
| `net` | Downloads, museum and concert collections, adding sources |
| `reader` | Article reader with ad and tracker blocking, and keeping a site's own video in view (`KeepVideo.kt`) |
| `media` | YouTube player (`VideoStage.kt`) and concert player |
| `ui` | Screens |

```
./gradlew testDebugUnitTest                 # logic tests
./gradlew testDebugUnitTest -Dlive=true     # also fetches every source and draws the screens into app/build/shots
node tools/check_player.js app/src/main/java/com/prajwal/skylark/media/VideoStage.kt    # the player page, asked for everything in every order
./gradlew assembleRelease
```

Every push to `main` runs the tests, builds the app, and walks through it on an emulator (pictures on the `ci-shots` branch). YouTube turns those machines away, so the walk-through plays a stand-in clip through the app's own player page. To publish a release, open Actions, choose Build, press Run workflow and type a version such as `0.4`.

## Credits

Fonts: Newsreader and Schibsted Grotesk (SIL Open Font Licence). Glass: [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant (Apache 2.0). Blocklist: [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (MIT). GitHub Trending feed: [GitHubTrendingRSS](https://github.com/mshibanami/GitHubTrendingRSS). Feeds for sites that have none: [rss-feeds](https://github.com/Olshansk/rss-feeds). Art: Art Institute of Chicago, Cleveland Museum of Art and The Met open access collections. Concerts: Internet Archive Live Music Archive. Each source's icon belongs to its owner and is loaded from the source itself or a favicon service.
