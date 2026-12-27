// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.TouchTest
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.appmanager.AppManagerRoute
import de.mm20.launcher2.ui.settings.assistant.AssistantSettingsRoute
import de.mm20.launcher2.ui.settings.automations.AutomationsRoute
import de.mm20.launcher2.ui.settings.breezyweather.BreezyWeatherSettingsRoute
import de.mm20.launcher2.ui.settings.dav.DavSettingsRoute
import de.mm20.launcher2.ui.settings.integrations.IntegrationsSettingsScreen
import de.mm20.launcher2.ui.settings.light.LightSettingsRoute
import de.mm20.launcher2.ui.settings.localsend.LocalSendSettingsRoute
import de.mm20.launcher2.ui.settings.network.NetworkRoute
import de.mm20.launcher2.ui.settings.ntfy.NtfySettingsRoute
import de.mm20.launcher2.ui.settings.openpgp.OpenPgpSettingsRoute
import de.mm20.launcher2.ui.settings.scan.ScanSettingsRoute
import de.mm20.launcher2.ui.settings.shares.SharesSettingsRoute
import de.mm20.launcher2.ui.settings.shizuku.ShizukuSettingsRoute
import de.mm20.launcher2.ui.settings.smartspacer.SmartspacerSettingsRoute
import de.mm20.launcher2.ui.settings.sync.FolderSyncSettingsRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingRoute
import de.mm20.launcher2.ui.settings.tools.ToolsSettingsScreen
import de.mm20.launcher2.ui.settings.webdav.WebDavSettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every row of the two pages opens its own page. */
class SettingsPagesTest : TouchTest() {
    private fun opens(vararg routes: NavKey, content: @Composable () -> Unit) {
        val stack = NavBackStack<NavKey>()
        screen.setContent { CompositionLocalProvider(LocalBackStack provides stack, content = content) }
        val rows = screen.onAllNodes(hasClickAction() and !hasContentDescription("Back"))
        repeat(rows.fetchSemanticsNodes().size) { rows[it].performSemanticsAction(SemanticsActions.OnClick) }
        screen.waitForIdle()
        assertEquals(routes.toList(), stack.toList())
    }

    @Test
    fun tools() = opens(
        AppManagerRoute, AutomationsRoute, ScanSettingsRoute, LightSettingsRoute, NetworkRoute, OpenPgpSettingsRoute,
    ) { ToolsSettingsScreen() }

    @Test
    fun integrations() = opens(
        DavSettingsRoute, WebDavSettingsRoute, FolderSyncSettingsRoute, SyncthingRoute, SharesSettingsRoute, LocalSendSettingsRoute,
        AssistantSettingsRoute, BreezyWeatherSettingsRoute, NtfySettingsRoute, ShizukuSettingsRoute, SmartspacerSettingsRoute,
    ) { IntegrationsSettingsScreen() }
}
