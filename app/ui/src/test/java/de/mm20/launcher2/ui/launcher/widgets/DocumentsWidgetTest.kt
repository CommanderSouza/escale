// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.widgets.companion.DocumentsTile
import local.escale.integrations.RecentDocument
import local.escale.integrations.RecentDocument.Kind
import org.junit.Test

class DocumentsWidgetTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private val time = System.currentTimeMillis() - 7_300_000
    private fun document(name: String, kind: Kind, folder: String, days: Int, star: Boolean = false) = RecentDocument("/$name", name, folder, kind, time - days * 86_400_000L, star)

    @Test
    fun some() = shoot("widget_documents") {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(8.dp)) {
                DocumentsTile(
                    listOf(
                        document("Lease 2026.pdf", Kind.Pdf, "Home", 40, star = true), document("Household budget with a name longer than its row 2026.xlsx", Kind.Sheet, "Documents", 0),
                        document("Field notes.docx", Kind.Words, "", 1), document("Talk.odp", Kind.Slides, "Work", 2), document("README.md", Kind.Text, "Download", 3),
                    )
                ) {}
            }
        }
    }

    @Test
    fun none() = shoot("widget_documents_none") { Surface(color = MaterialTheme.colorScheme.surfaceContainer) { Column(Modifier.padding(8.dp)) { DocumentsTile(emptyList()) {} } } }
}
