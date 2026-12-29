// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.sync

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import de.mm20.launcher2.ui.TouchTest
import de.mm20.launcher2.ui.component.DismissableBottomSheet
import de.mm20.launcher2.ui.overlays.OverlayHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The sheet of "Save to Syncthing", as it opens. */
class SaveSheetTest : TouchTest() {
    private val saved = mutableListOf<Pair<File, List<String>>>()

    private fun open(files: List<String>) {
        val target = SyncthingShareActivity.Target("notes", "Notes", "/storage/emulated/0/Notes", "Inbox")
        screen.setContent {
            OverlayHost {
                DismissableBottomSheet(expanded = true, onDismissRequest = {}, skipHalf = true) {
                    SaveSheet(files, listOf(target), target.id, {}, {}, {}) { _, directory, names -> saved += directory to names }
                }
            }
        }
        screen.waitForIdle()
    }

    @Test
    fun saveIsInReachAtOnce() {
        open(List(5) { "IMG_$it.jpg" })
        val bottom = screen.onRoot().getUnclippedBoundsInRoot().bottom
        assertTrue("Save is below the screen", screen.onNodeWithText("Save").getUnclippedBoundsInRoot().bottom <= bottom)
        screen.onNodeWithText("Save").performClick()
        assertEquals(listOf(File("/storage/emulated/0/Notes/Inbox") to List(5) { "IMG_$it.jpg" }), saved)
    }
}
