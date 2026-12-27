// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.notes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import org.junit.Test

class NotesScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    @Composable
    private fun Widget(title: String, linked: Boolean, text: String) = Card(Modifier.padding(8.dp)) {
        Column {
            NoteHeader(title, linked, onLink = {}) {}
            NoteBody(TextFieldValue(text)) {}
        }
    }

    @Test
    fun notes() = shoot("notes_widget") {
        Column {
            Widget("Note", false, "")
            Widget("Groceries", true, "- [x] coffee\n- [ ] milk\n- [ ] **bread**")
            Widget("A long note about the garden, with a title that does not fit", true, "# Garden\n\n" + (1..30).joinToString("\n") { "- plant number $it" })
        }
    }
}
