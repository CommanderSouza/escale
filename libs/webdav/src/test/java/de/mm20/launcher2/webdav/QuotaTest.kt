// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.webdav

import org.junit.Assert.assertEquals
import org.junit.Test

class QuotaTest {
    private fun answer(value: String) =
        """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/dav/</d:href><d:propstat><d:prop>$value</d:prop></d:propstat></d:response></d:multistatus>"""

    @Test
    fun `the free bytes are read, with any prefix`() {
        assertEquals(5_368_709_120, WebDavApi.freeIn(answer("<d:quota-available-bytes>5368709120</d:quota-available-bytes>")))
        assertEquals(12, WebDavApi.freeIn(answer("<lp1:quota-available-bytes xmlns:lp1=\"DAV:\">\n12 </lp1:quota-available-bytes>")))
    }

    @Test
    fun `Nextcloud says minus three without a limit, and others nothing`() {
        assertEquals(-1, WebDavApi.freeIn(answer("<d:quota-available-bytes>-3</d:quota-available-bytes>")))
        assertEquals(-1, WebDavApi.freeIn(answer("<d:quota-available-bytes/>")))
        assertEquals(-1, WebDavApi.freeIn(""))
    }
}
