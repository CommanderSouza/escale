// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.search

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.search.music.MusicRow
import local.escale.integrations.MusicItem
import local.escale.integrations.MusicItem.Kind
import org.junit.Test

class MusicResultsTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private val cover = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(0x5A, 0x8F, 0x9C)) }

    @Test
    fun results() = shoot("search_music") {
        Surface(Modifier.padding(8.dp), shape = MaterialTheme.shapes.medium) { Column {
            for ((item, picture) in listOf(
                MusicItem("phone/artist/1", Kind.Artist, "Marina Vale", "2 albums · 10 songs", "", true) to cover,
                MusicItem("phone/album/1", Kind.Album, "Low Tide", "Marina Vale · 2015", "", true) to cover,
                MusicItem("phone/playlist/1", Kind.Playlist, "Tides and other slow songs for a long drive home", "24 songs", "", false) to null,
                MusicItem("phone/song/1", Kind.Song, "Low Tide", "Marina Vale · Low Tide", "/a.flac", true) to cover,
                MusicItem("phone/song/2", Kind.Song, "Without a detail", "", "/b.flac", false) to null,
            )) MusicRow(item, picture, {}, {})
        } }
    }
}
