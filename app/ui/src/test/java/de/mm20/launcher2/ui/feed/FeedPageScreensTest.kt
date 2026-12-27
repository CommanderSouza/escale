// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.preferences.feed.FeedOptions
import de.mm20.launcher2.ui.ScreenTest
import local.escale.feed.core.Article
import local.escale.feed.core.Story
import org.junit.Test

/** The cards and what lies over them, with articles made up here. */
class FeedPageScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private val titles = listOf("New tram line opens on Monday", "Library stays open late in summer", "River path is ready for bikes", "Town choir looks for voices", "Old mill becomes a museum")
    private val articles = List(20) {
        Article(
            "https://example.org/$it", titles[it % titles.size], "A short text says what this made-up article is about, in one or two lines.",
            feed = "https://example.org/feed", source = "Example News", date = System.currentTimeMillis() - it * 3_600_000L,
        )
    }
    private val stories = articles.map { Story(it, articles.take(2)) }

    private fun draw(file: String, first: Int) = shoot("feed_$file") {
        val list = LazyListState(first, if (first > 0) 40 else 0)
        val insets = PaddingValues(top = 32.dp, bottom = 24.dp)
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 8.dp, end = 8.dp, top = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Header(listOf("Town", "Culture"), null, refreshing = false, onFilter = {}, onRefresh = {}) }
                items(stories) { StoryCard(it, FeedOptions(), emptyMap(), emptySet(), { _, _ -> }) { _, _ -> } }
            }
            ToTop(list, insets)
        }
    }

    @Test
    fun top() = draw("top", 0)

    @Test
    fun scrolled() = draw("scrolled", 6)
}
