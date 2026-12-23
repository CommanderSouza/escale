// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import local.navette.sync.Event
import kotlin.test.Test
import kotlin.test.assertEquals

class RecentFilesTest {
    private fun entry(id: Long, kind: Event.Kind, path: String, pair: String = "Notes") = LogEntry(id, id, pair, kind, path, "", false)

    @Test
    fun theNewestFilesOnceEachWithoutErrors() {
        val log = listOf(
            entry(1, Event.Kind.Upload, "old.md"),
            entry(2, Event.Kind.Download, "a.md"),
            entry(3, Event.Kind.Upload, "a.md", pair = "Work"),
            entry(4, Event.Kind.Upload, "b.md"),
            entry(5, Event.Kind.Upload, "a.md"),
            entry(6, Event.Kind.Error, "c.md"),
            entry(7, Event.Kind.Info, ""),
        )
        assertEquals(listOf(5L, 4L, 3L), Journal.recentFiles(log, 3).map { it.id })
        assertEquals(emptyList<LogEntry>(), Journal.recentFiles(emptyList(), 3))
    }
}
