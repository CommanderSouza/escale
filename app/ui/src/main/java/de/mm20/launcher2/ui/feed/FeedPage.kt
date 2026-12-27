package de.mm20.launcher2.ui.feed

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.preferences.feed.FeedOptions
import de.mm20.launcher2.preferences.feed.FeedSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.LargeMessage
import de.mm20.launcher2.ui.component.LauncherCard
import de.mm20.launcher2.ui.locals.LocalSnackbarHostState
import de.mm20.launcher2.ui.settings.SettingsActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import local.escale.feed.FeedRepository
import local.escale.feed.core.Article
import local.escale.feed.core.Learning
import local.escale.feed.core.Story
import org.koin.compose.koinInject

/** The filter that shows the saved articles; any other is a tag, and null is everything. */
private const val SAVED = "\u0000saved"

@Composable
fun FeedPage(listState: LazyListState, insets: PaddingValues, modifier: Modifier = Modifier, onToTop: () -> Unit = {}) {
    val feeds: FeedRepository = koinInject()
    val settings: FeedSettings = koinInject()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val snackbar = LocalSnackbarHostState.current
    val removedText = stringResource(R.string.feed_removed)
    val undoText = stringResource(R.string.action_undo)

    val library by feeds.library.collectAsStateWithLifecycle()
    val stories by feeds.stories.collectAsStateWithLifecycle()
    val refreshing by feeds.refreshing.collectAsStateWithLifecycle()
    val options by settings.options.collectAsStateWithLifecycle(null)
    var filter by rememberSaveable { mutableStateOf<String?>(null) }

    LifecycleResumeEffect(Unit) {
        val refresh = scope.launch { feeds.refreshIfOld() }
        onPauseOrDispose { refresh.cancel() }
    }

    val known = library ?: return
    val shownOptions = options ?: return
    val tags = remember(known.feeds) { known.feeds.filter { it.enabled }.flatMap { it.tags }.distinct().sortedBy { it.lowercase() } }
    if (filter != null && filter != SAVED && filter !in tags) filter = null
    val saved = remember(known.saved) { known.saved.map { it.url }.toSet() }
    val shown = remember(stories, filter, known) {
        if (filter == SAVED) known.saved.map { Story(it) }
        else {
            val tagged = known.feeds.filter { filter == null || filter in it.tags }.map { it.url }.toSet()
            stories?.mapNotNull { story ->
                val left = story.all.filter { it.feed in tagged && known.learning.ratings[it.url] != Learning.DISLIKE && it.url !in known.removed }
                left.firstOrNull()?.let { Story(it, left.drop(1)) }
            }
        }
    }

    suspend fun refresh() {
        if (!feeds.refresh()) Toast.makeText(context, R.string.feed_offline, Toast.LENGTH_SHORT).show()
    }
    var pulled by remember { mutableStateOf(false) }
    PullToRefresh(pulled, onRefresh = {
        scope.launch {
            pulled = true
            try {
                refresh()
                // Drawn at least once as refreshing, or the indicator would not know to leave.
                delay(300)
            } finally {
                pulled = false
            }
        }
    }, insets, modifier) { LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding() + ToTopSpace),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (known.feeds.isEmpty() && known.saved.isEmpty()) item(key = "empty") {
            Message(R.drawable.news_48px, stringResource(R.string.feed_empty)) {
                Button(onClick = { openSettings(context, SettingsActivity.ROUTE_SUBSCRIPTIONS) }) { Text(stringResource(R.string.feed_add_feeds)) }
            }
        } else {
            item(key = "header") {
                // After a pull, its own indicator turns already.
                Header(tags, filter, refreshing && !pulled, onFilter = { filter = it }, onRefresh = { scope.launch { refresh() } })
            }
            if (shown != null && shown.isEmpty() && !refreshing) item(key = "nothing") {
                if (filter == SAVED) Message(R.drawable.news_48px, stringResource(R.string.feed_saved_none))
                else Message(R.drawable.news_48px, stringResource(R.string.feed_nothing_new))
            }
            items(shown.orEmpty(), key = { it.article.url }) { story ->
                val keep = filter == SAVED
                SwipeAway(stringResource(R.string.feed_remove), onAway = {
                    // Among the saved articles, it takes the article out of them.
                    if (keep) feeds.setSaved(story.article, false) else feeds.setRemoved(story.all, true)
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(removedText, undoText, duration = SnackbarDuration.Short)
                        if (result == SnackbarResult.ActionPerformed) {
                            if (keep) feeds.setSaved(story.article, true) else feeds.setRemoved(story.all, false)
                        }
                    }
                }, Modifier.widthIn(max = MaxWidth).animateItem()) {
                    StoryCard(story, shownOptions, known.learning.ratings, saved, feeds::rate, feeds::setSaved)
                }
            }
        }
    }
        ToTop(listState, insets, onToTop)
    }
}

/** Below the last article, so the button can be scrolled away from it. */
private val ToTopSpace = 64.dp

/**
 * Leads back to the first article, once that one is out of sight. It sits at the start of the page, as the actions of
 * the cards are at their end.
 */
@Composable
internal fun BoxScope.ToTop(listState: LazyListState, insets: PaddingValues, onClick: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    // The first item is the header.
    val away by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 1 } }
    AnimatedVisibility(
        away, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = insets.calculateBottomPadding() + 8.dp),
        enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(),
    ) {
        FloatingActionButton(
            onClick = {
                onClick()
                scope.launch { listState.animateScrollToItem(0) }
            },
            modifier = Modifier.size(48.dp),
            shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ) { Icon(painterResource(R.drawable.arrow_upward_24px), stringResource(R.string.feed_to_top)) }
    }
}

/** Pulling down at the top of [content] refreshes it. The indicator has the corners of the theme, as any button. */
@Composable
internal fun PullToRefresh(refreshing: Boolean, onRefresh: () -> Unit, insets: PaddingValues, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
        state = state,
        indicator = {
            PullToRefreshDefaults.IndicatorBox(
                state = state,
                isRefreshing = refreshing,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = insets.calculateTopPadding()),
                shape = MaterialTheme.shapes.medium,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                if (refreshing) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                else Icon(
                    painterResource(R.drawable.refresh_24px), contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.graphicsLayer {
                        alpha = state.distanceFraction.coerceIn(0f, 1f)
                        rotationZ = state.distanceFraction * 180f
                    },
                )
            }
        },
        content = content,
    )
}

private val MaxWidth = 640.dp

private fun openSettings(context: Context, route: String) {
    context.tryStartActivity(Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_ROUTE, route))
}

@Composable
private fun Message(@DrawableRes icon: Int, text: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        LargeMessage(icon = icon, text = text, color = MaterialTheme.colorScheme.onSurface)
        action()
    }
}

@Composable
internal fun Header(tags: List<String>, filter: String?, refreshing: Boolean, onFilter: (String?) -> Unit, onRefresh: () -> Unit) {
    val context = LocalContext.current
    LauncherCard(Modifier.widthIn(max = MaxWidth)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Filter(stringResource(R.string.feed_all), filter == null) { onFilter(null) }
                Filter(stringResource(R.string.feed_saved), filter == SAVED) { onFilter(if (filter == SAVED) null else SAVED) }
                for (tag in tags) Filter(tag, filter == tag) { onFilter(if (filter == tag) null else tag) }
            }
            if (refreshing) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 3.dp)
            else Action(R.drawable.refresh_24px, stringResource(R.string.feed_refresh), onRefresh)
            Action(R.drawable.settings_24px, stringResource(R.string.settings)) { openSettings(context, SettingsActivity.ROUTE_FEED) }
        }
    }
}

@Composable
private fun Filter(label: String, selected: Boolean, onClick: () -> Unit) =
    FilterChip(selected = selected, onClick = onClick, label = { Text(label, maxLines = 1) })

@Composable
private fun Action(@DrawableRes icon: Int, label: String, onClick: () -> Unit) =
    IconButton(onClick = onClick) { Icon(painterResource(icon), contentDescription = label) }

@Composable
internal fun StoryCard(
    story: Story, options: FeedOptions, ratings: Map<String, Float>, saved: Set<String>,
    onRate: (Article, Float) -> Unit, onSave: (Article, Boolean) -> Unit,
) {
    val context = LocalContext.current
    var open by rememberSaveable(story.article.url) { mutableStateOf(false) }
    fun read(article: Article) {
        onRate(article, Learning.READ)
        if (options.reader) context.tryStartActivity(ReaderActivity.intent(context, article.url)) else openInBrowser(context, article.url)
    }
    LauncherCard {
        Column {
            val article = story.article
            ArticleSummary(article, read = article.url in ratings) { read(article) }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f)) {
                    if (story.similar.isNotEmpty()) TextButton(onClick = { open = !open }) {
                        Text(pluralStringResource(R.plurals.feed_similar, story.similar.size, story.similar.size), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(painterResource(if (open) R.drawable.keyboard_arrow_up_24px else R.drawable.keyboard_arrow_down_24px), null)
                    }
                }
                Action(R.drawable.thumb_down_24px, stringResource(R.string.feed_dislike)) { onRate(article, Learning.DISLIKE) }
                val liked = ratings[article.url] == Learning.LIKE
                Action(if (liked) R.drawable.thumb_up_24px_filled else R.drawable.thumb_up_24px, stringResource(R.string.feed_like)) { onRate(article, Learning.LIKE) }
                SaveAction(article.url in saved) { onSave(article, it) }
                Action(R.drawable.share_24px, stringResource(R.string.menu_share)) { share(context, article) }
            }
            AnimatedVisibility(open) {
                Column(Modifier.padding(bottom = 8.dp)) {
                    for (other in story.similar) Column(
                        Modifier.fillMaxWidth().clickable { read(other) }.alpha(if (other.url in ratings) 0.6f else 1f).padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Origin(other)
                        Text(other.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SaveAction(saved: Boolean, onSave: (Boolean) -> Unit) =
    Action(if (saved) R.drawable.bookmark_24px_filled else R.drawable.bookmark_24px, stringResource(if (saved) R.string.feed_unsave else R.string.feed_save)) {
        onSave(!saved)
    }

@Composable
private fun ArticleSummary(article: Article, read: Boolean, onClick: () -> Unit) {
    // Read articles stay until the next fetch, so nothing moves under the finger.
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).alpha(if (read) 0.6f else 1f)) {
        var failed by remember(article.image) { mutableStateOf(false) }
        if (article.image != null && !failed) AsyncImage(
            model = article.image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onState = { if (it is AsyncImagePainter.State.Error) failed = true },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium),
        )
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Origin(article)
            Text(article.title, style = MaterialTheme.typography.titleMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (article.text.isNotEmpty()) Text(
                article.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun Origin(article: Article) = Text(
    "${article.source} · ${DateUtils.getRelativeTimeSpanString(article.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)}",
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

internal fun share(context: Context, article: Article) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, article.title).putExtra(Intent.EXTRA_TEXT, article.url)
    context.tryStartActivity(Intent.createChooser(send, null))
}

internal fun openInBrowser(context: Context, url: String) {
    val tab = CustomTabsIntent.Builder().build().intent.setData(url.toUri())
    if (!context.tryStartActivity(tab)) context.tryStartActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
}
