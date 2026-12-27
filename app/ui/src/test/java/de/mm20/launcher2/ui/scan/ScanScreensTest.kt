// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import de.mm20.launcher2.ui.ScreenTest
import local.escale.scan.Code
import local.escale.scan.Kind
import local.escale.scan.Scanned
import org.junit.Test

class ScanScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private fun code(text: String) = Code(text, "QRCode")

    @Test
    fun camera() = shoot("scan_camera") {
        Box(Modifier.fillMaxSize().background(Color.DarkGray)) { CameraControls(onBack = {}, onImage = {}, torch = false, onTorch = {}, onHistory = {}, onMake = {}) }
    }

    @Test
    fun history() = shoot("scan_history") {
        HistoryPage(
            listOf("https://codeberg.org/", "WIFI:S:Casa;T:WPA;P:secret;;", "tel:+5535999990000", "Just a text").mapIndexed { i, text -> Scanned(code(text), 1_700_000_000_000 - i * 86_400_000L) },
            {}, {}, {}, {},
        )
    }

    @Test
    fun historyEmpty() = shoot("scan_history_empty") { HistoryPage(emptyList(), {}, {}, {}, {}) }

    @Test
    fun result() = shoot("scan_result") { ResultPage(code("http://192.168.1.1/admin"), {}, {}) }

    @Test
    fun make() = shoot("scan_make") { MakePage(Page.Make("https://codeberg.org/", Kind.Qr)) {} }
}
