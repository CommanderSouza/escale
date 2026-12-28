// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.search.videos

import android.graphics.Bitmap
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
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
import local.escale.integrations.Video
import org.koin.compose.koinInject

/** A row of videos found in Video. A tap plays one there. */
fun LazyListScope.VideoResults(videos: List<Video>, reverse: Boolean) {
    if (videos.isNotEmpty()) item(key = "videos", contentType = "videos") {
        ListItemSurface(isFirst = true, isLast = true, reverse = reverse) {
            LazyRow(contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(videos, key = { it.id }) { VideoTile(it, Modifier.width(144.dp)) }
            }
        }
    }
}

/** A video with its name and how much is left, which plays in Video. */
@Composable
fun VideoTile(video: Video, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    var picture by remember(video.id, video.position) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(video.id, video.position) { picture = integrations.thumbnail(video, THUMBNAIL) }
    VideoTile(video, picture, modifier) { context.tryStartActivity(integrations.openVideo(video)) }
}

@Composable
internal fun VideoTile(video: Video, picture: Bitmap?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            if (picture == null) Icon(painterResource(R.drawable.movie_24px), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            else Image(picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (video.position > 0 && video.duration > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.5f))) {
                Box(Modifier.fillMaxWidth((video.position.toFloat() / video.duration).coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            }
        }
        Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
            Text(video.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line(video), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun line(video: Video): String {
    fun clock(ms: Long) = DateUtils.formatElapsedTime(ms.coerceAtLeast(0) / 1000)
    return when {
        video.position > 0 && video.duration > 0 -> stringResource(R.string.videos_left, clock(video.duration - video.position))
        video.next && video.duration > 0 -> stringResource(R.string.videos_next) + " · " + clock(video.duration)
        video.next -> stringResource(R.string.videos_next)
        video.duration > 0 -> clock(video.duration)
        else -> video.folder
    }
}

/** One size for all, so a picture is made and kept once. */
private const val THUMBNAIL = 480
