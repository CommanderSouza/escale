// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.appmanager

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.locals.LocalBackStack
import local.escale.network.AppRule
import local.escale.shizuku.AppPermission
import local.escale.shizuku.Background
import local.escale.shizuku.Keep
import local.escale.shizuku.PhoneApp
import local.escale.shizuku.Risk
import local.escale.shizuku.ShizukuState
import local.escale.shizuku.shizukuModule
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

/** The app manager with made-up apps. */
class AppManagerScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    override val modules = listOf(shizukuModule)

    private fun draw(file: String, content: @Composable () -> Unit) = shoot("appman_$file") {
        CompositionLocalProvider(LocalBackStack provides NavBackStack<NavKey>(AppManagerRoute), content = content)
    }

    private val podcasts = PhoneApp("org.example.podcasts", "Podcasts", "4.2.0", background = Background.Never)
    private val radio = PhoneApp("org.example.radio", "FM Radio", "1.8", system = true)
    private val apps = listOf(
        PhoneApp("org.example.browser", "Browser", "140.0"), PhoneApp("org.example.game", "Game", "2.1"), podcasts,
        PhoneApp("org.example.shop", "Shop", "9.3", background = Background.Never), PhoneApp("org.example.bank", "Bank", "7.0", frozen = true),
        radio, PhoneApp("org.example.settings", "Settings", "16", system = true, keep = Keep.Android),
        PhoneApp("org.example.recorder", "Recorder", "16", system = true, background = Background.Never),
        PhoneApp("org.example.browser2", "Old browser", "12", system = true, installed = false),
        PhoneApp("org.example.carrier", "SIM toolkit", "16", system = true, frozen = true, keep = Keep.Elsewhere),
    )
    private val rules = mapOf("org.example.game" to AppRule.Blocked, "org.example.shop" to AppRule.WifiOnly)

    @Test
    fun own() = draw("own") { AppList(apps, rules, ShizukuState.Ready) {} }

    @Test
    fun system() = draw("system") { AppList(apps, rules, ShizukuState.Ready, AppView.System) {} }

    @Test
    fun off() = draw("off") { AppList(apps, rules, ShizukuState.Ready, AppView.Off) {} }

    @Test
    fun nothingOff() = draw("off_empty") { AppList(apps.take(2), rules, ShizukuState.Ready, AppView.Off) {} }

    @Test
    fun withoutShizuku() = draw("no_shizuku") { AppList(apps, rules, ShizukuState.NotRunning) {} }

    @Test
    @Config(qualifiers = "pt-rBR-w360dp-h780dp-xhdpi")
    fun portuguese() = draw("own_pt") { AppList(apps, rules, ShizukuState.NotRunning) {} }

    @Test
    fun app() = draw("app") { ManagedApp(podcasts, AppRule.WifiOnly, protects = false, ShizukuState.Ready) {} }

    @Test
    fun appWithoutShizuku() = draw("app_no_shizuku") { ManagedApp(podcasts, null, protects = true, ShizukuState.NotInstalled) {} }

    @Test
    @Config(qualifiers = "pt-rBR-w360dp-h780dp-xhdpi")
    fun appInPortuguese() = draw("app_pt") { ManagedApp(radio, AppRule.Blocked, protects = false, ShizukuState.Ready) {} }

    @Test
    fun partOfAndroid() = draw("app_kept") { ManagedApp(apps[6], null, protects = true, ShizukuState.Ready) {} }

    @Test
    fun frozenPartOfAndroid() = draw("app_kept_frozen") { ManagedApp(apps[6].copy(frozen = true), null, protects = true, ShizukuState.Ready) {} }

    @Test
    fun uninstalled() = draw("app_removed") { ManagedApp(apps[8], null, protects = true, ShizukuState.Ready) {} }

    @Test
    fun askFreeze() = draw("ask_freeze") {
        Ask(R.string.appman_freeze_ask, R.string.appman_freeze_ask_text, R.string.appman_freeze, radio.copy(risk = Risk.Hardware), {}, {})
    }

    @Test
    fun askClear() = draw("ask_clear") { Ask(R.string.appman_clear_ask, R.string.appman_clear_ask_text, R.string.appman_clear, podcasts, {}, {}) }

    @Test
    fun background() = draw("background") { BackgroundDialog("Podcasts", Background.Never, {}) {} }

    @Test
    fun selecting() = draw("selecting") {
        AppList(apps, rules, ShizukuState.Ready, AppView.System, startChosen = setOf("org.example.radio")) {}
    }

    @Test
    fun askForSeveral() = draw("ask_several") { BatchDialog(Batch.Uninstall, listOf(podcasts, radio.copy(risk = Risk.Hardware), apps[6]), {}, {}) }

    private val permissions = listOf(
        AppPermission("android.permission-group.CAMERA", "Camera", listOf("android.permission.CAMERA"), granted = false),
        AppPermission("android.permission-group.LOCATION", "Location", listOf("android.permission.ACCESS_FINE_LOCATION"), granted = true, always = true),
        AppPermission("android.permission-group.NOTIFICATIONS", "Notifications", listOf("android.permission.POST_NOTIFICATIONS"), granted = true),
    )

    @Test
    fun appWithPermissions() = draw("app_permissions") { ManagedApp(podcasts, null, protects = true, ShizukuState.Ready, permissions) {} }

    @Test
    fun permissions() = draw("permissions") { Permissions(permissions, ShizukuState.Ready, enabled = true) { _, _ -> } }

    @Test
    fun permissionsWithoutShizuku() = draw("permissions_no_shizuku") { Permissions(permissions, ShizukuState.NotAllowed, enabled = true) { _, _ -> } }

    @Test
    fun aBatchLeavesTheRestAlone() {
        assertEquals(emptyList<Batch>(), Batch.entries.filter { it.fits(apps[6]) }) // a part of Android
        assertEquals(listOf(Batch.Stop, Batch.Hold, Batch.Clear), Batch.entries.filter { it.fits(apps[0].copy(keep = Keep.Keyboard)) })
        assertEquals(listOf(Batch.Unfreeze, Batch.Clear, Batch.Uninstall), Batch.entries.filter { it.fits(apps[4]) }) // frozen
        assertEquals(listOf(Batch.Unfreeze), Batch.entries.filter { it.fits(apps[6].copy(frozen = true)) }) // a part that adb froze
        assertEquals(emptyList<Batch>(), Batch.entries.filter { it.fits(apps[8]) }) // uninstalled
        assertEquals(emptyList<Batch>(), Batch.entries.filter { it.fits(apps[9]) }) // turned off by the phone
    }

    @Test
    fun everyAppIsInOneView() = apps.forEach { app -> assertEquals(app.name, 1, AppView.entries.count { it.has(app) }) }
}
