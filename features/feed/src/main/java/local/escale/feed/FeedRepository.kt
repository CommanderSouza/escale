package local.escale.feed

import android.content.Context
import android.net.ConnectivityManager
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.getSystemService
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import de.mm20.launcher2.backup.Backupable
import de.mm20.launcher2.preferences.feed.FeedOptions
import de.mm20.launcher2.preferences.feed.FeedSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import local.escale.feed.core.Article
import local.escale.feed.core.Feed
import local.escale.feed.core.FeedParser
import local.escale.feed.core.Learning
import local.escale.feed.core.Page
import local.escale.feed.core.Ranking
import local.escale.feed.core.Reader
import local.escale.feed.core.Story
import local.escale.feed.core.Subscriptions
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** How the last fetch of a feed went. */
@Serializable
data class Fetch(val etag: String? = null, val modified: String? = null, val error: String? = null)

/** The articles at hand; they can always be fetched again. */
@Serializable
data class Articles(val fetched: Long = 0, val all: List<Article> = emptyList(), val fetches: Map<String, Fetch> = emptyMap())

/**
 * What cannot be fetched again, and goes in Escale's backups. Its companion object must not be private:
 * the serializer is found through it, and in a release build a private one is out of reach.
 */
@Serializable
data class Library(
    val feeds: List<Feed> = emptyList(),
    val saved: List<Article> = emptyList(),
    val learning: Learning = Learning(),
    /** The addresses of articles swiped away, the newest last. They do not come back, and teach nothing. */
    val removed: Set<String> = emptySet(),
) {
    fun remove(urls: List<String>) = copy(removed = (removed - urls.toSet() + urls).let { if (it.size > REMOVED) it.drop(it.size - REMOVED).toSet() else it })

    fun bringBack(urls: List<String>) = copy(removed = removed - urls.toSet())
}

/** More than two weeks of swiping, after which articles are too old to be shown anyway. */
private const val REMOVED = 5000

/** The page of an article, or why there is none. */
sealed interface Reading {
    data class Ready(val page: Page) : Reading
    /** The page was fetched, but no article was found in it. */
    data object NoArticle : Reading
    data object NoConnection : Reading
}

/** The feeds, their articles, and what was learned from reading them. All of it stays on the device. */
class FeedRepository internal constructor(
    private val context: Context,
    private val settings: FeedSettings,
    private val web: Web = Web(),
) : Backupable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val folder = File(context.filesDir, "feed")
    private val pages = File(folder, "pages")

    /** Null until read from the disk. */
    private val _library = MutableStateFlow<Library?>(null)
    val library: StateFlow<Library?> = _library.asStateFlow()
    private val _articles = MutableStateFlow<Articles?>(null)
    val articles: StateFlow<Articles?> = _articles.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private val refresh = Mutex()
    private val writing = Mutex()

    /**
     * The articles in the order to show, without those already read or rated. It is made again after a
     * fetch or a change in the feeds, but not after a rating, so nothing moves while reading.
     */
    val stories: StateFlow<List<Story>?> = combine(
        articles.filterNotNull(),
        library.filterNotNull().map { it.feeds }.distinctUntilChanged(),
        settings.options.map { it.byTaste to it.group }.distinctUntilChanged(),
    ) { articles, feeds, (byTaste, group) -> arrange(articles, feeds, byTaste, group) }
        .stateIn(scope, SharingStarted.Lazily, null)

    init {
        scope.launch {
            folder.mkdirs()
            _library.value = read("library.json") ?: Library()
            _articles.value = read("articles.json") ?: Articles()
            // Kept in step with the settings: WorkManager remembers it from one start to the next.
            combine(settings.enabled, settings.options, library.filterNotNull()) { enabled, options, library ->
                (enabled && options.background && library.feeds.isNotEmpty()) to options.unmeteredOnly
            }.distinctUntilChanged().collect { (on, unmetered) -> schedule(on, unmetered) }
        }
    }

    private fun schedule(on: Boolean, unmetered: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!on) work.cancelUniqueWork(WORK)
        else work.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<FeedWorker>(3, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(if (unmetered) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true).build())
                .build(),
        )
    }

    private fun arrange(articles: Articles, feeds: List<Feed>, byTaste: Boolean, group: Boolean): List<Story> {
        val learning = _library.value?.learning ?: Learning()
        val removed = _library.value?.removed.orEmpty()
        val shown = feeds.filter { it.enabled }.associateBy { it.url }
        val left = articles.all.filter { article -> article.url !in learning.ratings && article.url !in removed && shown[article.feed]?.hides(article) == false }
            .map { if (shown.getValue(it.feed).images) it else it.copy(image = null) }
        val stories = if (group) Ranking.stories(left) else left.map { Story(it) }
        return if (byTaste) Ranking.byTaste(stories, learning, System.currentTimeMillis(), articles.fetched.hashCode()) else Ranking.byDate(stories)
    }

    // ---- Fetching ----

    /** Fetches when the articles are old, as when the page opens. */
    suspend fun refreshIfOld() {
        val articles = articles.filterNotNull().first()
        if (System.currentTimeMillis() - articles.fetched < FRESH) return
        val metered = context.getSystemService<ConnectivityManager>()?.isActiveNetworkMetered != false
        if (metered && settings.options.first().unmeteredOnly) return
        refresh()
    }

    /** Fetches every feed, to the end also when the caller goes away. False when none could be reached. */
    suspend fun refresh(): Boolean = scope.async {
        refresh.withLock {
            val feeds = library.filterNotNull().first().feeds.filter { it.enabled }
            if (feeds.isEmpty()) return@withLock true
            _refreshing.value = true
            try {
                val before = articles.filterNotNull().first()
                val now = System.currentTimeMillis()
                val slots = Semaphore(6)
                val results = coroutineScope { feeds.map { feed -> async { slots.withPermit { fetch(feed, before, now) } } }.awaitAll() }
                if (results.none { it.reached }) return@withLock false
                val options = settings.options.first()
                merge(before, results, now)
                keepPages(results, options)
                true
            } finally {
                _refreshing.value = false
            }
        }
    }.await()

    private class Result(val feed: Feed, val fetch: Fetch, val articles: List<Article>, val contents: Map<String, String> = emptyMap(), val reached: Boolean = true)

    private suspend fun fetch(feed: Feed, before: Articles, now: Long): Result {
        val last = before.fetches[feed.url] ?: Fetch()
        return try {
            val download = web.get(feed.url, last.etag, last.modified)
            if (download.body == null) return Result(feed, last.copy(error = null), emptyList())
            val parsed = FeedParser.parse(download.body, download.charset, feed.url, now)
                ?: return Result(feed, Fetch(error = NOT_A_FEED), emptyList())
            Result(feed, Fetch(download.etag, download.modified), parsed.articles.sortedByDescending { it.date }.take(PER_FEED), parsed.contents)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpError) {
            Result(feed, last.copy(error = "HTTP ${e.status}"), emptyList())
        } catch (e: Exception) {
            Log.w("Escale", "Could not fetch a feed", e)
            Result(feed, last.copy(error = e.javaClass.simpleName), emptyList(), reached = false)
        }
    }

    private suspend fun merge(before: Articles, results: List<Result>, now: Long) {
        val old = before.all.groupBy { it.feed }
        val all = results.flatMap { result ->
            val known = old[result.feed.url].orEmpty().associateBy { it.url }
            // An article without a date of its own keeps the time it was first seen.
            val fresh = result.articles.map { it.copy(source = result.feed.name, date = if (it.date == now) known[it.url]?.date ?: now else it.date) }
            (fresh + known.values).distinctBy { it.url }.filter { now - it.date < MAX_AGE }.sortedByDescending { it.date }.take(PER_FEED)
        }.distinctBy { it.url }
        val articles = Articles(now, Ranking.withWords(all), results.associate { it.feed.url to it.fetch })
        _articles.value = articles
        write("articles.json", articles)
    }

    /** Keeps the full texts that came with the feeds and, when asked, the first articles' own pages. */
    private suspend fun keepPages(results: List<Result>, options: FeedOptions) {
        val library = _library.value ?: return
        val articles = _articles.value ?: return
        val wanted = (articles.all + library.saved).associateBy { file(it.url).name }
        pages.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
        for (result in results) for (article in result.articles) {
            val content = result.contents[article.url] ?: continue
            if (!file(article.url).exists()) Reader.page(content, article.url, article.title)?.let { keep(article.url, it) }
        }
        if (!options.offline) return
        for (story in arrange(articles, library.feeds, options.byTaste, options.group).take(OFFLINE)) {
            story.article.image?.let {
                context.imageLoader.enqueue(ImageRequest.Builder(context).data(it).size(1080).memoryCachePolicy(CachePolicy.DISABLED).build())
            }
            page(story.article)
        }
    }

    // ---- Reading ----

    private fun file(url: String) = File(pages, MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(32) + ".json")

    private fun keep(url: String, page: Page) {
        pages.mkdirs()
        runCatching { store(file(url), json.encodeToString(page)) }.onFailure { Log.w("Escale", "Could not keep a page", it) }
    }

    /** An article to read, kept from before or fetched now. */
    suspend fun page(article: Article): Reading = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString<Page>(file(article.url).readText()) }.getOrNull()?.let { return@withContext Reading.Ready(it) }
        try {
            val download = web.get(article.url)
            val page = Reader.page(download.body ?: ByteArray(0), download.charset, download.url) ?: return@withContext Reading.NoArticle
            val titled = if (page.title.isEmpty()) page.copy(title = article.title) else page
            keep(article.url, titled)
            Reading.Ready(titled)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpError) {
            Reading.NoArticle
        } catch (e: IOException) {
            Reading.NoConnection
        } catch (e: Exception) {
            Log.w("Escale", "Could not read an article", e)
            Reading.NoArticle
        }
    }

    fun find(url: String): Article? =
        _articles.value?.all?.firstOrNull { it.url == url } ?: _library.value?.saved?.firstOrNull { it.url == url }

    fun rate(article: Article, rating: Float) = change { it.copy(learning = it.learning.rate(article, rating)) }

    /** Takes articles off the page for good, or puts them back. */
    fun setRemoved(articles: List<Article>, removed: Boolean) = change { library ->
        articles.map { it.url }.let { if (removed) library.remove(it) else library.bringBack(it) }
    }

    fun setSaved(article: Article, saved: Boolean) = change {
        val rest = it.saved.filterNot { other -> other.url == article.url }
        it.copy(saved = if (saved) listOf(article) + rest else rest)
    }

    /** Forgets the tastes, but not which articles were read. */
    fun forgetLearning() = change { it.copy(learning = Learning(ratings = it.learning.ratings)) }

    // ---- Feeds ----

    /** Finds the feed at [address], a feed or a web page that has one. Null when there is none. */
    suspend fun discover(address: String): Feed? = withContext(Dispatchers.IO) {
        val url = Subscriptions.withScheme(address.trim())
        val first = web.get(url)
        feed(first, url)?.let { return@withContext it }
        val named = FeedParser.discover(first.body ?: ByteArray(0), first.charset, first.url).take(3)
        val guesses = listOf("feed", "rss", "rss.xml", "atom.xml", "feed.xml", "index.xml").map { first.url.substringBefore('?').trimEnd('/') + "/" + it }
        for (candidate in named + guesses) {
            try {
                feed(web.get(candidate), candidate)?.let { return@withContext it }
            } catch (e: IOException) {
                continue
            }
        }
        null
    }

    private fun feed(download: Download, url: String): Feed? =
        FeedParser.parse(download.body ?: ByteArray(0), download.charset, url, System.currentTimeMillis())
            ?.let { Feed(url, it.title.ifEmpty { Subscriptions.nameFrom(url) }) }

    fun add(feeds: List<Feed>, saved: List<Article> = emptyList()) = change {
        it.copy(feeds = sorted((it.feeds + feeds).distinctBy { feed -> feed.url }), saved = (it.saved + saved).distinctBy { article -> article.url })
    }.also { scope.launch { refresh() } }

    /** Reads an OPML file or a Nunti backup and adds what it has. How many feeds were new, or null when it is neither. */
    suspend fun import(text: String): Int? = withContext(Dispatchers.IO) {
        val imported = Subscriptions.read(text, System.currentTimeMillis()) ?: return@withContext null
        val known = library.filterNotNull().first().feeds.map { it.url }.toSet()
        add(imported.feeds, imported.saved)
        imported.feeds.count { it.url !in known }
    }

    fun export(): String = Subscriptions.write(_library.value?.feeds.orEmpty())

    fun update(feed: Feed) = change { it.copy(feeds = sorted(it.feeds.map { other -> if (other.url == feed.url) feed else other })) }

    fun remove(feed: Feed) = change { it.copy(feeds = it.feeds.filterNot { other -> other.url == feed.url }) }

    private fun sorted(feeds: List<Feed>) = feeds.sortedBy { it.name.lowercase() }

    // ---- Files ----

    private fun change(change: (Library) -> Library) {
        // Before the library has been read there is nothing on screen to change it from.
        val before = _library.getAndUpdate { it?.let(change) }
        if (before != null) scope.launch { write("library.json", null) }
    }

    /** Writes [value], or the library as it is by then. */
    private suspend fun write(name: String, value: Articles?) = writing.withLock {
        val library = if (value == null) _library.value ?: return@withLock else null
        runCatching { store(File(folder, name), if (value != null) json.encodeToString(value) else json.encodeToString(library!!)) }.onFailure { Log.e("Escale", "Could not write $name", it) }
    }

    private fun store(file: File, text: String) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(text.toByteArray())
            atomic.finishWrite(stream)
        } catch (e: IOException) {
            atomic.failWrite(stream)
            throw e
        }
    }

    private inline fun <reified T> read(name: String): T? {
        val file = File(folder, name)
        return runCatching { json.decodeFromString<T>(AtomicFile(file).readFully().decodeToString()) }.onFailure {
            if (!file.exists()) return@onFailure
            Log.e("Escale", "Could not read $name", it)
            // The next change writes over it: keep what was there, unless a copy is kept already.
            runCatching { file.copyTo(File(folder, "$name.unread")) }
        }.getOrNull()
    }

    override suspend fun backup(toDir: File) {
        val library = library.filterNotNull().first()
        withContext(Dispatchers.IO) { File(toDir, BACKUP).writeText(json.encodeToString(library)) }
    }

    override suspend fun restore(fromDir: File) {
        library.filterNotNull().first()
        val file = File(fromDir, BACKUP)
        if (!file.exists()) return // from before the feed, or from Kvaesitso
        val restored = withContext(Dispatchers.IO) { runCatching { json.decodeFromString<Library>(file.readText()) } }.getOrNull() ?: return
        change { restored }
    }

    private companion object {
        const val WORK = "feed"
        const val BACKUP = "feed.0000"
        const val NOT_A_FEED = "RSS?"
        const val FRESH = 60 * 60_000L
        const val MAX_AGE = 14 * 24 * 60 * 60_000L
        const val PER_FEED = 30
        const val OFFLINE = 20
    }
}
