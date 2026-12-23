# Feed

How the feed works. The module is `features/feed` (`local.escale.feed`); the page and the reader are
in `app/ui`, under `ui/feed`. What it does for the user: [the guide](user-guide/integrations/feed.md).

- **Parsing** (`core/FeedParser.kt`): RSS 1.0 and 2.0 and Atom, read with jsoup's XML parser. It also
  finds the feed of a site and strips tracking parameters from links.
- **Reader** (`core/Reader.kt`): Readability4J picks the article out of its page. It becomes a list of
  blocks (text, headings, pictures, quotes, lists, code) that Compose draws. No WebView, no scripts.
- **Ranking** (`core/Ranking.kt`): Nunti's idea. Each article becomes a set of weighted words
  (TF-IDF). A like counts 1, opening an article 0.5, a dislike -1. After 50 of them, articles are
  ordered by how close they are to what was liked. The same words group articles that tell one story.
- **Storage**: JSON files in the app's private `files/feed`: `library.json` (feeds, saved articles,
  learning, and the addresses of the last 5000 articles swiped away), `articles.json`, and one file per kept page. Only the library is part of a backup.
- **Fetching**: every three hours (WorkManager), when the page opens and the articles are over an hour
  old, and on demand. Feeds are asked with `ETag` and `If-Modified-Since`.

The core has no Android code; its tests run with `./gradlew :features:feed:testDebugUnitTest`.
