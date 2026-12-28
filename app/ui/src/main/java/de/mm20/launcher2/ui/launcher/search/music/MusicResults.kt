package de.mm20.launcher2.ui.launcher.search.music

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import local.escale.integrations.Integrations
import local.escale.integrations.MusicItem
import org.koin.compose.koinInject

/** Artists, albums, playlists and songs in Music. A tap opens them there, or plays the song. */
fun LazyListScope.MusicResults(items: List<MusicItem>, reverse: Boolean) {
    itemsIndexed(items, key = { _, item -> "music-${item.id}" }, contentType = { _, _ -> "music" }) { i, item ->
        ListItemSurface(isFirst = i == 0, isLast = i == items.lastIndex, reverse = reverse) {
            val context = LocalContext.current
            val integrations: Integrations = koinInject()
            var cover by remember(item.id) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(item.id) { cover = integrations.cover(item, COVER) }
            MusicRow(item, cover, { context.tryStartActivity(integrations.openMusic(item)) }, { context.tryStartActivity(integrations.playMusic(item)) })
        }
    }
}

/** A song needs no play button, as a tap plays it already. */
@Composable
fun MusicRow(item: MusicItem, cover: Bitmap?, onOpen: () -> Unit, onPlay: () -> Unit) {
    val artist = item.kind == MusicItem.Kind.Artist
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(if (artist) CircleShape else MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) Image(cover.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(painterResource(if (artist) R.drawable.person_24px else R.drawable.music_note_24px), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.detail.isNotEmpty()) Text(
                item.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.kind != MusicItem.Kind.Song) IconButton(onClick = onPlay) {
            Icon(painterResource(R.drawable.play_arrow_24px), stringResource(R.string.music_play_all, item.title), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** One size for all, so a cover is made and kept once. */
private const val COVER = 192
