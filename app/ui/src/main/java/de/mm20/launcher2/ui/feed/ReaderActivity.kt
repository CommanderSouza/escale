package de.mm20.launcher2.ui.feed

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideCompositionLocals
import de.mm20.launcher2.ui.component.LargeMessage
import de.mm20.launcher2.ui.locals.LocalDarkTheme
import de.mm20.launcher2.ui.theme.LauncherTheme
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import local.escale.feed.FeedRepository
import local.escale.feed.Reading
import local.escale.feed.core.Article
import local.escale.feed.core.Block
import local.escale.feed.core.Rich
import local.escale.feed.core.Span
import org.koin.android.ext.android.inject

/** One article, without the page around it. */
class ReaderActivity : BaseActivity() {
    private val feeds: FeedRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        setContent {
            // Looked up once: the article stays open when a fetch drops it from the list.
            val article by produceState<Article?>(null) {
                feeds.articles.filterNotNull().first()
                feeds.library.filterNotNull().first()
                value = feeds.find(url) ?: return@produceState finish()
            }
            ProvideCompositionLocals {
                LauncherTheme {
                    val dark = LocalDarkTheme.current
                    SideEffect {
                        WindowInsetsControllerCompat(window, window.decorView).run {
                            isAppearanceLightStatusBars = !dark
                            isAppearanceLightNavigationBars = !dark
                        }
                    }
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                        article?.let { Reader(it, feeds, ::finish) }
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_URL = "url"
        fun intent(context: Context, url: String): Intent = Intent(context, ReaderActivity::class.java).putExtra(EXTRA_URL, url)
    }
}

@Composable
private fun Reader(article: Article, feeds: FeedRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val library by feeds.library.collectAsStateWithLifecycle()
    val reading by produceState<Reading?>(null, article.url) { value = feeds.page(article) }
    val bar = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.arrow_back_24px), stringResource(R.string.menu_back)) } },
                actions = {
                    SaveAction(library?.saved?.any { it.url == article.url } == true) { feeds.setSaved(article, it) }
                    IconButton(onClick = { share(context, article) }) { Icon(painterResource(R.drawable.share_24px), stringResource(R.string.menu_share)) }
                    IconButton(onClick = { openInBrowser(context, article.url) }) {
                        Icon(painterResource(R.drawable.open_in_browser_24px), stringResource(R.string.reader_open_page))
                    }
                },
                scrollBehavior = bar,
            )
        },
    ) { insets ->
        SelectionContainer {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = insets.calculateTopPadding() + 8.dp, bottom = insets.calculateBottomPadding() + 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val page = (reading as? Reading.Ready)?.page
                item {
                    Column(Wide, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Origin(article)
                        Text(article.title, style = MaterialTheme.typography.headlineMedium)
                        if (!page?.byline.isNullOrEmpty()) {
                            Text(page!!.byline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                when (val state = reading) {
                    null -> item { CircularProgressIndicator(Modifier.padding(48.dp)) }
                    is Reading.Ready -> {
                        // The page's own first picture is usually the same one, in another size.
                        if (article.image != null && state.page.blocks.take(3).none { it is Block.Image }) item { Picture(article.image!!, "") }
                        items(state.page.blocks) { BlockView(it) }
                    }
                    else -> {
                        article.image?.let { item { Picture(it, "") } }
                        if (article.text.isNotEmpty()) item { Text(article.text, Wide, style = Body) }
                        item {
                            Column(Wide.padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                                LargeMessage(
                                    icon = R.drawable.news_48px,
                                    text = stringResource(if (state is Reading.NoConnection) R.string.reader_no_connection else R.string.reader_no_article),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(onClick = { openInBrowser(context, article.url) }) { Text(stringResource(R.string.reader_open_page)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val Wide = Modifier.widthIn(max = 640.dp).fillMaxWidth()
private val Body @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 27.sp)

@Composable
private fun BlockView(block: Block) {
    val colors = MaterialTheme.colorScheme
    when (block) {
        is Block.Heading -> RichText(block.text, MaterialTheme.typography.titleLarge, Wide.padding(top = 8.dp))
        is Block.Paragraph -> RichText(block.text, Body, Wide)
        is Block.Item -> Row(Wide.padding(start = (block.depth * 16).dp)) {
            Text(block.marker, Modifier.width(28.dp), style = Body, color = colors.primary)
            RichText(block.text, Body, Modifier.weight(1f))
        }
        is Block.Quote -> Row(Wide.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().clip(MaterialTheme.shapes.extraSmall).background(colors.primary))
            RichText(block.text, Body, Modifier.padding(start = 16.dp), colors.onSurfaceVariant)
        }
        is Block.Code -> Box(Wide.clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerHigh).horizontalScroll(rememberScrollState())) {
            Text(block.text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, softWrap = false)
        }
        is Block.Image -> Picture(block.url, block.caption)
    }
}

@Composable
private fun Picture(url: String, caption: String) = Column(Wide, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    AsyncImage(url, contentDescription = caption, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium))
    if (caption.isNotEmpty()) Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RichText(rich: Rich, style: TextStyle, modifier: Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    val link = MaterialTheme.colorScheme.primary
    val code = MaterialTheme.colorScheme.surfaceContainerHigh
    Text(remember(rich, link, code) { rich.styled(link, code) }, modifier, style = style, color = color)
}

private fun Rich.styled(link: Color, code: Color): AnnotatedString = buildAnnotatedString {
    append(text)
    for (span in spans) when (span.style) {
        Span.Style.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), span.start, span.end)
        Span.Style.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), span.start, span.end)
        Span.Style.Code -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = code), span.start, span.end)
        Span.Style.Link -> addLink(
            LinkAnnotation.Url(span.link, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline))), span.start, span.end,
        )
    }
}
