// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shares

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesTest {
    private val nas = Share("5f1c", "Photos", Address("nas.example", "photos", "2026"), user = "ana", password = "secret", readOnly = true)

    @Test
    fun `the cloud comes first, then the shares, and no password with them`() {
        val places = places(listOf(nas), "cloud.example.org" to "ana")
        assertEquals(listOf(SharedPlace("webdav/", "cloud.example.org", "ana", true), SharedPlace("5f1c/", "Photos", "nas.example", false)), places)
    }

    @Test
    fun `nothing without either`() = assertEquals(emptyList<SharedPlace>(), places(emptyList(), null))
}
