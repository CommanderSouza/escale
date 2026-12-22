package local.escale.feed.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** What a feed's address gave: its title, its articles, and the full text of those that carry it. */
class ParsedFeed(val title: String, val articles: List<Article>, val contents: Map<String, String>)

/** Reads RSS 0.9x, 1.0 and 2.0, and Atom, as forgivingly as the web needs. */
object FeedParser {
    private const val FULL_TEXT = 1500

    /** Null when this is not a feed. [charset] is what the server said, if anything. */
    fun parse(bytes: ByteArray, charset: String?, url: String, now: Long): ParsedFeed? {
        val doc = Jsoup.parse(bytes.inputStream(), charset?.takeIf { runCatching { java.nio.charset.Charset.isSupported(it) }.getOrDefault(false) }, url, Parser.xmlParser())
        val root = doc.children().firstOrNull { it.named("rss", "rdf:RDF", "feed", "channel") } ?: return null
        val channel = if (root.named("feed", "channel")) root else root.child("channel") ?: root
        // RSS 1.0 keeps its items beside the channel, not in it.
        val items = channel.children().filter { it.named("item", "entry") }.ifEmpty { root.children().filter { it.named("item") } }
        val contents = mutableMapOf<String, String>()
        val articles = items.mapNotNull { item ->
            val link = link(item, url) ?: return@mapNotNull null
            val content = item.child("content:encoded", "content")?.markup().orEmpty()
            val description = item.child("description", "summary")?.markup().orEmpty()
                .ifEmpty { item.getAllElements().firstOrNull { it.named("media:description") }?.wholeText().orEmpty() }
            val body = Jsoup.parseBodyFragment(description.ifEmpty { content }, link).body()
            val title = item.child("title")?.markup()?.let(::plain).orEmpty().ifEmpty { body.text().take(100) }
            if (title.isEmpty()) return@mapNotNull null
            if (content.length > FULL_TEXT) contents[link] = content
            Article(
                url = link,
                title = title.take(300),
                text = body.text().take(1000),
                image = image(item) ?: picture(body) ?: picture(Jsoup.parseBodyFragment(content, link).body()),
                feed = url,
                date = item.child("dc:date", "pubDate", "published", "updated", "date")?.text()?.let(::date)?.coerceAtMost(now) ?: now,
            )
        }.distinctBy { it.url }
        return ParsedFeed(channel.child("title")?.markup()?.let(::plain).orEmpty(), articles, contents)
    }

    /** The feeds a web page says it has. */
    fun discover(html: ByteArray, charset: String?, url: String): List<String> =
        Jsoup.parse(html.inputStream(), charset, url).select("link[rel~=(?i)alternate][type~=(?i)application/(rss|atom)\\+xml]")
            .map { it.absUrl("href") }.filter { it.startsWith("http") }.distinct()

    private fun Element.named(vararg names: String) = names.any { it.equals(tagName(), ignoreCase = true) }

    /** The first child with one of these names, trying the names in order, and skipping empty ones. */
    private fun Element.child(vararg names: String): Element? =
        names.firstNotNullOfOrNull { name -> children().firstOrNull { it.named(name) && (it.hasText() || it.childrenSize() > 0) } }

    /** An element's content as HTML: escaped or in CDATA, or, in Atom, also right there as XHTML. */
    private fun Element.markup() = if (attr("type").equals("xhtml", true) || childrenSize() > 0) html() else wholeText().trim()

    private fun plain(html: String) = Jsoup.parseBodyFragment(html).text().trim()

    private fun link(item: Element, base: String): String? {
        val links = item.children().filter { it.named("link") }
        val link = links.firstOrNull { it.hasAttr("href") && it.attr("rel").lowercase().let { r -> r.isEmpty() || r == "alternate" } }?.attr("href")
            ?: links.firstOrNull { it.hasText() }?.text()
            ?: links.firstOrNull()?.attr("href")?.ifEmpty { null }
            ?: item.child("guid", "id")?.text()?.takeIf { it.startsWith("http") }
            ?: return null
        val full = runCatching { URI(base).resolve(link.trim().replace(" ", "%20")).toString() }.getOrDefault(link.trim())
        return if (full.startsWith("http")) withoutTracking(full) else null
    }

    /** The same article gets a new address from each campaign; this makes it one again. */
    internal fun withoutTracking(url: String): String {
        val address = url.substringBefore('#')
        val query = address.substringAfter('?', "")
        if (query.isEmpty()) return address
        val kept = query.split('&').filterNot { it.startsWith("utm_") || it.startsWith("at_medium") || it.startsWith("at_campaign") }
        return address.substringBefore('?') + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    }

    private fun image(item: Element): String? = item.getAllElements().firstOrNull {
        val type = it.attr("type") + it.attr("medium")
        when {
            it.named("media:thumbnail") -> true
            it.named("enclosure", "media:content") -> "image" in type || type.isEmpty() && PICTURE.containsMatchIn(it.attr("url"))
            else -> false
        } && it.attr("url").startsWith("http")
    }?.attr("url")

    private val PICTURE = Regex("\\.(jpe?g|png|webp|avif)\\b", RegexOption.IGNORE_CASE)

    /** The first real picture in some HTML, not a tracking pixel or an icon. */
    private fun picture(body: Element): String? = body.select("img").firstOrNull {
        (it.attr("width").toIntOrNull() ?: 999) > 64 && (it.attr("height").toIntOrNull() ?: 999) > 64 && it.absUrl("src").startsWith("http")
    }?.absUrl("src")

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val MAIL_DATE = Regex("(\\d{1,2})\\s+([A-Za-z]{3})[a-z]*\\.?\\s+(\\d{2,4})(?:\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?\\s*([A-Za-z]+|[+-]\\d{2}:?\\d{2})?")
    private val ZONES = mapOf("EST" to -5, "EDT" to -4, "CST" to -6, "CDT" to -5, "MST" to -7, "MDT" to -6, "PST" to -8, "PDT" to -7, "CET" to 1, "CEST" to 2, "BRT" to -3)

    /** Reads RSS's mail-style dates and Atom's ISO ones. Null when it is neither. */
    internal fun date(text: String): Long? {
        val iso = text.trim()
        runCatching { return OffsetDateTime.parse(iso).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(iso).toEpochMilli() }
        runCatching { return LocalDateTime.parse(iso.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() }
        runCatching { return LocalDate.parse(iso).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }
        val (day, month, year, hour, minute, second, zone) = MAIL_DATE.find(iso)?.destructured ?: return null
        return runCatching {
            val offset = when {
                zone.startsWith('+') || zone.startsWith('-') -> ZoneOffset.of(if (':' in zone) zone else zone.take(3) + ":" + zone.drop(3))
                else -> ZoneOffset.ofHours(ZONES[zone.uppercase()] ?: 0)
            }
            val y = year.toInt().let { if (it < 100) 2000 + it else it }
            LocalDateTime.of(y, MONTHS.indexOf(month.lowercase()) + 1, day.toInt(), hour.toIntOrNull() ?: 0, minute.toIntOrNull() ?: 0, second.toIntOrNull() ?: 0)
                .toInstant(offset).toEpochMilli()
        }.getOrNull()
    }
}
