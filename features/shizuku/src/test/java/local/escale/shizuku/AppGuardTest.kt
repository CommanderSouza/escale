// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGuardTest {
    private var asked = 0
    private val inUse = InUse(
        "local.escale", "moe.shizuku.privileged.api",
        keyboards = setOf("org.example.keyboard", "com.android.inputmethod.latin"), admins = setOf("org.example.admin"),
        home = setOf("com.android.launcher3"), phone = "org.example.phone", emergency = "com.android.dialer",
    ) {
        asked++
        setOf("com.android.webview", "com.android.providers.contacts")
    }

    private fun own(name: String) = Traits(name, 10_234, source = "/data/app/~~x==/$name/base.apk")
    private fun system(name: String, uid: Int = 10_100, source: String = "/product/app/X/X.apk") = Traits(name, uid, system = true, source = source)

    @Test
    fun whatTheUserInstalledMayGo() {
        assertNull(inUse.keep(own("org.example.game")))
        assertNull(inUse.risk(own("org.example.game")))
        assertEquals("Android was asked for no reason", 0, asked)
    }

    @Test
    fun soMayMostOfWhatCameWithThePhone() {
        assertNull(inUse.keep(system("org.lineageos.eleven")))
        // Updated since: its file is where the user's apps are
        assertNull(inUse.keep(own("com.android.calculator2").copy(system = true)))
    }

    @Test
    fun whatIsInUseStays() {
        assertEquals(Keep.Escale, inUse.keep(own("local.escale")))
        assertEquals(Keep.Shizuku, inUse.keep(own("moe.shizuku.privileged.api")))
        assertEquals(Keep.Keyboard, inUse.keep(own("org.example.keyboard")))
        assertEquals(Keep.Keyboard, inUse.keep(system("com.android.inputmethod.latin")))
        assertEquals(Keep.Admin, inUse.keep(own("org.example.admin")))
        assertEquals(Keep.Phone, inUse.keep(own("org.example.phone")))
        assertEquals(Keep.Home, inUse.keep(system("com.android.launcher3")))
    }

    @Test
    fun partsOfAndroidStay() {
        for (app in listOf(
            system("com.android.settings", uid = 1000), system("com.android.phone", uid = 1001), system("com.android.shell", uid = 2000),
            system("com.android.settings", uid = 1_001_000), // in a second user
            system("com.android.permissioncontroller", source = "/apex/com.android.permission/priv-app/X/X.apk"),
            system("com.android.nfc").copy(persistent = true), system("com.android.location.fused"), system("com.android.systemui"),
            system("com.android.webview"), system("com.android.providers.contacts"),
        )) assertEquals(app.name, Keep.Android, inUse.keep(app))
        assertTrue(asked <= 1)
    }

    @Test
    fun anAppOfTheUserCannotPassForAPartOfAndroid() = assertNull(inUse.keep(own("com.android.systemui")))

    @Test
    fun whatThePhoneTurnedOffIsOutOfReach() {
        assertEquals(Keep.Elsewhere, inUse.keep(system("org.example.carrier").copy(turnedOff = true)))
        // Android 16 does that to NFC on a phone without it.
        assertEquals(Keep.Elsewhere, inUse.keep(system("com.android.nfc", uid = 1027).copy(turnedOff = true)))
    }

    @Test
    fun someMayGoWithAWarning() {
        assertEquals(Risk.Emergency, inUse.risk(system("com.android.dialer")))
        assertNull(inUse.keep(system("com.android.dialer")))
        assertEquals(Risk.Hardware, inUse.risk(system("org.codeaurora.ims", source = "/vendor/app/ims/ims.apk")))
        assertEquals(Risk.Hardware, inUse.risk(system("org.codeaurora.ims", source = "/system_ext/priv-app/ims/ims.apk")))
        assertNull(inUse.risk(system("org.lineageos.eleven")))
    }
}
