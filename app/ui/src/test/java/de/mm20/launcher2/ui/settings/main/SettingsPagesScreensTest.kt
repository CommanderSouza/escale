// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.homescreen.HomescreenSettingsScreen
import de.mm20.launcher2.ui.settings.integrations.IntegrationsSettingsScreen
import de.mm20.launcher2.ui.settings.tools.ToolsSettingsScreen
import local.escale.integrations.integrationsModule
import org.junit.Test
import org.robolectric.annotation.Config

class SettingsPagesScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    override val modules = listOf(integrationsModule)

    private fun draw(file: String, content: @Composable () -> Unit) = shoot("settings_$file") {
        CompositionLocalProvider(LocalBackStack provides NavBackStack<NavKey>(MainRoute), content = content)
    }

    @Test
    fun main() = draw("main") { MainSettingsScreen() }

    // It reads the preferences, whose default number of columns this module only has from 400 dp up.
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun home() = draw("home") { HomescreenSettingsScreen() }

    @Test
    fun tools() = draw("tools") { ToolsSettingsScreen() }

    @Test
    fun integrations() = draw("integrations") { IntegrationsSettingsScreen() }

    @Test
    @Config(qualifiers = "pt-rBR-w360dp-h780dp-xhdpi")
    fun mainInPortuguese() = draw("main_pt") { MainSettingsScreen() }

    @Test
    @Config(qualifiers = "pt-rBR-w360dp-h780dp-xhdpi")
    fun toolsInPortuguese() = draw("tools_pt") { ToolsSettingsScreen() }

    @Test
    @Config(qualifiers = "pt-rBR-w360dp-h780dp-xhdpi")
    fun integrationsInPortuguese() = draw("integrations_pt") { IntegrationsSettingsScreen() }
}
