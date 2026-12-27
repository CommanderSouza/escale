// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.feed

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.TouchTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PullToRefreshTest : TouchTest() {
    private var refreshes = 0
    /** What the launcher around the page gets to see, which closes pages with it. */
    private var pulledOutside = 0f
    private val list = LazyListState()

    private fun show(articles: Int) = screen.setContent {
        val launcher = object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                pulledOutside += available.y
                return available
            }
        }
        PullToRefresh(refreshing = false, onRefresh = { refreshes++ }, PaddingValues(), Modifier.nestedScroll(launcher)) {
            LazyColumn(Modifier.fillMaxSize().testTag("list"), list) { items(articles) { Text("Article $it", Modifier.height(80.dp)) } }
        }
    }

    @Test
    fun `pulling down at the top refreshes once and does not move the page`() {
        show(30)
        screen.onNodeWithTag("list").performTouchInput { swipeDown() }
        screen.waitForIdle()
        assertEquals(1, refreshes)
        assertEquals(0f, pulledOutside)
    }

    @Test
    fun `it also works when all articles fit on the screen`() {
        show(1)
        screen.onNodeWithTag("list").performTouchInput { swipeDown() }
        screen.waitForIdle()
        assertEquals(1, refreshes)
    }

    @Test
    fun `scrolling back up in the middle of the list does not refresh`() {
        show(60)
        repeat(2) { screen.onNodeWithTag("list").performTouchInput { swipeUp() } }
        screen.waitForIdle()
        screen.onNodeWithTag("list").performTouchInput { swipeDown(startY = centerY, endY = centerY + 200f) }
        screen.waitForIdle()
        assertEquals(0, refreshes)
    }

    @Test
    fun `a short pull does nothing`() {
        show(30)
        screen.onNodeWithTag("list").performTouchInput { swipeDown(startY = 100f, endY = 160f, durationMillis = 1000) }
        screen.waitForIdle()
        assertEquals(0, refreshes)
    }
}
