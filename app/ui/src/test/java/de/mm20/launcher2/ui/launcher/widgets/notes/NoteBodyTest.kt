// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.notes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.TouchTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteBodyTest : TouchTest() {
    private val text = mutableStateOf(TextFieldValue(""))

    private fun show(note: String) {
        text.value = TextFieldValue(note)
        screen.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.testTag("body")) { NoteBody(text.value) { text.value = it } }
            }
        }
    }

    private val height get() = with(screen.density) { screen.onNodeWithTag("body").fetchSemanticsNode().size.height.toDp() }

    @Test
    fun `a long note is cut, and opens up`() {
        show((1..60).joinToString("\n") { "- line $it" })
        assertTrue("$height", height < 360.dp)
        screen.onNodeWithText("Show all").assertIsDisplayed().performClick()
        screen.waitForIdle()
        assertTrue("$height", height > 700.dp)
    }

    @Test
    fun `a short note has nothing to open up`() {
        show("- one\n- two")
        screen.onNodeWithText("Show all").assertDoesNotExist()
    }

    @Test
    fun `a tap edits the note, and changes nothing by itself`() {
        show("one")
        screen.onNodeWithText("one").performClick()
        screen.waitForIdle()
        assertEquals("one", text.value.text)
        screen.onNode(hasSetTextAction()).performTextInput("two ")
        screen.waitForIdle()
        assertTrue(text.value.text, "two" in text.value.text && "one" in text.value.text)
    }
}
