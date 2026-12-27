// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import org.junit.Assert.assertEquals
import org.junit.Test

class AppPermissionsTest {
    @Test
    fun permissionsGoByAndroidsQuestions() {
        assertEquals("android.permission-group.LOCATION", groupOf("android.permission.ACCESS_COARSE_LOCATION"))
        assertEquals("android.permission-group.READ_MEDIA_VISUAL", groupOf("android.permission.READ_MEDIA_VIDEO"))
        assertEquals("android.permission-group.HEALTH", groupOf("android.permission.health.READ_STEPS"))
        assertEquals("org.example.permission.OWN", groupOf("org.example.permission.OWN"))
    }

    @Test
    fun givingItBackDoesNotMeanAllTheTime() {
        val fine = "android.permission.ACCESS_FINE_LOCATION"
        val always = "android.permission.ACCESS_BACKGROUND_LOCATION"
        assertEquals(listOf(fine), AppPermission("g", "Location", listOf(fine, always), granted = false).basic)
        assertEquals(listOf(always), AppPermission("g", "Location", listOf(always), granted = false).basic)
    }
}
