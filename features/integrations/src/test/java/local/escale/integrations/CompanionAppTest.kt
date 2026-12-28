// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.integrations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionAppTest {
    /** Android is asked with these: one that is no SHA-256 would fail for every app, and a made-up one could stay unnoticed. */
    @Test
    fun certificatesAreRealOrMissing() {
        val certificates = CompanionApp.entries.mapNotNull { app -> app.certificate?.let { app to it } }
        for ((app, certificate) in certificates) {
            assertTrue("$app: $certificate", Regex("[0-9a-f]{64}").matches(certificate))
            assertTrue("$app has a placeholder", certificate.toSet().size > 4)
        }
        assertEquals(certificates.size, certificates.distinctBy { it.second }.size)
    }

    @Test
    fun everyAppHasAPackageOfItsOwn() =
        assertEquals(CompanionApp.entries.size, CompanionApp.entries.distinctBy { it.packageName }.size)
}
