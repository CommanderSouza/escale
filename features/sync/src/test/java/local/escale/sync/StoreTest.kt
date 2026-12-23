// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import kotlin.test.Test
import kotlin.test.assertEquals

class StoreTest {
    @Test
    fun pairsRoundTrip() {
        val config = SyncConfig(
            listOf(SyncPair("Notes", "/sdcard/Notes", "Notes", 60, true, listOf("*.tmp"), paused = true), SyncPair("Root", "/sdcard/All", "")),
            uploadFolder = "Phone/Uploads",
        )
        assertEquals(config, Store.parse(Store.write(config)))
    }

    @Test
    fun remoteAddresses() {
        assertEquals("https://h/dav/Notes/Sub", urlFor("https://h/dav/", "/Notes/Sub/"))
        assertEquals("https://h/dav/", urlFor("https://h/dav/", ""))
    }
}
