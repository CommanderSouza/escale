// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** With answers of Android 16. */
class HelperTest {
    @Test
    fun saysWhatWentWrong() {
        assertEquals("Failure [not installed for 0]", Helper.complaint("Failure [not installed for 0]\n"))
        assertEquals(
            "Permission android.permission.INTERNET requested by package org.example is not a changeable permission type",
            Helper.complaint(
                "\nException occurred while executing 'revoke':\njava.lang.SecurityException: Permission android.permission.INTERNET " +
                    "requested by package org.example is not a changeable permission type\n\tat com.android.server.X.y(X.java:1)\n",
            ),
        )
        assertEquals("", Helper.complaint(""))
    }

    @Test
    fun turnsWhatItKnows() {
        assertEquals("svc wifi disable", Helper.switches(false)["wifi"]?.joinToString(" "))
        assertEquals("cmd power set-mode 1", Helper.switches(true)["saver"]?.joinToString(" "))
        assertNull(Helper.switches(true)["wifi enable; reboot"])
    }

    @Test
    fun endsWhatHangs() {
        assertEquals(0 to "ok\n", Helper.output("echo", "ok"))
        val start = System.nanoTime()
        assertNotEquals(0, Helper.output("sleep", "30", seconds = 1).first)
        assertTrue(System.nanoTime() - start < 10_000_000_000)
    }
}
