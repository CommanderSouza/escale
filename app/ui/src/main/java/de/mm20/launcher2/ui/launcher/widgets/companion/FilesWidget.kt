// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.companion

import android.content.pm.PackageManager
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.theme.transparency.transparency
import de.mm20.launcher2.ui.utils.formatFileSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.escale.integrations.Answer
import local.escale.integrations.CompanionApp
import local.escale.integrations.FilePlace
import local.escale.integrations.FilePlaces
import local.escale.integrations.Integrations
import local.escale.integrations.RecentFile
import org.koin.compose.koinInject

@Composable
internal fun FilesContent() {
    val integrations: Integrations = koinInject()
    val context = LocalContext.current
    val files by remember { integrations.recentFiles(4) }.collectAsStateWithLifecycle(null)
    val places by remember { integrations.filePlaces(12) }.collectAsStateWithLifecycle(null)
    Header(stringResource(R.string.widget_name_files)) {
        Action(R.drawable.search_24px, stringResource(R.string.files_search), integrations.searchFiles())
        OpenApp(CompanionApp.Files)
    }
    WhenReady(files, CompanionApp.Files) { recent ->
        (places as? Answer.Ready)?.value?.let { all ->
            PlacesRow(all, { context.tryStartActivity(integrations.openPhoneStorage()) }, { context.tryStartActivity(integrations.openPlace(it)) })
        }
        FilesTile(recent) { context.tryStartActivity(integrations.openFile(it)) }
    }
}

/** The phone's storage with what is free in it, and the places that are in Files. */
@Composable
internal fun PlacesRow(all: FilePlaces, onPhone: () -> Unit, onOpen: (FilePlace) -> Unit) = LazyRow(
    Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    item(key = "phone") {
        val free = stringResource(R.string.files_free, formatFileSize(LocalContext.current, all.free))
        Place(all.phone.ifEmpty { stringResource(R.string.files_phone) }, free, R.drawable.mobile_24px, null, onPhone)
    }
    items(all.places, key = { "place ${it.key}" }) { place ->
        val icon = when (place.kind) {
            FilePlace.Kind.Folder -> R.drawable.folder_24px
            FilePlace.Kind.Cloud -> R.drawable.cloud_24px
            FilePlace.Kind.Share -> R.drawable.lan_24px
            FilePlace.Kind.App -> R.drawable.deployed_code_24px
        }
        Place(place.title, place.detail, icon, place.owner) { onOpen(place) }
    }
}

@Composable
private fun Place(title: String, detail: String, @DrawableRes icon: Int, owner: String?, onClick: () -> Unit) =
    Surface(onClick, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = MaterialTheme.transparency.surface)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val picture = owner?.let { iconOf(it) }
            if (picture != null) Image(picture, null, Modifier.size(24.dp)) else Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.widthIn(max = 160.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

/** The icon of the app that keeps a place; null until it is read, or without one. */
@Composable
private fun iconOf(packageName: String): ImageBitmap? {
    val packages = LocalContext.current.packageManager
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            try {
                packages.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap()
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
    }
    return icon
}

/** What changed lately on the phone; a tap opens it. */
@Composable
internal fun FilesTile(files: List<RecentFile>, onOpen: (RecentFile) -> Unit) = Tile {
    if (files.isEmpty()) Hint(stringResource(R.string.files_none))
    for (file in files) Row(
        Modifier.fillMaxWidth().clickable { onOpen(file) }.padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Icon(painterResource(file.kind.icon), null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val time = DateUtils.getRelativeTimeSpanString(file.changed, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            Text(
                listOf(file.folder, time).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@get:DrawableRes
private val RecentFile.Kind.icon
    get() = when (this) {
        RecentFile.Kind.Picture -> R.drawable.photo_24px
        RecentFile.Kind.Video -> R.drawable.movie_24px
        RecentFile.Kind.Sound -> R.drawable.music_note_24px
        RecentFile.Kind.Pdf -> R.drawable.docs_24px
        RecentFile.Kind.Words, RecentFile.Kind.Text, RecentFile.Kind.Book -> R.drawable.article_24px
        RecentFile.Kind.Sheet -> R.drawable.table_24px
        RecentFile.Kind.Slides -> R.drawable.slideshow_24px
        RecentFile.Kind.Web -> R.drawable.language_24px
        RecentFile.Kind.Code -> R.drawable.code_24px
        RecentFile.Kind.Archive -> R.drawable.folder_zip_24px
        RecentFile.Kind.App -> R.drawable.android_24px
        RecentFile.Kind.Font, RecentFile.Kind.Other -> R.drawable.draft_24px
    }
