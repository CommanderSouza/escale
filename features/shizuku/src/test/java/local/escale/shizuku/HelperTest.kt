// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import org.junit.Assert.assertEquals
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
}
