// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.widgets.companion.FilesTile
import de.mm20.launcher2.ui.launcher.widgets.companion.Header
import de.mm20.launcher2.ui.launcher.widgets.companion.PlacesRow
import local.escale.integrations.FilePlace
import local.escale.integrations.FilePlaces
import local.escale.integrations.RecentFile
import local.escale.integrations.RecentFile.Kind
import org.junit.Test

class FilesWidgetTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private fun file(name: String, kind: Kind, folder: String, hours: Int) =
        RecentFile("/$name", name, folder, kind, System.currentTimeMillis() - hours * 3_600_000L - 60_000)

    private val places = FilePlaces(
        listOf(
            FilePlace("1", "cloud.example.org", "ana", FilePlace.Kind.Cloud, null), FilePlace("2", "Photos", "nas.example", FilePlace.Kind.Share, null),
            FilePlace("3", "Notes", "", FilePlace.Kind.Folder, null),
        ),
        "Phone", 52_300_000_000, 128_000_000_000,
    )

    @Composable
    private fun Widget(files: List<RecentFile>, places: FilePlaces) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(8.dp)) {
            Header("Files") {}
            PlacesRow(places, {}, {})
            FilesTile(files) {}
        }
    }

    @Test
    fun some() = shoot("widget_files") {
        Widget(
            listOf(
                file("Lease 2026.pdf", Kind.Pdf, "Download", 0), file("Holiday pictures with a name longer than its row 2026.zip", Kind.Archive, "Documents", 3),
                file("Screenshot 20261230.png", Kind.Picture, "Screenshots", 26), file("Interview.m4a", Kind.Sound, "Recordings", 49),
            ),
            places,
        )
    }

    @Test
    fun none() = shoot("widget_files_none") { Widget(emptyList(), places.copy(places = emptyList())) }
}
