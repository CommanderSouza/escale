package de.mm20.launcher2.ui.launcher.scaffold.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import de.mm20.launcher2.ui.feed.FeedPage
import de.mm20.launcher2.ui.launcher.scaffold.LauncherScaffoldState

/** The page left of home, with the news. */
internal object FeedComponent : ScaffoldComponent() {
    private val listState = LazyListState()

    // An article opens over the launcher; coming back from it finds the list where it was.
    override val survivesPause = true

    override val isAtTop: State<Boolean?> = derivedStateOf { !listState.canScrollBackward }
    override val isAtBottom: State<Boolean?> = derivedStateOf { !listState.canScrollForward }

    @Composable
    override fun Component(modifier: Modifier, insets: PaddingValues, state: LauncherScaffoldState) {
        // The scaffold keeps every page composed, also those out of sight.
        if (state.currentComponent != this) return
        val scrollConnection = remember(state) {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    state.onComponentScroll(-consumed.y)
                    return Offset.Zero
                }
            }
        }
        // Only a finger's scrolling passes the connection, so the way to the top brings the search bar back itself.
        FeedPage(listState, insets, modifier.nestedScroll(scrollConnection), onToTop = { state.onComponentScroll(-Float.MAX_VALUE) })
    }

    override suspend fun onDismiss(state: LauncherScaffoldState) {
        super.onDismiss(state)
        listState.scrollToItem(0)
    }
}
