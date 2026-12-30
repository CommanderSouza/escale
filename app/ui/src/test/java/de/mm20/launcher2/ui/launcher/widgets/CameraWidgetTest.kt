// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.widgets.companion.CameraActions
import de.mm20.launcher2.ui.launcher.widgets.companion.CameraTiles
import de.mm20.launcher2.ui.launcher.widgets.companion.Header
import local.escale.integrations.CameraShot
import org.junit.Test
import java.io.ByteArrayOutputStream

class CameraWidgetTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private fun picture(from: Long, to: Long): ByteArray = ByteArrayOutputStream().also { out ->
        val bitmap = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 120f, 90f, from.toInt(), to.toInt(), Shader.TileMode.CLAMP) })
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
    }.toByteArray()

    @Composable
    private fun Widget(shots: List<CameraShot>) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(8.dp)) {
            Header("Camera") { CameraActions {} }
            CameraTiles(shots) {}
        }
    }

    @Test
    fun shots() = shoot("widget_camera") {
        val time = System.currentTimeMillis()
        Widget(listOf(
            CameraShot("content://3", "", false, time, picture(0xFF7FB2D9, 0xFF2E6B4A)), CameraShot("content://2", "", true, time, picture(0xFFE8A06A, 0xFF5B3A66)), CameraShot("content://1", "", false, time, picture(0xFFEBD9A8, 0xFF8A5A3C)),
        ))
    }

    @Test
    fun none() = shoot("widget_camera_none") { Widget(emptyList()) }
}
