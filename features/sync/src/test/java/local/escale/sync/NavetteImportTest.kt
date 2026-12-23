// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import local.escale.integrations.NavettePair
import local.escale.integrations.NavettePairs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavetteImportTest {
    private val nextcloud = "https://cloud.example.org/remote.php/dav/files/me"

    private fun pair(name: String, local: String, remote: String) =
        NavettePair(name, local, remote, 300, hidden = true, ignore = listOf("*.tmp", "node_modules"), paused = false)

    @Test
    fun sameAccountKeepsEverything() {
        val plan = planImport(
            NavettePairs(nextcloud, "me", listOf(pair("Notes", "/storage/emulated/0/Notes", "Notes"))),
            "$nextcloud/", "me", emptyList(),
        )
        assertNull(plan.otherServer)
        assertEquals(emptyList(), plan.skipped)
        val added = plan.added.single()
        assertEquals(SyncPair("Notes", "/storage/emulated/0/Notes", "Notes", 300, true, listOf("*.tmp", "node_modules"), paused = true), added)
    }

    @Test
    fun accountFolderBelowNavettesShortensThePath() {
        val plan = planImport(
            NavettePairs(nextcloud, "me", listOf(
                pair("Docs", "/sdcard/Documents", "Cloud/Documents"),
                pair("Cloud", "/sdcard/Cloud", "Cloud"),
                pair("Photos", "/sdcard/DCIM", "Photos"),
            )),
            "https://CLOUD.example.org:443/remote.php/dav/files/me/Cloud/", "me", emptyList(),
        )
        assertNull(plan.otherServer)
        assertEquals(listOf("Documents", ""), plan.added.map { it.remote })
        assertEquals(listOf(ImportPlan.Skipped("Photos", ImportPlan.Reason.OutsideAccount)), plan.skipped)
    }

    @Test
    fun encodedAndPlainSpellingsMatch() {
        val plan = planImport(
            NavettePairs("https://cloud.example.org/remote.php/dav/files/me%40mail.org", "me@mail.org", listOf(pair("A", "/sdcard/A", "Meus Arquivos/A"))),
            "https://cloud.example.org/remote.php/dav/files/me@mail.org/Meus%20Arquivos/", "me@mail.org", emptyList(),
        )
        assertEquals("A", plan.added.single().remote)
    }

    @Test
    fun anotherServerIsNamedAndItsPairsLeftOut() {
        val plan = planImport(
            NavettePairs("https://old.example.net/remote.php/dav/files/me", "me", listOf(pair("Notes", "/sdcard/Notes", "Notes"))),
            "$nextcloud/", "me", emptyList(),
        )
        assertEquals("me · old.example.net", plan.otherServer)
        assertTrue(plan.added.isEmpty())
        assertEquals(ImportPlan.Reason.OutsideAccount, plan.skipped.single().reason)
    }

    @Test
    fun anotherUserIsLeftOut() {
        val plan = planImport(NavettePairs("https://dav.example.org/", "anna", listOf(pair("A", "/sdcard/A", "A"))), "https://dav.example.org/", "me", emptyList())
        assertEquals("anna · dav.example.org", plan.otherServer)
        assertTrue(plan.added.isEmpty())
    }

    @Test
    fun foldersAlreadySyncedAreSkippedAndNamesKeptApart() {
        val existing = listOf(
            SyncPair("Notes", "/sdcard/Notes/", "Notes"),
            SyncPair("Books", "/sdcard/Other", "Other"),
            SyncPair("Books (Navette)", "/sdcard/Other2", "Other2"),
        )
        val plan = planImport(
            NavettePairs(nextcloud, "me", listOf(
                pair("Notes", "/sdcard/Notes", "Notes"),
                pair("Books", "/sdcard/Books", "Books"),
                NavettePair("Fast", "/sdcard/Fast", "Fast", 5, false, emptyList(), paused = true),
            )),
            nextcloud, "me", existing,
        )
        assertEquals(listOf(ImportPlan.Skipped("Notes", ImportPlan.Reason.AlreadyHere)), plan.skipped)
        assertEquals(listOf("Books (Navette 2)", "Fast"), plan.added.map { it.name })
        assertEquals(30, plan.added.last().interval) // Escale asks for at least 30 seconds
        assertTrue(plan.added.all { it.paused })
    }

    @Test
    fun canonicalSpelling() {
        assertEquals("http://nas:3923", canonicalUrl("HTTP://NAS:3923/"))
        assertEquals("https://h/a b/c+d", canonicalUrl("https://h:443//a%20b/c+d/"))
        assertEquals("https://h/é", canonicalUrl("https://h/%C3%A9"))
    }
}
