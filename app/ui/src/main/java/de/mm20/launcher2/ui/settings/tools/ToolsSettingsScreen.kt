// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.tools

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ktx.isAtLeastApiLevel
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.appmanager.AppManagerRoute
import de.mm20.launcher2.ui.settings.automations.AutomationsRoute
import de.mm20.launcher2.ui.settings.light.LightSettingsRoute
import de.mm20.launcher2.ui.settings.network.NetworkRoute
import de.mm20.launcher2.ui.settings.openpgp.OpenPgpSettingsRoute
import de.mm20.launcher2.ui.settings.scan.ScanSettingsRoute
import kotlinx.serialization.Serializable

@Serializable
data object ToolsSettingsRoute : NavKey

/** What Escale does by itself, without another app or an account. */
@Composable
fun ToolsSettingsScreen() {
    val backStack = LocalBackStack.current

    PreferenceScreen(title = stringResource(R.string.preference_screen_tools)) {
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.appman_name),
                    icon = R.drawable.apps_24px,
                    onClick = {
                        backStack.add(AppManagerRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.auto_name),
                    icon = R.drawable.bolt_24px,
                    onClick = {
                        backStack.add(AutomationsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.scan_name),
                    icon = R.drawable.qr_code_scanner_24px,
                    onClick = {
                        backStack.add(ScanSettingsRoute)
                    }
                )
                if (isAtLeastApiLevel(31)) Preference(
                    title = stringResource(R.string.light_name),
                    icon = R.drawable.wb_incandescent_24px,
                    onClick = {
                        backStack.add(LightSettingsRoute)
                    }
                )
            }
        }
        item {
            PreferenceCategory(title = stringResource(R.string.tools_category_security)) {
                Preference(
                    title = stringResource(R.string.network_name),
                    icon = R.drawable.public_24px,
                    onClick = {
                        backStack.add(NetworkRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.openpgp_name),
                    icon = R.drawable.key_24px,
                    onClick = {
                        backStack.add(OpenPgpSettingsRoute)
                    }
                )
            }
        }
    }
}
