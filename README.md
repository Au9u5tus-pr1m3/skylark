# Skylark

A personal Android app that replaces Instagram for news, knowledge and inspiration. One feed of tech, AI and markets news with art, live music, adventure and photography woven in. News runs out; inspiration carries on.

No accounts, no server, no notifications, no running cost. The phone collects everything itself from free, open feeds.

## Install

1. On your phone, open [Releases](../../releases) and download the newest `skylark-….apk`.
2. Open it. Android asks once for permission to install apps from your browser.
3. To update, install a newer release over the top. Saved posts and sources are kept.

Only install Skylark from this repository's Releases page. The signing key (`app/sideload.jks`) is public because the repository is, so a file from anywhere else could carry the same signature.

## How the feed works

- News covers the last 48 hours, newest first. Each extra outlet covering a story counts as three hours of freshness, up to twelve.
- Posts about the same story are grouped, led by the organisation that made the news where there is one.
- After every three news posts comes one piece of inspiration, taking turns between topics and sources.
- A post counts as seen once it has been on screen for most of a second. Seen posts leave the main feed but stay in their topic tab.

## Code

| Folder | What it does |
| --- | --- |
| `data` | Database, starting sources (`Catalog.kt`), refresh |
| `feed` | Reading feeds, grouping stories, ordering the feed |
| `net` | Downloads, museum and concert collections, adding sources |
| `reader` | Article reader with ad and tracker blocking |
| `media` | YouTube player and concert player |
| `ui` | Screens |

```
./gradlew testDebugUnitTest                 # logic tests
./gradlew testDebugUnitTest -Dlive=true     # also fetches every source and draws the screens into app/build/shots
./gradlew assembleRelease
```

Every push to `main` runs the tests, builds the app, and walks through it on an emulator (pictures on the `ci-shots` branch). To publish a release, open Actions, choose Build, press Run workflow and type a version such as `0.2`.

## Credits

Fonts: Newsreader and Schibsted Grotesk (SIL Open Font Licence). Blocklist: [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (MIT). Art: Art Institute of Chicago, Cleveland Museum of Art and The Met open access collections. Concerts: Internet Archive Live Music Archive.
