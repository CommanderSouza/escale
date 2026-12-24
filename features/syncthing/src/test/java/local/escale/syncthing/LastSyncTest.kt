// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import org.junit.Test
import kotlin.test.assertEquals

class LastSyncTest {
    @Test
    fun idleFolderUsesTheStateChange() =
        assertEquals(1_747_231_752_000L, lastSync("idle", "2025-05-14T14:09:12Z", "2025-05-14T13:00:00+01:00"))

    @Test
    fun busyFolderUsesTheLastFileDone() =
        assertEquals(1_574_202_535_747L, lastSync("syncing", "2025-05-14T14:09:12Z", "2019-11-19T23:28:55.7479276+01:00"))

    @Test
    fun unknownTimesGiveZero() {
        assertEquals(0L, lastSync("idle", "", ""))
        assertEquals(0L, lastSync("scanning", "", "not a time"))
    }
}
