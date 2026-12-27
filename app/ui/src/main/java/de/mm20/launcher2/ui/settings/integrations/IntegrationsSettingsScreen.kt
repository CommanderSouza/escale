package de.mm20.launcher2.ui.settings.integrations

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.FeatureFlags
import de.mm20.launcher2.ktx.isAtLeastApiLevel
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.appmanager.AppManagerRoute
import de.mm20.launcher2.ui.settings.automations.AutomationsRoute
import de.mm20.launcher2.ui.settings.breezyweather.BreezyWeatherSettingsRoute
import de.mm20.launcher2.ui.settings.dav.DavSettingsRoute
import de.mm20.launcher2.ui.settings.feed.FeedSettingsRoute
import de.mm20.launcher2.ui.settings.assistant.AssistantSettingsRoute
import de.mm20.launcher2.ui.settings.light.LightSettingsRoute
import de.mm20.launcher2.ui.settings.localsend.LocalSendSettingsRoute
import de.mm20.launcher2.ui.settings.media.MediaIntegrationSettingsRoute
import de.mm20.launcher2.ui.settings.ntfy.NtfySettingsRoute
import de.mm20.launcher2.ui.settings.scan.ScanSettingsRoute
import de.mm20.launcher2.ui.settings.shares.SharesSettingsRoute
import de.mm20.launcher2.ui.settings.network.NetworkRoute
import de.mm20.launcher2.ui.settings.openpgp.OpenPgpSettingsRoute
import de.mm20.launcher2.ui.settings.shizuku.ShizukuSettingsRoute
import de.mm20.launcher2.ui.settings.smartspacer.SmartspacerSettingsRoute
import de.mm20.launcher2.ui.settings.weather.WeatherIntegrationSettingsRoute
import de.mm20.launcher2.ui.settings.sync.FolderSyncSettingsRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingRoute
import de.mm20.launcher2.ui.settings.webdav.WebDavSettingsRoute
import de.mm20.launcher2.ui.settings.wikipedia.WikipediaSettingsRoute
import kotlinx.serialization.Serializable

@Serializable
data object IntegrationsSettingsRoute : NavKey

@Composable
fun IntegrationsSettingsScreen() {
    val viewModel: IntegrationsSettingsScreenVM = viewModel()
    val backStack = LocalBackStack.current

    PreferenceScreen(title = stringResource(R.string.preference_screen_integrations)) {
        item {
            PreferenceCategory(title = stringResource(R.string.integrations_category_sync)) {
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
            PreferenceCategory(title = stringResource(R.string.integrations_category_organizer)) {
                Preference(
                    title = stringResource(R.string.dav_name),
                    icon = R.drawable.event_24px,
                    onClick = {
                        backStack.add(DavSettingsRoute)
                    }
                )
            }
        }
        item {
            PreferenceCategory(title = stringResource(R.string.integrations_category_home)) {
                Preference(
                    title = stringResource(R.string.preference_weather_integration),
                    icon = R.drawable.light_mode_24px,
                    onClick = {
                        backStack.add(WeatherIntegrationSettingsRoute)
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
                    title = stringResource(R.string.preference_media_integration),
                    icon = R.drawable.play_circle_24px,
                    onClick = {
                        backStack.add(MediaIntegrationSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.preference_feed_integration),
                    icon = R.drawable.news_24px,
                    onClick = {
                        backStack.add(FeedSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.ntfy_name),
                    icon = R.drawable.notifications_24px,
                    onClick = {
                        backStack.add(NtfySettingsRoute)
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
        item {
            PreferenceCategory(title = stringResource(R.string.integrations_category_search)) {
                Preference(
                    title = stringResource(R.string.preference_search_wikipedia),
                    icon = R.drawable.wikipedia,
                    onClick = {
                        backStack.add(WikipediaSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.scan_name),
                    icon = R.drawable.qr_code_scanner_24px,
                    onClick = {
                        backStack.add(ScanSettingsRoute)
                    }
                )
                Preference(
                    title = stringResource(R.string.assistant_name),
                    icon = R.drawable.assistant_24px,
                    onClick = {
                        backStack.add(AssistantSettingsRoute)
                    }
                )
            }
        }
        item {
            PreferenceCategory(title = stringResource(R.string.integrations_category_system)) {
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
                if (isAtLeastApiLevel(31)) Preference(
                    title = stringResource(R.string.light_name),
                    icon = R.drawable.wb_incandescent_24px,
                    onClick = {
                        backStack.add(LightSettingsRoute)
                    }
                )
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
                Preference(
                    title = stringResource(R.string.shizuku_name),
                    icon = R.drawable.security_24px,
                    onClick = {
                        backStack.add(ShizukuSettingsRoute)
                    }
                )
            }
        }
    }
}
