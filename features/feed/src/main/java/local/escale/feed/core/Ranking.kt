package local.escale.feed.core

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * What the feed has learned, after Nunti: a weight for each word, from the articles liked and
 * disliked. A second set starts empty and collects the same ratings; once it has enough of them it
 * takes over, so old interests fade.
 */
@Serializable
data class Learning(
    val current: Taste = Taste(),
    val next: Taste = Taste(),
    /** How each article was last rated, the newest last. Rated articles do not come back. */
    val ratings: Map<String, Float> = emptyMap(),
) {
    /** Until then there is not enough to go by, and the newest articles come first. */
    val ready get() = current.likes + current.dislikes >= ENOUGH

    /** Rates [article]: [LIKE], [READ] or [DISLIKE]. A new rating replaces an earlier one. */
    fun rate(article: Article, rating: Float): Learning {
        val before = ratings[article.url]
        // Opening an article says less than an explicit rating.
        if (before == rating || rating == READ && before != null) return this
        val seen = (ratings - article.url + (article.url to rating)).let { all -> if (all.size > SEEN) all.entries.drop(all.size - SEEN).associate { it.toPair() } else all }
        val current = current.rate(article, rating - (before ?: 0f), first = before == null)
        val next = next.rate(article, rating - (before ?: 0f), first = before == null)
        return if (next.likes + next.dislikes > ENOUGH * 2) Learning(next, Taste(), seen) else Learning(current, next, seen)
    }

    fun score(article: Article): Float = article.words.entries.sumOf { (word, weight) -> (weight * (current.words[word] ?: 0f)).toDouble() }.toFloat()

    companion object {
        const val LIKE = 1f
        const val READ = 0.5f
        const val DISLIKE = -1f
        const val ENOUGH = 50
        private const val SEEN = 1000
    }
}

@Serializable
data class Taste(val likes: Int = 0, val dislikes: Int = 0, val words: Map<String, Float> = emptyMap()) {
    internal fun rate(article: Article, change: Float, first: Boolean): Taste {
        val up = change > 0
        // The rarer kind of rating counts for more, so one kind cannot drown out the other.
        val balance = ((if (up) dislikes + 1f else likes + 1f) / (if (up) likes + 1f else dislikes + 1f)).coerceIn(0.25f, 4f)
        val words = words.toMutableMap()
        for ((word, weight) in article.words) words[word] = (words[word] ?: 0f) + change * balance * weight
        return Taste(likes + if (first && up) 1 else 0, dislikes + if (first && !up) 1 else 0, words)
    }
}

object Ranking {
    private const val WORDS = 20
    /** Two articles this alike, of 1, tell the same story. */
    private const val ALIKE = 0.4f
    private const val DAY = 86_400_000f
    /** How many of the articles come from anywhere in the list, so new interests get a chance. */
    private const val DISCOVER = 0.1f

    private val SPLIT = Regex("[^\\p{L}\\p{N}]+")
    private fun terms(article: Article) = "${article.title} ${article.text}".lowercase().split(SPLIT).filter { it.length > 1 }

    /** Finds each article's telling words: common in it, and rare in the rest of its feed (TF-IDF). */
    fun withWords(articles: List<Article>): List<Article> = articles.groupBy { it.feed }.values.flatMap { feed ->
        val terms = feed.map(::terms)
        val documents = terms.flatMap { it.toSet() }.groupingBy { it }.eachCount()
        feed.zip(terms) { article, words ->
            val counts = words.groupingBy { it }.eachCount()
            article.copy(words = counts
                .mapValues { (word, count) -> count.toFloat() / words.size * (ln(feed.size / (1f + documents.getValue(word))) + 1f) * 10f }
                .entries.sortedByDescending { it.value }.take(WORDS).associate { it.toPair() })
        }
    }

    /** The best first. [seed] picks the discoveries, so the order holds still until the next refresh. */
    fun byTaste(stories: List<Story>, learning: Learning, now: Long, seed: Int): List<Story> {
        if (!learning.ready) return byDate(stories)
        val scores = stories.associateWith { story -> story.all.map(learning::score).average().toFloat() }
        val scale = scores.values.maxOfOrNull(::abs)?.takeIf { it > 0f } ?: 1f
        // A day costs a tenth of the best score, so good news does not stay on top for a week.
        val sorted = stories.sortedByDescending { scores.getValue(it) / scale - (now - it.article.date) / DAY * 0.1f }.toMutableList()
        val random = Random(seed)
        for (i in 6 until sorted.size - 5) {
            if (random.nextFloat() > DISCOVER) continue
            sorted.add(i, sorted.removeAt(random.nextInt(i, sorted.size)))
        }
        return sorted
    }

    fun byDate(stories: List<Story>) = stories.sortedByDescending { it.article.date }

    /** Puts articles that tell the same story together, under the newest. */
    fun stories(articles: List<Article>): List<Story> {
        class Group(val first: Article, val norm: Float) { val all = mutableListOf(first) }

        val groups = mutableListOf<Group>()
        val byWord = HashMap<String, MutableSet<Group>>()
        for (article in articles.sortedByDescending { it.date }) {
            val norm = sqrt(article.words.values.sumOf { (it * it).toDouble() }).toFloat()
            val best = article.words.keys.flatMapTo(HashSet()) { byWord[it].orEmpty() }
                .map { it to alike(article, norm, it.first, it.norm) }.filter { it.second > ALIKE }.maxByOrNull { it.second }?.first
            if (best != null) best.all += article
            else Group(article, norm).also { group ->
                groups += group
                for (word in article.words.keys) byWord.getOrPut(word) { mutableSetOf() } += group
            }
        }
        return groups.map { Story(it.first, it.all.drop(1)) }
    }

    private fun alike(a: Article, normA: Float, b: Article, normB: Float): Float =
        if (normA * normB == 0f) 0f
        else a.words.entries.sumOf { (word, weight) -> (weight * (b.words[word] ?: 0f)).toDouble() }.toFloat() / (normA * normB)
}
