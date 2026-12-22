package local.escale.feed.core

import kotlinx.serialization.Serializable

/** A subscription. */
@Serializable
data class Feed(
    val url: String,
    val name: String,
    val enabled: Boolean = true,
    val images: Boolean = true,
    val tags: List<String> = emptyList(),
    /** Articles that contain one of these are left out; `/…/` is a regular expression. */
    val hide: List<String> = emptyList(),
) {
    fun hides(article: Article): Boolean = hide.any { rule ->
        val texts = listOf(article.title, article.text, article.url)
        if (rule.length > 2 && rule.startsWith('/') && rule.endsWith('/')) {
            val regex = runCatching { Regex(rule.substring(1, rule.length - 1), RegexOption.IGNORE_CASE) }.getOrNull()
            regex != null && texts.any(regex::containsMatchIn)
        } else rule.isNotBlank() && texts.any { it.contains(rule, ignoreCase = true) }
    }
}

@Serializable
data class Article(
    val url: String,
    val title: String,
    /** Its description as plain text. */
    val text: String = "",
    val image: String? = null,
    /** The feed's address. */
    val feed: String,
    /** The feed's name when this was fetched, for a saved article whose feed is gone. */
    val source: String = "",
    /** In ms; when it was first seen, if the feed does not say. */
    val date: Long,
    /** Its most telling words, and how telling each one is. */
    val words: Map<String, Float> = emptyMap(),
)

/** An article, with others about the same thing. */
data class Story(val article: Article, val similar: List<Article> = emptyList()) {
    val all get() = listOf(article) + similar
}

/** Part of an article, for the reader. */
@Serializable
sealed interface Block {
    @Serializable
    data class Heading(val text: Rich) : Block

    @Serializable
    data class Paragraph(val text: Rich) : Block

    /** [marker] is its number, or a bullet. */
    @Serializable
    data class Item(val text: Rich, val marker: String, val depth: Int) : Block

    @Serializable
    data class Quote(val text: Rich) : Block

    @Serializable
    data class Code(val text: String) : Block

    @Serializable
    data class Image(val url: String, val caption: String) : Block
}

@Serializable
data class Rich(val text: String, val spans: List<Span> = emptyList())

@Serializable
data class Span(val start: Int, val end: Int, val style: Style, val link: String = "") {
    enum class Style { Bold, Italic, Code, Link }
}

/** An article's own page, ready to read. */
@Serializable
data class Page(val title: String, val byline: String, val blocks: List<Block>)
