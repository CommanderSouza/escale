// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import com.nutomic.syncthingandroid.model.Folder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FolderCheckTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun folder(path: String?) = Folder().apply { this.path = path }

    @Test
    fun aFolderWithoutItsMarkerIsMissing() {
        val there = temporary.newFolder("Notes")
        assertTrue(FolderCheck.isMissing(folder(there.path)))
        assertTrue(there.resolve(".stfolder").mkdir())
        assertFalse(FolderCheck.isMissing(folder(there.path)))
    }

    @Test
    fun aFolderThatIsNotThereIsMissing() {
        assertTrue(FolderCheck.isMissing(folder(temporary.root.path + "/unplugged")))
        assertTrue(FolderCheck.isMissing(folder("")))
        assertTrue(FolderCheck.isMissing(folder(null)))
    }

    @Test
    fun aNewFolderGetsItsMarker() {
        val new = folder(temporary.root.path + "/a/b")
        assertTrue(FolderCheck.canWrite(new.path))
        FolderCheck.create(new)
        assertFalse(FolderCheck.isMissing(new))
        assertTrue(temporary.root.resolve("a/b/.stversions/.nomedia").exists())
        assertFalse(FolderCheck.canWrite("/proc/nothing"))
    }
}
