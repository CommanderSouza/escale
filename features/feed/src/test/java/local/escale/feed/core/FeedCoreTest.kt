package local.escale.feed.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import local.escale.feed.Library
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FeedCoreTest {
    private val now = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private fun parse(xml: String, charset: String? = null) = FeedParser.parse(xml.toByteArray(), charset, "https://news.test/feed.xml", now)

    @Test fun readsRss() {
        val feed = parse("""<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/" xmlns:content="http://purl.org/rss/1.0/modules/content/"><channel>
            <title>Harbour News</title><link>https://news.test/</link><image><url>https://news.test/logo.png</url><title>x</title></image>
            <item><title><![CDATA[Ferry &amp; tide]]></title><link>https://news.test/a?id=3&amp;utm_source=rss#top</link>
              <description>&lt;p&gt;The &lt;b&gt;ferry&lt;/b&gt; is late.&lt;/p&gt;&lt;img src="/pixel.gif" width="1" height="1"&gt;</description>
              <pubDate>Mon, 21 Dec 2026 10:30:00 -0300</pubDate><enclosure url="https://news.test/f.jpg" type="image/jpeg"/></item>
            <item><title>No link</title></item>
            <item><title>Guid only</title><guid>https://news.test/b</guid><content:encoded><![CDATA[<p>Text</p><img src="https://news.test/in.png">]]></content:encoded></item>
            </channel></rss>""")!!
        assertEquals("Harbour News", feed.title)
        assertEquals(listOf("https://news.test/a?id=3", "https://news.test/b"), feed.articles.map { it.url })
        val first = feed.articles[0]
        assertEquals("Ferry & tide", first.title)
        assertEquals("The ferry is late.", first.text)
        assertEquals("https://news.test/f.jpg", first.image)
        assertEquals(ms("2026-12-21T13:30:00Z"), first.date)
        assertEquals("https://news.test/in.png", feed.articles[1].image)
        assertEquals(now, feed.articles[1].date)
    }

    @Test fun readsAtomAndVideos() {
        val feed = parse("""<feed xmlns="http://www.w3.org/2005/Atom" xmlns:media="http://search.yahoo.com/mrss/"><title type="html">Blog</title>
            <entry><title type="html">A &amp;lt;b&amp;gt; tag</title><link rel="self" href="https://news.test/self"/><link rel="alternate" href="/post"/>
              <updated>2026-12-20T08:00:00Z</updated><content type="xhtml"><div xmlns="http://www.w3.org/1999/xhtml"><p>Hello <i>there</i></p></div></content></entry>
            <entry><title>Video</title><link href="https://news.test/v"/><published>2026-12-19T08:00:00+01:00</published>
              <media:group><media:thumbnail url="https://news.test/t.jpg"/><media:description>About it</media:description></media:group></entry></feed>""")!!
        assertEquals("https://news.test/post", feed.articles[0].url)
        assertEquals("A <b> tag", feed.articles[0].title)
        assertEquals("Hello there", feed.articles[0].text)
        assertEquals("About it", feed.articles[1].text)
        assertEquals("https://news.test/t.jpg", feed.articles[1].image)
        assertEquals(ms("2026-12-19T07:00:00Z"), feed.articles[1].date)
    }

    @Test fun readsRss1AndOtherCharsets() {
        val xml = """<?xml version="1.0" encoding="ISO-8859-1"?><rdf:RDF xmlns:rdf="r" xmlns:dc="d"><channel><title>Não</title></channel>
            <item><title>Maré</title><link>https://news.test/1</link><dc:date>2026-12-18</dc:date></item></rdf:RDF>"""
        val feed = FeedParser.parse(xml.toByteArray(Charsets.ISO_8859_1), null, "https://news.test/", now)!!
        assertEquals("Não", feed.title)
        assertEquals("Maré", feed.articles.single().title)
        assertEquals(ms("2026-12-18T00:00:00Z"), feed.articles.single().date)
    }

    @Test fun aWebPageIsNoFeedButNamesItsOwn() {
        val html = "<html><head><link rel=alternate type='application/rss+xml' href='/rss'></head><body>Hi</body></html>".toByteArray()
        assertNull(FeedParser.parse(html, null, "https://news.test/", now))
        assertEquals(listOf("https://news.test/rss"), FeedParser.discover(html, null, "https://news.test/"))
    }

    @Test fun readsDates() {
        assertEquals(ms("2026-01-02T03:04:05Z"), FeedParser.date("Fri, 02 Jan 2026 03:04:05 GMT"))
        assertEquals(ms("2026-01-02T08:04:00Z"), FeedParser.date("2 January 26 03:04 EST"))
        assertNull(FeedParser.date("soon"))
    }

    @Test fun opmlComesBackTheSame() {
        val feeds = listOf(Feed("https://a.test/rss?x=1&y=2", "A & B", tags = listOf("Tech", "Linux")), Feed("https://b.test/", "B"))
        assertEquals(feeds, Subscriptions.read(Subscriptions.write(feeds), now)!!.feeds)
    }

    @Test fun readsFoldersAndNunti() {
        val opml = Subscriptions.read("""<opml version="1.0"><body><outline text="News"><outline text="A" xmlUrl="a.test/rss" type="rss"/></outline></body></opml>""", now)!!
        assertEquals(listOf(Feed("https://a.test/rss", "A", tags = listOf("News"))), opml.feeds)
        val nunti = Subscriptions.read("""{"Version":"4.0","UserSettings":{"FeedList":[{"name":"A","url":"https://a.test","noImages":true,"tags":[{"name":"T"}],
            "rules":[{"isRegex":true,"value":"^Ad"}],"failedAttempts":0,"maxArticles":null}]},"Saved":[{"title":"S","url":"https://a.test/s","date":"2026-12-01T00:00:00.000Z","keywords":{}}]}""", now)!!
        assertEquals(listOf(Feed("https://a.test", "A", images = false, tags = listOf("T"), hide = listOf("/^Ad/"))), nunti.feeds)
        assertEquals(ms("2026-12-01T00:00:00Z"), nunti.saved.single().date)
        assertNull(Subscriptions.read("hello", now))
    }

    private fun article(n: Int, title: String, text: String = "", age: Int = 0) = Article("https://a.test/$n", title, text, feed = "f${n % 3}", date = now - age * 3_600_000L)

    @Test fun hidesArticles() {
        val feed = Feed("u", "n", hide = listOf("sponsored", "/^Ad:/"))
        assertTrue(feed.hides(article(1, "A Sponsored post")))
        assertTrue(feed.hides(article(1, "ad: buy")))
        assertFalse(feed.hides(article(1, "Bad: news")))
    }

    @Test fun learnsWhatIsLiked() {
        val topics = listOf("kernel scheduler patches merged", "football cup final goals", "garden tomatoes and basil")
        val articles = Ranking.withWords(List(90) { article(it, "${topics[it % 3]} $it", age = it) }.map { it.copy(feed = "f") })
        var learning = Learning()
        assertFalse(learning.ready)
        for (i in 0 until 60) learning = learning.rate(articles[i], if (i % 3 == 0) Learning.LIKE else Learning.DISLIKE)
        assertTrue(learning.ready)
        val left = articles.drop(60).map { Story(it) }
        val best = Ranking.byTaste(left, learning, now, 1).take(5)
        assertTrue(best.all { "kernel" in it.article.title })
        assertEquals(Ranking.byTaste(left, learning, now, 1), Ranking.byTaste(left, learning, now, 1))
        assertEquals(left.map { it.article }.sortedByDescending { it.date }, Ranking.byTaste(left, Learning(), now, 1).map { it.article })
    }

    @Test fun aNewRatingReplacesTheOld() {
        val a = Ranking.withWords(listOf(article(1, "kernel patches"))).single()
        val read = Learning().rate(a, Learning.READ)
        assertEquals(read, read.rate(a, Learning.READ))
        assertTrue(read.rate(a, Learning.LIKE).score(a) > read.score(a))
        assertEquals(read.rate(a, Learning.LIKE), read.rate(a, Learning.LIKE).rate(a, Learning.READ))
        assertTrue(read.rate(a, Learning.DISLIKE).score(a) < 0)
        assertEquals(1, read.rate(a, Learning.LIKE).current.likes)
    }

    @Test fun removedArticlesStayAway() {
        val urls = (0 until 5100).map { "https://a.test/$it" }
        val library = urls.fold(Library()) { library, url -> library.remove(listOf(url)) }
        assertEquals(urls.drop(100).toSet(), library.removed)
        assertEquals(Learning(), library.learning)
        assertTrue(urls.last() !in library.bringBack(listOf(urls.last())).removed)
        // It is kept on the disk, and a file from before it still reads.
        assertEquals(library, Json.decodeFromString<Library>(Json.encodeToString(library)))
        assertEquals(emptySet<String>(), Json.decodeFromString<Library>("""{"feeds":[]}""").removed)
    }

    @Test fun oldInterestsFade() {
        val articles = Ranking.withWords(List(300) { article(it, "word$it other$it") })
        var learning = Learning()
        for (a in articles) learning = learning.rate(a, Learning.LIKE)
        assertEquals(0f, learning.score(articles.first()))
        assertTrue(learning.score(articles.last()) > 0f)
    }

    @Test fun groupsTheSameStory() {
        val articles = Ranking.withWords(listOf(
            article(1, "Ferry to Lisbon delayed by storm", "The storm stopped the Lisbon ferry", 1),
            article(2, "Storm delays Lisbon ferry", "Lisbon ferry stopped by storm", 2),
            article(3, "New kernel released", "Linux gains a scheduler", 3),
        ))
        val stories = Ranking.stories(articles)
        assertEquals(listOf(2, 1), stories.map { it.all.size })
        assertEquals("https://a.test/1", stories[0].article.url)
    }

    @Test fun readerFindsTheArticle() {
        val paragraph = "The ferry left the harbour, late as ever, and the gulls followed it out past the breakwater, over the bar and on to the open sea. "
        val html = """<html><head><title>Ferry | News</title></head><body><nav><a href="/">Home</a><a href="/x">More</a></nav><div class="sidebar"><p>Subscribe now</p></div>
            <article><h1>Ferry</h1>${"<p>$paragraph <b>Bold</b> and <a href=\"/link\">a link</a>.</p>".repeat(6)}<h2>Later</h2><figure><img src="/p.jpg"><figcaption>The boat</figcaption></figure>
            <ul><li>One</li><li>Two</li></ul><p>$paragraph</p></article><footer>Copyright</footer><script>alert(1)</script></body></html>"""
        val page = Reader.page(html.toByteArray(), "utf-8", "https://news.test/a")
        assertNotNull(page)
        val text = page!!.blocks.filterIsInstance<Block.Paragraph>()
        assertEquals(7, text.size)
        val rich = text[0].text
        assertEquals(listOf("Bold", "a link"), rich.spans.map { rich.text.substring(it.start, it.end) })
        assertEquals("https://news.test/link", rich.spans[1].link)
        assertTrue(Block.Image("https://news.test/p.jpg", "The boat") in page.blocks)
        assertEquals(listOf("One", "Two"), page.blocks.filterIsInstance<Block.Item>().map { it.text.text })
        assertFalse(page.blocks.toString().contains("Subscribe"))
        assertFalse(page.blocks.toString().contains("alert"))
    }

    @Test fun readerReadsBlocks() {
        val page = Reader.page("<div>Loose text ${"x".repeat(200)}<br>next<p>One <em>two</em></p><blockquote><p>Said</p></blockquote><pre>a\n  b</pre><ol start=3><li>c<ul><li>d</li></ul></li></ol></div>", "https://n.test/", "T")!!
        assertEquals("Loose text ${"x".repeat(200)}\nnext", (page.blocks[0] as Block.Paragraph).text.text)
        assertEquals(Block.Paragraph(Rich("One two", listOf(Span(4, 7, Span.Style.Italic)))), page.blocks[1])
        assertEquals(Block.Quote(Rich("Said")), page.blocks[2])
        assertEquals(Block.Code("a\n  b"), page.blocks[3])
        assertEquals(listOf(Block.Item(Rich("c"), "3.", 0), Block.Item(Rich("d"), "•", 1)), page.blocks.drop(4))
        assertNull(Reader.page("<p>Short</p>", "https://n.test/", "T"))
    }
}
