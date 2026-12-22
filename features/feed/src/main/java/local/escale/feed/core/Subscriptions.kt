package local.escale.feed.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/** Feeds, and saved articles, from a file. */
class Imported(val feeds: List<Feed>, val saved: List<Article>)

/** Moves subscriptions in and out: OPML, and also Nunti's own backups to come from there. */
object Subscriptions {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Null when the file is neither. */
    fun read(text: String, now: Long): Imported? =
        (if (text.trimStart().startsWith('{')) nunti(text, now) else opml(text))?.takeIf { it.feeds.isNotEmpty() || it.saved.isNotEmpty() }

    private fun opml(text: String): Imported? {
        val root = Jsoup.parse(text, "", Parser.xmlParser()).getElementsByTag("opml").firstOrNull() ?: return null
        val feeds = mutableListOf<Feed>()
        fun walk(parent: Element, folders: List<String>) {
            for (outline in parent.children()) {
                if (!outline.tagName().equals("outline", true)) { walk(outline, folders); continue }
                val url = outline.attributes().getIgnoreCase("xmlUrl").trim()
                val name = outline.attributes().run { getIgnoreCase("title").ifBlank { getIgnoreCase("text") } }.trim()
                if (url.isEmpty()) walk(outline, folders + listOf(name).filter { it.isNotEmpty() })
                else {
                    val categories = outline.attributes().getIgnoreCase("category").split(',').map { it.trim().trim('/') }.filter { it.isNotEmpty() }
                    feeds += Feed(withScheme(url), name.ifEmpty { nameFrom(url) }, tags = (folders + categories).distinct())
                }
            }
        }
        walk(root, emptyList())
        return Imported(feeds.distinctBy { it.url }, emptyList())
    }

    /** Each tag is a category, so a feed with several is still listed once. */
    fun write(feeds: List<Feed>): String {
        val doc = Document.createShell("").apply { outputSettings().syntax(Document.OutputSettings.Syntax.xml); empty() }
        val opml = doc.appendElement("opml").attr("version", "2.0")
        opml.appendElement("head").appendElement("title").text("Escale")
        val body = opml.appendElement("body")
        for (feed in feeds) body.appendElement("outline").attr("type", "rss").attr("text", feed.name).attr("title", feed.name)
            .also { it.attributes().put("xmlUrl", feed.url) }
            .also { if (feed.tags.isNotEmpty()) it.attr("category", feed.tags.joinToString(",")) }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + doc.outerHtml()
    }

    fun withScheme(url: String) = if ("://" in url) url else "https://$url"

    fun nameFrom(url: String) = withScheme(url).substringAfter("://").substringBefore('/').substringAfter('@').removePrefix("www.").removePrefix("rss.").removePrefix("feeds.")

    @Serializable private class NuntiBackup(val UserSettings: NuntiSettings? = null, val Saved: List<NuntiArticle> = emptyList())
    @Serializable private class NuntiSettings(val FeedList: List<NuntiFeed> = emptyList())
    @Serializable private class NuntiTag(val name: String = "")
    @Serializable private class NuntiRule(val value: String = "", val isRegex: Boolean = false)
    @Serializable private class NuntiFeed(
        val url: String = "", val name: String = "", val enabled: Boolean = true, val noImages: Boolean = false,
        val tags: List<NuntiTag> = emptyList(), val rules: List<NuntiRule> = emptyList(),
    )
    @Serializable private class NuntiArticle(
        val title: String = "", val description: String = "", val cover: String? = null, val url: String = "",
        val source: String = "", val sourceUrl: String = "", val date: String? = null,
    )

    private fun nunti(text: String, now: Long): Imported? {
        val backup = runCatching { json.decodeFromString<NuntiBackup>(text) }.getOrNull() ?: return null
        return Imported(
            backup.UserSettings?.FeedList.orEmpty().filter { it.url.isNotBlank() }.map { feed ->
                Feed(withScheme(feed.url), feed.name.ifBlank { nameFrom(feed.url) }, feed.enabled, !feed.noImages, feed.tags.map { it.name },
                    feed.rules.map { if (it.isRegex) "/${it.value}/" else it.value })
            }.distinctBy { it.url },
            backup.Saved.filter { it.url.startsWith("http") }.map {
                Article(it.url, it.title, it.description, it.cover, it.sourceUrl, it.source, it.date?.let(FeedParser::date) ?: now)
            },
        )
    }
}
