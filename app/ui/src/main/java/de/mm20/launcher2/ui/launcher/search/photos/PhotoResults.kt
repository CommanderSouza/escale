package de.mm20.launcher2.ui.launcher.search.photos

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import local.escale.integrations.Album
import local.escale.integrations.Integrations
import local.escale.integrations.Photo
import org.koin.compose.koinInject

/** Folders, then a row of photos, found in Gallery. A tap opens them there. */
fun LazyListScope.PhotoResults(photos: List<Photo>, albums: List<Album>, reverse: Boolean) {
    itemsIndexed(albums, key = { _, album -> "album-${album.path}" }, contentType = { _, _ -> "album" }) { i, album ->
        ListItemSurface(isFirst = i == 0, isLast = i == albums.lastIndex && photos.isEmpty(), reverse = reverse) { AlbumRow(album) }
    }
    if (photos.isNotEmpty()) item(key = "photos", contentType = "photos") {
        ListItemSurface(isFirst = albums.isEmpty(), isLast = true, reverse = reverse) {
            LazyRow(contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(photos, key = { it.id }) { PhotoTile(it, Modifier.size(88.dp)) }
            }
        }
    }
}

@Composable
private fun AlbumRow(album: Album) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { context.tryStartActivity(integrations.openAlbum(album)) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Thumbnail(album.cover, video = false, description = null, Modifier.size(48.dp).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f)) {
            Text(album.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.photo_count, album.count, album.count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A photo or video, which opens in Gallery. */
@Composable
fun PhotoTile(photo: Photo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    Thumbnail(
        photo.id, photo.video, photo.name,
        modifier.clip(MaterialTheme.shapes.small).clickable { context.tryStartActivity(integrations.openPhoto(photo)) },
    )
}

@Composable
private fun Thumbnail(id: String, video: Boolean, description: String?, modifier: Modifier) {
    val integrations: Integrations = koinInject()
    var picture by remember(id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(id) { picture = integrations.thumbnail(id, THUMBNAIL) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        val shown = picture
        if (shown == null) Icon(painterResource(R.drawable.photo_24px), description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else Image(shown.asImageBitmap(), description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (video) Icon(
            painterResource(R.drawable.play_arrow_24px), contentDescription = null,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp)
                .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.extraSmall)
                .size(20.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** One size for all, so a picture is made and kept once. */
private const val THUMBNAIL = 320
