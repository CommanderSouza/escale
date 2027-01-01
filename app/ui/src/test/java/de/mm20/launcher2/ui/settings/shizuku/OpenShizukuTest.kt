// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.shizuku

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PermissionInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.preferences.preferencesModule
import de.mm20.launcher2.ui.TouchTest
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.main.MainSettingsScreen
import local.escale.integrations.integrationsModule
import local.escale.shizuku.shizukuModule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** A Shizuku that shows no icon among the apps opens from the settings, any other only from its page under Integrations. */
class OpenShizukuTest : TouchTest() {
    private val app get() = RuntimeEnvironment.getApplication()
    private val main = ComponentName("org.example.shizuku", "org.example.shizuku.Main")

    @Before
    fun setUp() {
        startKoin {
            androidContext(app)
            modules(preferencesModule, integrationsModule, shizukuModule)
        }
    }

    @After
    fun tearDown() = stopKoin()

    private fun install(category: String) {
        val packages = shadowOf(app.packageManager)
        packages.installPackage(PackageInfo().apply { packageName = main.packageName })
        packages.addPermissionInfo(PermissionInfo().apply { name = "moe.shizuku.manager.permission.API_V23"; packageName = main.packageName })
        packages.addActivityIfNotPresent(main)
        packages.addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(category) })
    }

    private fun settings() = screen.setContent { CompositionLocalProvider(LocalBackStack provides NavBackStack<NavKey>()) { MainSettingsScreen() } }

    @Test
    fun withoutAnIcon() {
        install(Intent.CATEGORY_INFO)
        settings()
        screen.onNodeWithText("Shizuku").performScrollTo().performClick()
        assertEquals(main, shadowOf(app).nextStartedActivity.component)
    }

    @Test
    fun withAnIcon() {
        install(Intent.CATEGORY_LAUNCHER)
        settings()
        screen.onAllNodesWithText("Shizuku").assertCountEquals(0)
    }

    @Test
    fun notInstalled() {
        settings()
        screen.onAllNodesWithText("Shizuku").assertCountEquals(0)
    }
}
