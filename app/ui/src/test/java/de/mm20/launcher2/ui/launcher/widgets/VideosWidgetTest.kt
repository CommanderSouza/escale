// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.search.videos.VideoTile
import local.escale.integrations.Video
import org.junit.Test

class VideosWidgetTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private fun frame(above: Int, below: Int): Bitmap = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, 270f, above, below, Shader.TileMode.CLAMP) })
    }

    @Test
    fun videos() = shoot("widget_videos") {
        Column(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoTile(Video("a", "The Quiet Orchard (2024)", "Movies", 3_120_000, 7_080_000, false), frame(0xFF24324F.toInt(), 0xFFE79A6B.toInt()), Modifier.width(176.dp)) {}
                VideoTile(Video("b", "Harbour Lights S01E04 with a long name", "Harbour Lights", 0, 2_640_000, true), null, Modifier.width(176.dp)) {}
            }
            VideoTile(Video("c", "Lake", "Nextcloud", 0, 0, false), frame(0xFF2F6DA8.toInt(), 0xFFCBE3F2.toInt()), Modifier.width(144.dp)) {}
        }
    }
}
