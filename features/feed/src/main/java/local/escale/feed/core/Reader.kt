package local.escale.feed.core

import net.dankito.readability4j.extended.Readability4JExtended
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** Turns a web page into just its article, as blocks the reader can draw without a web view. */
object Reader {
    /** Null when no article is found in it. */
    fun page(bytes: ByteArray, charset: String?, url: String): Page? {
        val html = Jsoup.parse(bytes.inputStream(), charset, url).outerHtml()
        val found = Readability4JExtended(url, html).parse()
        val content = found.content ?: return null
        return page(content, url, found.title.orEmpty(), found.byline.orEmpty())
    }

    /** From HTML that is already just the article, as some feeds carry. */
    fun page(html: String, url: String, title: String, byline: String = ""): Page? {
        val blocks = Blocks().apply { walk(Jsoup.parseBodyFragment(html, url).body(), 0); flush() }.out
        // Many pages repeat the title above the text.
        val rest = if ((blocks.firstOrNull() as? Block.Heading)?.text?.text.equals(title, true)) blocks.drop(1) else blocks
        val length = rest.sumOf { it.length }
        return if (length < 200) null else Page(title.trim(), byline.trim().take(120), rest)
    }

    private val Block.length get() = when (this) {
        is Block.Paragraph -> text.text.length
        is Block.Item -> text.text.length
        is Block.Quote -> text.text.length
        is Block.Code -> text.length
        is Block.Heading, is Block.Image -> 0
    }

    private class Blocks {
        val out = mutableListOf<Block>()
        private val text = StringBuilder()
        private val spans = mutableListOf<Span>()
        private var wrap: (Rich) -> Block = Block::Paragraph

        /** Ends the paragraph being written, without the spaces around it. */
        fun flush() {
            val raw = text.toString()
            val start = raw.length - raw.trimStart().length
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty()) out += wrap(Rich(trimmed, spans.mapNotNull {
                val from = (it.start - start).coerceIn(0, trimmed.length)
                val to = (it.end - start).coerceIn(0, trimmed.length)
                if (from < to) it.copy(start = from, end = to) else null
            }))
            text.clear()
            spans.clear()
        }

        private fun block(element: Element, depth: Int, kind: ((Rich) -> Block)? = null) {
            flush()
            val outer = wrap
            if (kind != null) wrap = kind
            walk(element, depth)
            flush()
            wrap = outer
        }

        private fun span(element: Element, depth: Int, style: Span.Style, link: String = "") {
            val start = text.length
            val blocks = out.size
            walk(element, depth)
            // A link around whole blocks has been written out already; only the text after them is left.
            val from = if (out.size == blocks) start else 0
            if (text.length > from) spans += Span(from, text.length, style, link)
        }

        fun walk(parent: Element, depth: Int) {
            for (node in parent.childNodes()) visit(node, depth)
        }

        private fun visit(node: Node, depth: Int) {
            if (node is TextNode) {
                val words = node.wholeText.replace(SPACES, " ")
                text.append(if (text.isEmpty() || text.last().isWhitespace()) words.trimStart() else words)
                return
            }
            val element = node as? Element ?: return
            when (element.normalName()) {
                "script", "style", "button", "form", "input", "select", "svg", "nav", "noscript" -> {}
                "br" -> text.append('\n')
                "b", "strong" -> span(element, depth, Span.Style.Bold)
                "i", "em", "cite" -> span(element, depth, Span.Style.Italic)
                "code", "kbd", "samp" -> span(element, depth, Span.Style.Code)
                "a" -> element.absUrl("href").let { if (it.startsWith("http")) span(element, depth, Span.Style.Link, it) else walk(element, depth) }
                "img" -> image(element, "")
                "figure" -> {
                    val caption = element.selectFirst("figcaption")?.text().orEmpty()
                    val picture = element.selectFirst("img")
                    if (picture != null && element.selectFirst("table, pre") == null) image(picture, caption) else block(element, depth)
                }
                "iframe", "video", "audio" -> {
                    val source = element.absUrl("src").ifEmpty { element.selectFirst("source")?.absUrl("src").orEmpty() }
                    if (source.startsWith("http")) {
                        flush()
                        val label = "▶ " + source.substringAfter("://").substringBefore('/').removePrefix("www.")
                        out += Block.Paragraph(Rich(label, listOf(Span(0, label.length, Span.Style.Link, source))))
                    }
                }
                "h1", "h2", "h3", "h4", "h5", "h6" -> block(element, depth, Block::Heading)
                "blockquote" -> block(element, depth, Block::Quote)
                "pre" -> {
                    flush()
                    element.wholeText().trim('\n').takeIf { it.isNotBlank() }?.let { out += Block.Code(it) }
                }
                "ul", "ol" -> {
                    flush()
                    val items = element.children().filter { it.normalName() == "li" }
                    items.forEachIndexed { i, item ->
                        val marker = if (element.normalName() == "ol") "${i + (element.attr("start").toIntOrNull() ?: 1)}." else "•"
                        block(item, depth + 1) { Block.Item(it, marker, depth) }
                    }
                }
                "tr" -> {
                    val cells = element.children().map { it.text() }.filter { it.isNotEmpty() }
                    flush()
                    if (cells.isNotEmpty()) cells.joinToString(" · ").let { out += Block.Paragraph(Rich(it)) }
                }
                "span", "small", "sub", "sup", "u", "s", "mark", "time", "abbr", "q", "font", "label", "ins", "del", "picture" -> walk(element, depth)
                else -> block(element, depth)
            }
        }

        private fun image(element: Element, caption: String) {
            val width = element.attr("width").toIntOrNull() ?: 999
            val source = listOf("data-src", "data-original", "src").map { element.absUrl(it) }.firstOrNull { it.startsWith("http") }
                ?: element.attr("srcset").substringBefore(',').trim().substringBefore(' ').takeIf { it.startsWith("http") }
            if (source == null || width < 64) return
            flush()
            if (out.none { it is Block.Image && it.url == source }) out += Block.Image(source, caption.ifEmpty { element.attr("title") })
        }
    }

    private val SPACES = Regex("\\s+")
}
