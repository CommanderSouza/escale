// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.feed

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import de.mm20.launcher2.ui.ScreenTest
import org.junit.Test

class FeedScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    @Test
    fun refreshing() = shoot("feed_refreshing") {
        PullToRefresh(refreshing = true, onRefresh = {}, PaddingValues()) {
            LazyColumn(Modifier.fillMaxSize()) { items(30) { Text("Article $it") } }
        }
    }
}
