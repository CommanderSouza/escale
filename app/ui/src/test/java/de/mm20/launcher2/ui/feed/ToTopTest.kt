// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.feed

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.TouchTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ToTopTest : TouchTest() {
    private val list = LazyListState()
    private var taps = 0
    private val button get() = screen.onNodeWithContentDescription("Back to the top")

    private fun show() = screen.setContent {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list) { items(60) { Text("Article $it", Modifier.height(200.dp)) } }
            ToTop(list, PaddingValues(bottom = 48.dp)) { taps++ }
        }
    }

    private fun scrollTo(item: Int) {
        screen.runOnIdle { runBlocking { list.scrollToItem(item) } }
        screen.waitForIdle()
    }

    @Test
    fun `it is not there at the top nor on the first article`() {
        show()
        button.assertDoesNotExist()
        scrollTo(1)
        button.assertDoesNotExist()
    }

    @Test
    fun `it leads back to the top and goes away`() {
        show()
        scrollTo(40)
        button.assertHasClickAction().performClick()
        screen.waitForIdle()
        assertEquals(0 to 0, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
        assertEquals(1, taps)
        button.assertDoesNotExist()
    }

    @Test
    fun `it stays above the navigation bar`() {
        show()
        scrollTo(5)
        val bottom = screen.onRoot().getUnclippedBoundsInRoot().bottom
        assertEquals(56f, (bottom - button.getUnclippedBoundsInRoot().bottom).value, 0.5f)
    }
}
