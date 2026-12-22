package de.mm20.launcher2.preferences.feed

import de.mm20.launcher2.preferences.GestureAction
import de.mm20.launcher2.preferences.LauncherDataStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What the feed page and its updates do. The subscriptions themselves are in `features/feed`. */
@Serializable
data class FeedOptions(
    /** The best first, by what was read and liked; otherwise the newest first. */
    val byTaste: Boolean = true,
    /** Articles that tell the same story share a card. */
    val group: Boolean = true,
    /** Articles open in the reader; otherwise in the browser. */
    val reader: Boolean = true,
    /** New articles are fetched every few hours, also when the page is not open. */
    val background: Boolean = true,
    /** The first articles' pages are kept, to read without a connection. */
    val offline: Boolean = false,
    /** Nothing is fetched on its own over mobile data. */
    val unmeteredOnly: Boolean = false,
    /** The cards above the articles. */
    val cards: Set<FeedCard> = emptySet(),
)

@Serializable
enum class FeedCard {
    @SerialName("calendar") Calendar,
    @SerialName("month") Month,
    @SerialName("sync") Sync,
}

class FeedSettings internal constructor(
    private val launcherDataStore: LauncherDataStore,
) {
    /** Whether a swipe to the right opens the feed. */
    val enabled
        get() = launcherDataStore.data.map { it.gesturesSwipeRight is GestureAction.Feed }.distinctUntilChanged()

    fun setEnabled(enabled: Boolean) {
        launcherDataStore.update {
            it.copy(gesturesSwipeRight = if (enabled) GestureAction.Feed else GestureAction.NoAction)
        }
    }

    val options
        get() = launcherDataStore.data.map { it.feed }.distinctUntilChanged()

    fun update(change: (FeedOptions) -> FeedOptions) {
        launcherDataStore.update { it.copy(feed = change(it.feed)) }
    }
}
