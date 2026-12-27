package de.mm20.launcher2.ui.settings.integrations

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.FeatureFlags
import de.mm20.launcher2.ktx.isAtLeastApiLevel
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.assistant.AssistantSettingsRoute
import de.mm20.launcher2.ui.settings.breezyweather.BreezyWeatherSettingsRoute
import de.mm20.launcher2.ui.settings.dav.DavSettingsRoute
import de.mm20.launcher2.ui.settings.localsend.LocalSendSettingsRoute
import de.mm20.launcher2.ui.settings.ntfy.NtfySettingsRoute
import de.mm20.launcher2.ui.settings.shares.SharesSettingsRoute
import de.mm20.launcher2.ui.settings.shizuku.ShizukuSettingsRoute
import de.mm20.launcher2.ui.settings.smartspacer.SmartspacerSettingsRoute
import de.mm20.launcher2.ui.settings.sync.FolderSyncSettingsRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingRoute
import de.mm20.launcher2.ui.settings.webdav.WebDavSettingsRoute
import kotlinx.serialization.Serializable

@Serializable
data object IntegrationsSettingsRoute : NavKey

@Composable
fun IntegrationsSettingsScreen() {
    val backStack = LocalBackStack.current

    PreferenceScreen(title = stringResource(R.string.preference_screen_integrations)) {
        item {
            PreferenceCategory(title = stringResource(R.string.integrations_category_sync)) {
                Preference(
                    title = stringResource(R.string.dav_name),
                    icon = R.drawable.event_24px,
                    onClick = {
                        backStack.add(DavSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.webdav_name),
                    icon = R.drawable.cloud_24px,
                    onClick = {
                        backStack.add(WebDavSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.sync_name),
                    icon = R.drawable.sync_24px,
                    onClick = {
                        backStack.add(FolderSyncSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.syncthing_name),
                    icon = R.drawable.devices_24px,
                    onClick = {
                        backStack.add(SyncthingRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.shares_name),
                    icon = R.drawable.lan_24px,
                    onClick = {
                        backStack.add(SharesSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.localsend_name),
                    icon = R.drawable.devices_24px,
                    onClick = {
                        backStack.add(LocalSendSettingsRoute)
                    }
                )
            }
        }
        item {
            PreferenceCategory(title = stringResource(R.string.integrations_category_apps)) {
                Preference(
                    title = stringResource(R.string.assistant_name),
                    icon = R.drawable.assistant_24px,
                    onClick = {
                        backStack.add(AssistantSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.preference_breezyweather_integration),
                    icon = R.drawable.breezy_weather,
                    onClick = {
                        backStack.add(BreezyWeatherSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.ntfy_name),
                    icon = R.drawable.notifications_24px,
                    onClick = {
                        backStack.add(NtfySettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.shizuku_name),
                    icon = R.drawable.security_24px,
                    onClick = {
                        backStack.add(ShizukuSettingsRoute)
                    }
                )
                if (isAtLeastApiLevel(29) && FeatureFlags.smartspacerIntegration) Preference(
                    title = stringResource(R.string.preference_smartspacer_integration),
                    icon = R.drawable.smartspacer,
                    onClick = {
                        backStack.add(SmartspacerSettingsRoute)
                    }
                )
            }
        }
    }
}
