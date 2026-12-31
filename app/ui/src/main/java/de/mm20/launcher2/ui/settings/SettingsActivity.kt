package de.mm20.launcher2.ui.settings

import android.content.Intent
import de.mm20.launcher2.ui.settings.network.NetworkTile
import androidx.core.content.IntentCompat
import android.service.quicksettings.TileService
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.HorizontalSharedAxisNavigationTransitions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideCompositionLocals
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.locals.LocalDarkTheme
import de.mm20.launcher2.ui.locals.LocalWallpaperColors
import de.mm20.launcher2.ui.overlays.OverlayHost
import de.mm20.launcher2.ui.settings.about.AboutSettingsRoute
import de.mm20.launcher2.ui.settings.about.AboutSettingsScreen
import de.mm20.launcher2.ui.settings.appearance.AppearanceSettingsRoute
import de.mm20.launcher2.ui.settings.appearance.AppearanceSettingsScreen
import de.mm20.launcher2.ui.settings.appearance.ExportThemeSettingsRoute
import de.mm20.launcher2.ui.settings.appearance.ExportThemeSettingsScreen
import de.mm20.launcher2.ui.settings.appearance.ImportThemeSettingsRoute
import de.mm20.launcher2.ui.settings.appearance.ImportThemeSettingsScreen
import de.mm20.launcher2.ui.settings.appmanager.AppManagerRoute
import de.mm20.launcher2.ui.settings.appmanager.AppManagerScreen
import de.mm20.launcher2.ui.settings.appmanager.AppPermissionsRoute
import de.mm20.launcher2.ui.settings.appmanager.AppPermissionsScreen
import de.mm20.launcher2.ui.settings.appmanager.ManagedAppRoute
import de.mm20.launcher2.ui.settings.appmanager.ManagedAppScreen
import de.mm20.launcher2.ui.settings.apps.AppSearchSettingsRoute
import de.mm20.launcher2.ui.settings.apps.AppSearchSettingsScreen
import de.mm20.launcher2.ui.settings.appshortcuts.AppShortcutsSettingsRoute
import de.mm20.launcher2.ui.settings.appshortcuts.AppShortcutsSettingsScreen
import de.mm20.launcher2.ui.settings.backup.BackupSettingsRoute
import de.mm20.launcher2.ui.settings.backup.BackupSettingsScreen
import de.mm20.launcher2.ui.settings.breezyweather.BreezyWeatherSettingsRoute
import de.mm20.launcher2.ui.settings.breezyweather.BreezyWeatherSettingsScreen
import de.mm20.launcher2.ui.settings.buildinfo.BuildInfoSettingsRoute
import de.mm20.launcher2.ui.settings.buildinfo.BuildInfoSettingsScreen
import de.mm20.launcher2.ui.settings.calendarsearch.CalendarProviderSettingsRoute
import de.mm20.launcher2.ui.settings.calendarsearch.CalendarProviderSettingsScreen
import de.mm20.launcher2.ui.settings.calendarsearch.CalendarSearchSettingsRoute
import de.mm20.launcher2.ui.settings.calendarsearch.CalendarSearchSettingsScreen
import de.mm20.launcher2.ui.settings.colorscheme.ColorSchemeSettingsRoute
import de.mm20.launcher2.ui.settings.colorscheme.ColorSchemeSettingsScreen
import de.mm20.launcher2.ui.settings.colorscheme.ColorSchemesSettingsRoute
import de.mm20.launcher2.ui.settings.colorscheme.ColorSchemesSettingsScreen
import de.mm20.launcher2.ui.settings.contacts.ContactsSettingsRoute
import de.mm20.launcher2.ui.settings.contacts.ContactsSettingsScreen
import de.mm20.launcher2.ui.settings.crashreporter.CrashReportRoute
import de.mm20.launcher2.ui.settings.crashreporter.CrashReportScreen
import de.mm20.launcher2.ui.settings.crashreporter.CrashReporterRoute
import de.mm20.launcher2.ui.settings.crashreporter.CrashReporterScreen
import de.mm20.launcher2.ui.settings.debug.DebugSettingsRoute
import de.mm20.launcher2.ui.settings.debug.DebugSettingsScreen
import de.mm20.launcher2.ui.settings.debug.StringNormalizerTestRoute
import de.mm20.launcher2.ui.settings.debug.StringNormalizerTestScreen
import de.mm20.launcher2.ui.settings.easteregg.EasterEggSettingsRoute
import de.mm20.launcher2.ui.settings.easteregg.EasterEggSettingsScreen
import de.mm20.launcher2.ui.settings.favorites.FavoritesSettingsRoute
import de.mm20.launcher2.ui.settings.favorites.FavoritesSettingsScreen
import de.mm20.launcher2.ui.settings.automations.AddPartRoute
import de.mm20.launcher2.ui.settings.automations.AddPartScreen
import de.mm20.launcher2.ui.settings.automations.AutomationLogRoute
import de.mm20.launcher2.ui.settings.automations.AutomationLogScreen
import de.mm20.launcher2.ui.settings.automations.AutomationRoute
import de.mm20.launcher2.ui.settings.automations.AutomationScreen
import de.mm20.launcher2.ui.settings.automations.AutomationsRoute
import de.mm20.launcher2.ui.settings.automations.AutomationsScreen
import de.mm20.launcher2.ui.settings.automations.ExamplesRoute
import de.mm20.launcher2.ui.settings.automations.ExamplesScreen
import de.mm20.launcher2.ui.settings.automations.PartRoute
import de.mm20.launcher2.ui.settings.automations.PartScreen
import de.mm20.launcher2.ui.settings.automations.VariablesRoute
import de.mm20.launcher2.ui.settings.automations.VariablesScreen
import de.mm20.launcher2.ui.settings.ntfy.NtfySettingsRoute
import de.mm20.launcher2.ui.settings.ntfy.NtfySettingsScreen
import de.mm20.launcher2.ui.settings.ntfy.NtfyTopicRoute
import de.mm20.launcher2.ui.settings.ntfy.NtfyTopicScreen
import de.mm20.launcher2.ui.settings.ntfy.NtfyTopicSettingsRoute
import de.mm20.launcher2.ui.settings.ntfy.NtfyTopicSettingsScreen
import local.escale.dav.DavAuthenticatorService
import de.mm20.launcher2.ui.settings.dav.CalendarSubscriptionRoute
import de.mm20.launcher2.ui.settings.dav.CalendarSubscriptionScreen
import de.mm20.launcher2.ui.settings.dav.DavAccountRoute
import de.mm20.launcher2.ui.settings.dav.DavAccountScreen
import de.mm20.launcher2.ui.settings.dav.DavSettingsRoute
import de.mm20.launcher2.ui.settings.dav.DavSettingsScreen
import de.mm20.launcher2.ui.settings.feed.FeedSettingsRoute
import de.mm20.launcher2.ui.settings.shares.ShareRoute
import de.mm20.launcher2.ui.settings.sync.FolderSyncSettingsRoute
import de.mm20.launcher2.ui.settings.sync.FolderSyncSettingsScreen
import de.mm20.launcher2.ui.settings.sync.SyncJournalRoute
import de.mm20.launcher2.ui.settings.sync.SyncJournalScreen
import de.mm20.launcher2.ui.settings.sync.SyncPairEditRoute
import de.mm20.launcher2.ui.settings.sync.SyncPairEditScreen
import de.mm20.launcher2.ui.settings.sync.SyncPairRoute
import de.mm20.launcher2.ui.settings.sync.SyncPairScreen
import local.escale.automations.AutomationsScreens
import local.escale.ntfy.NtfyScreens
import local.escale.sync.FolderSyncScreens
import de.mm20.launcher2.ui.settings.network.NetworkActivityRoute
import de.mm20.launcher2.ui.settings.network.NetworkActivityScreen
import de.mm20.launcher2.ui.settings.network.NetworkAppsRoute
import de.mm20.launcher2.ui.settings.network.NetworkAppsScreen
import de.mm20.launcher2.ui.settings.network.NetworkDnsRoute
import de.mm20.launcher2.ui.settings.network.NetworkDnsScreen
import de.mm20.launcher2.ui.settings.network.NetworkDomainsRoute
import de.mm20.launcher2.ui.settings.network.NetworkDomainsScreen
import de.mm20.launcher2.ui.settings.network.NetworkListsRoute
import de.mm20.launcher2.ui.settings.network.NetworkListsScreen
import de.mm20.launcher2.ui.settings.network.NetworkRoute
import de.mm20.launcher2.ui.settings.network.NetworkScreen
import de.mm20.launcher2.ui.settings.network.NetworkTunnelRoute
import de.mm20.launcher2.ui.settings.network.NetworkTunnelScreen
import de.mm20.launcher2.ui.settings.network.NetworkTunnelTextRoute
import de.mm20.launcher2.ui.settings.network.NetworkTunnelTextScreen
import de.mm20.launcher2.ui.settings.network.NetworkWireGuardRoute
import de.mm20.launcher2.ui.settings.network.NetworkWireGuardScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingAdvancedRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingAdvancedScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingChangesRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingChangesScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingConditionsRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingConditionsScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingDeviceRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingDeviceScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingFolderRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingFolderScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingLogRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingLogScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingOptionsRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingOptionsScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingRunConditionsRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingRunConditionsScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingSettingsRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingSettingsScreen
import de.mm20.launcher2.ui.settings.syncthing.SyncthingWebRoute
import de.mm20.launcher2.ui.settings.syncthing.SyncthingWebScreen
import local.escale.network.Network
import local.escale.syncthing.SyncthingScreens
import de.mm20.launcher2.ui.settings.shares.ShareScreen
import de.mm20.launcher2.ui.settings.shares.SharesSettingsRoute
import de.mm20.launcher2.ui.settings.shares.SharesSettingsScreen
import de.mm20.launcher2.ui.settings.feed.FeedSettingsScreen
import de.mm20.launcher2.ui.settings.feed.SubscriptionRoute
import de.mm20.launcher2.ui.settings.feed.SubscriptionScreen
import de.mm20.launcher2.ui.settings.feed.SubscriptionsRoute
import de.mm20.launcher2.ui.settings.feed.SubscriptionsScreen
import de.mm20.launcher2.ui.settings.filesearch.FileSearchSettingsRoute
import de.mm20.launcher2.ui.settings.filesearch.FileSearchSettingsScreen
import de.mm20.launcher2.ui.settings.filterbar.FilterBarSettingsRoute
import de.mm20.launcher2.ui.settings.filterbar.FilterBarSettingsScreen
import de.mm20.launcher2.ui.settings.gestures.GestureSettingsScreen
import de.mm20.launcher2.ui.settings.gestures.GesturesSettingsRoute
import de.mm20.launcher2.ui.settings.hiddenitems.HiddenItemsSettingsRoute
import de.mm20.launcher2.ui.settings.hiddenitems.HiddenItemsSettingsScreen
import de.mm20.launcher2.ui.settings.homescreen.HomescreenSettingsRoute
import de.mm20.launcher2.ui.settings.homescreen.HomescreenSettingsScreen
import de.mm20.launcher2.ui.settings.icons.IconsSettingsRoute
import de.mm20.launcher2.ui.settings.icons.IconsSettingsScreen
import de.mm20.launcher2.ui.settings.integrations.IntegrationsSettingsRoute
import de.mm20.launcher2.ui.settings.integrations.IntegrationsSettingsScreen
import de.mm20.launcher2.ui.settings.license.LicenseRoute
import de.mm20.launcher2.ui.settings.license.LicenseScreen
import de.mm20.launcher2.ui.settings.assistant.AssistantSettingsRoute
import de.mm20.launcher2.ui.settings.assistant.AssistantSettingsScreen
import de.mm20.launcher2.ui.settings.light.LightAppsRoute
import de.mm20.launcher2.ui.settings.light.LightAppsScreen
import de.mm20.launcher2.ui.settings.light.LightSettingsRoute
import de.mm20.launcher2.ui.settings.openpgp.OpenPgpKeyRoute
import de.mm20.launcher2.ui.settings.openpgp.OpenPgpKeyScreen
import de.mm20.launcher2.ui.settings.openpgp.OpenPgpSettingsRoute
import de.mm20.launcher2.ui.settings.openpgp.OpenPgpSettingsScreen
import de.mm20.launcher2.ui.settings.shizuku.ShizukuSettingsRoute
import de.mm20.launcher2.ui.settings.shizuku.ShizukuSettingsScreen
import de.mm20.launcher2.ui.settings.light.LightSettingsScreen
import de.mm20.launcher2.ui.settings.locale.CalendarSettingsRoute
import de.mm20.launcher2.ui.settings.locale.CalendarSettingsScreen
import de.mm20.launcher2.ui.settings.locale.CurrencySettingsRoute
import de.mm20.launcher2.ui.settings.locale.CurrencySettingsScreen
import de.mm20.launcher2.ui.settings.locale.LocaleSettingsRoute
import de.mm20.launcher2.ui.settings.locale.LocaleSettingsScreen
import de.mm20.launcher2.ui.settings.locale.MeasurementSystemSettingsRoute
import de.mm20.launcher2.ui.settings.locale.MeasurementSystemSettingsScreen
import de.mm20.launcher2.ui.settings.locations.LocationsSettingsRoute
import de.mm20.launcher2.ui.settings.locations.LocationsSettingsScreen
import de.mm20.launcher2.ui.settings.log.LogRoute
import de.mm20.launcher2.ui.settings.log.LogScreen
import de.mm20.launcher2.ui.settings.main.MainRoute
import de.mm20.launcher2.ui.settings.main.MainSettingsScreen
import de.mm20.launcher2.ui.settings.scan.ScanSettingsRoute
import de.mm20.launcher2.ui.settings.scan.ScanSettingsScreen
import de.mm20.launcher2.ui.settings.localsend.LocalSendSettingsRoute
import de.mm20.launcher2.ui.settings.localsend.LocalSendSettingsScreen
import de.mm20.launcher2.ui.settings.media.MediaIntegrationSettingsRoute
import de.mm20.launcher2.ui.settings.media.MediaIntegrationSettingsScreen
import de.mm20.launcher2.ui.settings.osm.OsmSettingsRoute
import de.mm20.launcher2.ui.settings.osm.OsmSettingsScreen
import de.mm20.launcher2.ui.settings.plugins.PluginSettingsRoute
import de.mm20.launcher2.ui.settings.plugins.PluginSettingsScreen
import de.mm20.launcher2.ui.settings.plugins.PluginsSettingsRoute
import de.mm20.launcher2.ui.settings.plugins.PluginsSettingsScreen
import de.mm20.launcher2.ui.settings.search.SearchSettingsRoute
import de.mm20.launcher2.ui.settings.search.SearchSettingsScreen
import de.mm20.launcher2.ui.settings.searchactions.SearchActionsSettingsRoute
import de.mm20.launcher2.ui.settings.searchactions.SearchActionsSettingsScreen
import de.mm20.launcher2.ui.settings.shapes.ShapeSchemeSettingsRoute
import de.mm20.launcher2.ui.settings.shapes.ShapeSchemeSettingsScreen
import de.mm20.launcher2.ui.settings.shapes.ShapeSchemesSettingsRoute
import de.mm20.launcher2.ui.settings.shapes.ShapeSchemesSettingsScreen
import de.mm20.launcher2.ui.settings.smartspacer.SmartspacerSettingsRoute
import de.mm20.launcher2.ui.settings.smartspacer.SmartspacerSettingsScreen
import de.mm20.launcher2.ui.settings.tags.TagsSettingsRoute
import de.mm20.launcher2.ui.settings.tags.TagsSettingsScreen
import de.mm20.launcher2.ui.settings.tools.ToolsSettingsRoute
import de.mm20.launcher2.ui.settings.tools.ToolsSettingsScreen
import de.mm20.launcher2.ui.settings.transparencies.TransparencySchemeSettingsRoute
import de.mm20.launcher2.ui.settings.transparencies.TransparencySchemeSettingsScreen
import de.mm20.launcher2.ui.settings.transparencies.TransparencySchemesSettingsRoute
import de.mm20.launcher2.ui.settings.transparencies.TransparencySchemesSettingsScreen
import de.mm20.launcher2.ui.settings.typography.TypographiesSettingsRoute
import de.mm20.launcher2.ui.settings.typography.TypographiesSettingsScreen
import de.mm20.launcher2.ui.settings.typography.TypographySettingsRoute
import de.mm20.launcher2.ui.settings.typography.TypographySettingsScreen
import de.mm20.launcher2.ui.settings.unitconverter.UnitConverterHelpSettingsRoute
import de.mm20.launcher2.ui.settings.unitconverter.UnitConverterHelpSettingsScreen
import de.mm20.launcher2.ui.settings.unitconverter.UnitConverterSettingsRoute
import de.mm20.launcher2.ui.settings.unitconverter.UnitConverterSettingsScreen
import de.mm20.launcher2.ui.settings.weather.WeatherIntegrationSettingsRoute
import de.mm20.launcher2.ui.settings.weather.WeatherIntegrationSettingsScreen
import de.mm20.launcher2.ui.settings.webdav.WebDavSettingsRoute
import de.mm20.launcher2.ui.settings.webdav.WebDavSettingsScreen
import de.mm20.launcher2.ui.settings.wikipedia.WikipediaSettingsRoute
import de.mm20.launcher2.ui.settings.wikipedia.WikipediaSettingsScreen
import de.mm20.launcher2.ui.theme.LauncherTheme
import de.mm20.launcher2.ui.theme.wallpaperColorsAsState

class SettingsActivity : BaseActivity() {

    private var initialRoute by mutableStateOf<NavKey?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)

        val newRoute = getStartRoute(intent)
        initialRoute = newRoute

        val entryProvider = entryProvider {
            entry<MainRoute> {
                MainSettingsScreen()
            }
            entry<AppearanceSettingsRoute> {
                AppearanceSettingsScreen()
            }
            entry<ExportThemeSettingsRoute> {
                ExportThemeSettingsScreen()
            }
            entry<ImportThemeSettingsRoute> {
                ImportThemeSettingsScreen(it.fromUri)
            }
            entry<HomescreenSettingsRoute> {
                HomescreenSettingsScreen()
            }
            entry<IconsSettingsRoute> {
                IconsSettingsScreen()
            }
            entry<ColorSchemesSettingsRoute> {
                ColorSchemesSettingsScreen()
            }
            entry<ColorSchemeSettingsRoute> {
                ColorSchemeSettingsScreen(it.id)
            }
            entry<ShapeSchemesSettingsRoute> {
                ShapeSchemesSettingsScreen()
            }
            entry<ShapeSchemeSettingsRoute> {
                ShapeSchemeSettingsScreen(it.id)
            }

            entry<TransparencySchemesSettingsRoute> {
                TransparencySchemesSettingsScreen()
            }
            entry<TransparencySchemeSettingsRoute> {
                TransparencySchemeSettingsScreen(it.id)
            }
            entry<TypographiesSettingsRoute> {
                TypographiesSettingsScreen()
            }
            entry<TypographySettingsRoute> {
                TypographySettingsScreen(it.id)
            }
            entry<SearchSettingsRoute> {
                SearchSettingsScreen()
            }
            entry<GesturesSettingsRoute> {
                GestureSettingsScreen()
            }
            entry<UnitConverterSettingsRoute> {
                UnitConverterSettingsScreen()
            }
            entry<UnitConverterHelpSettingsRoute> {
                UnitConverterHelpSettingsScreen()
            }
            entry<WikipediaSettingsRoute> {
                WikipediaSettingsScreen()
            }
            entry<LocationsSettingsRoute> {
                LocationsSettingsScreen()
            }
            entry<OsmSettingsRoute> {
                OsmSettingsScreen()
            }
            entry<FileSearchSettingsRoute> {
                FileSearchSettingsScreen()
            }
            entry<CalendarSearchSettingsRoute> {
                CalendarSearchSettingsScreen()
            }
            entry<CalendarProviderSettingsRoute> {
                CalendarProviderSettingsScreen(it.providerId)
            }
            entry<SearchActionsSettingsRoute> {
                SearchActionsSettingsScreen()
            }
            entry<HiddenItemsSettingsRoute> {
                HiddenItemsSettingsScreen()
            }
            entry<TagsSettingsRoute> {
                TagsSettingsScreen()
            }
            entry<FilterBarSettingsRoute> {
                FilterBarSettingsScreen()
            }
            entry<WeatherIntegrationSettingsRoute> {
                WeatherIntegrationSettingsScreen()
            }
            entry<ScanSettingsRoute> {
                ScanSettingsScreen()
            }
            entry<LocalSendSettingsRoute> {
                LocalSendSettingsScreen()
            }
            entry<MediaIntegrationSettingsRoute> {
                MediaIntegrationSettingsScreen()
            }
            entry<FavoritesSettingsRoute> {
                FavoritesSettingsScreen()
            }
            entry<AppShortcutsSettingsRoute> {
                AppShortcutsSettingsScreen()
            }
            entry<ContactsSettingsRoute> {
                ContactsSettingsScreen()
            }
            entry<ToolsSettingsRoute> {
                ToolsSettingsScreen()
            }
            entry<IntegrationsSettingsRoute> {
                IntegrationsSettingsScreen()
            }
            entry<WebDavSettingsRoute> {
                WebDavSettingsScreen()
            }
            entry<BreezyWeatherSettingsRoute> {
                BreezyWeatherSettingsScreen()
            }
            entry<PluginsSettingsRoute> {
                PluginsSettingsScreen()
            }
            entry<PluginSettingsRoute> {
                PluginSettingsScreen(it.pluginId)
            }
            entry<AboutSettingsRoute> {
                AboutSettingsScreen()
            }
            entry<BuildInfoSettingsRoute> {
                BuildInfoSettingsScreen()
            }
            entry<EasterEggSettingsRoute> {
                EasterEggSettingsScreen()
            }
            entry<DebugSettingsRoute> {
                DebugSettingsScreen()
            }
            entry<StringNormalizerTestRoute> {
                StringNormalizerTestScreen()
            }
            entry<LocaleSettingsRoute> {
                LocaleSettingsScreen()
            }
            entry<CalendarSettingsRoute> {
                CalendarSettingsScreen()
            }
            entry<CurrencySettingsRoute> {
                CurrencySettingsScreen()
            }
            entry<MeasurementSystemSettingsRoute> {
                MeasurementSystemSettingsScreen()
            }
            entry<BackupSettingsRoute> {
                BackupSettingsScreen()
            }
            entry<CrashReporterRoute> {
                CrashReporterScreen()
            }
            entry<LogRoute> {
                LogScreen()
            }
            entry<CrashReportRoute> {
                CrashReportScreen(it.fileName)
            }
            entry<LicenseRoute> {
                LicenseScreen(it.libraryName)
            }
            entry<AppSearchSettingsRoute> {
                AppSearchSettingsScreen()
            }
            entry<SmartspacerSettingsRoute> {
                SmartspacerSettingsScreen()
            }
            entry<DavSettingsRoute> {
                DavSettingsScreen()
            }
            entry<DavAccountRoute> {
                DavAccountScreen(it.id)
            }
            entry<CalendarSubscriptionRoute> {
                CalendarSubscriptionScreen(it.id)
            }
            entry<AssistantSettingsRoute> {
                AssistantSettingsScreen()
            }
            entry<OpenPgpSettingsRoute> {
                OpenPgpSettingsScreen()
            }
            entry<OpenPgpKeyRoute> {
                OpenPgpKeyScreen(it.fingerprint)
            }
            entry<ShizukuSettingsRoute> {
                ShizukuSettingsScreen()
            }
            entry<AppManagerRoute> {
                AppManagerScreen()
            }
            entry<ManagedAppRoute> {
                ManagedAppScreen(it.name)
            }
            entry<AppPermissionsRoute> {
                AppPermissionsScreen(it.name)
            }
            entry<LightSettingsRoute> {
                if (Build.VERSION.SDK_INT >= 31) LightSettingsScreen()
            }
            entry<LightAppsRoute> {
                LightAppsScreen()
            }
            entry<FolderSyncSettingsRoute> {
                FolderSyncSettingsScreen()
            }
            entry<SyncPairRoute> {
                SyncPairScreen(it.name)
            }
            entry<SyncPairEditRoute> {
                SyncPairEditScreen(it.name)
            }
            entry<SyncJournalRoute> {
                SyncJournalScreen(it.pair)
            }
            entry<NetworkRoute> {
                NetworkScreen()
            }
            entry<NetworkDnsRoute> {
                NetworkDnsScreen()
            }
            entry<NetworkListsRoute> {
                NetworkListsScreen()
            }
            entry<NetworkAppsRoute> {
                NetworkAppsScreen()
            }
            entry<NetworkDomainsRoute> {
                NetworkDomainsScreen()
            }
            entry<NetworkWireGuardRoute> {
                NetworkWireGuardScreen()
            }
            entry<NetworkTunnelRoute> {
                NetworkTunnelScreen(it.id)
            }
            entry<NetworkTunnelTextRoute> {
                NetworkTunnelTextScreen(it.id)
            }
            entry<NetworkActivityRoute> {
                NetworkActivityScreen()
            }
            entry<SyncthingRoute> {
                SyncthingScreen()
            }
            entry<SyncthingSettingsRoute> {
                SyncthingSettingsScreen()
            }
            entry<SyncthingFolderRoute> {
                SyncthingFolderScreen(it.id, it.offer)
            }
            entry<SyncthingDeviceRoute> {
                SyncthingDeviceScreen(it.id, it.offer)
            }
            entry<SyncthingRunConditionsRoute> {
                SyncthingRunConditionsScreen()
            }
            entry<SyncthingConditionsRoute> {
                SyncthingConditionsScreen(it.key, it.name)
            }
            entry<SyncthingOptionsRoute> {
                SyncthingOptionsScreen()
            }
            entry<SyncthingAdvancedRoute> {
                SyncthingAdvancedScreen()
            }
            entry<SyncthingChangesRoute> {
                SyncthingChangesScreen()
            }
            entry<SyncthingLogRoute> {
                SyncthingLogScreen()
            }
            entry<SyncthingWebRoute> {
                SyncthingWebScreen()
            }
            entry<SharesSettingsRoute> {
                SharesSettingsScreen()
            }
            entry<ShareRoute> {
                ShareScreen(it.id)
            }
            entry<AutomationsRoute> {
                AutomationsScreen()
            }
            entry<ExamplesRoute> {
                ExamplesScreen()
            }
            entry<AutomationRoute> {
                AutomationScreen(it.id)
            }
            entry<AddPartRoute> {
                AddPartScreen(it.id, it.part)
            }
            entry<PartRoute> {
                PartScreen(it)
            }
            entry<VariablesRoute> {
                VariablesScreen()
            }
            entry<AutomationLogRoute> {
                AutomationLogScreen(it.id)
            }
            entry<NtfySettingsRoute> {
                NtfySettingsScreen()
            }
            entry<NtfyTopicRoute> {
                NtfyTopicScreen(it.id)
            }
            entry<NtfyTopicSettingsRoute> {
                NtfyTopicSettingsScreen(it.id)
            }
            entry<FeedSettingsRoute> {
                FeedSettingsScreen()
            }
            entry<SubscriptionsRoute> {
                SubscriptionsScreen()
            }
            entry<SubscriptionRoute> {
                SubscriptionScreen(it.url)
            }
        }


        setContent {
            val backStack = rememberNavBackStack(MainRoute)

            LaunchedEffect(initialRoute) {
                if (initialRoute != null) {
                    backStack.clear()
                    backStack.add(initialRoute!!)
                }
            }

            val wallpaperColors by wallpaperColorsAsState()
            CompositionLocalProvider(
                LocalWallpaperColors provides wallpaperColors,
                LocalBackStack provides backStack,
            ) {
                ProvideCompositionLocals {
                    LauncherTheme {
                        val isDarkTheme = LocalDarkTheme.current
                        val lifecycleOwner = LocalLifecycleOwner.current
                        val activity = LocalActivity.current
                        val view = LocalView.current
                        LaunchedEffect(isDarkTheme) {
                            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                                val insetsController =
                                    WindowInsetsControllerCompat(activity!!.window, view)
                                insetsController.isAppearanceLightStatusBars = !isDarkTheme
                                insetsController.isAppearanceLightNavigationBars = !isDarkTheme
                            }
                        }

                        OverlayHost(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            val density = LocalDensity.current
                            val scrim = HorizontalSharedAxisNavigationTransitions.scrimColor
                            // A page opened from outside, as by a notification, is the only one: when it
                            // closes itself nothing is left to show, and NavDisplay does not take that.
                            if (backStack.isEmpty()) {
                                LaunchedEffect(Unit) { activity?.finish() }
                                return@OverlayHost
                            }
                            NavDisplay(
                                backStack = backStack,
                                onBack = { backStack.removeLastOrNull() },
                                entryProvider = entryProvider,
                                transitionSpec = {
                                    HorizontalSharedAxisNavigationTransitions.forwardTransform()
                                },
                                popTransitionSpec = {
                                    HorizontalSharedAxisNavigationTransitions.backwardTransform()
                                },
                                predictivePopTransformSpec = {
                                    HorizontalSharedAxisNavigationTransitions.predictiveBackTransform(
                                        it,
                                        density,
                                        scrim
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newRoute = getStartRoute(intent)
        initialRoute = newRoute
    }

    private fun getStartRoute(intent: Intent): NavKey? {
        if (intent.action == DavAuthenticatorService.ACTION_SETTINGS) return DavSettingsRoute
        if (intent.action == TileService.ACTION_QS_TILE_PREFERENCES) return startOfTile(intent)
        val routeName = intent.getStringExtra(EXTRA_ROUTE) ?: return null
        return when (routeName) {
            ROUTE_WEATHER_INTEGRATION -> WeatherIntegrationSettingsRoute
            ROUTE_MEDIA_INTEGRATION -> MediaIntegrationSettingsRoute
            ROUTE_LOCALSEND -> LocalSendSettingsRoute
            ROUTE_FOLDER_SYNC -> FolderSyncSettingsRoute
            ROUTE_WEBDAV -> WebDavSettingsRoute
            ROUTE_SHARES -> SharesSettingsRoute
            ROUTE_SYNC_ACTIVITY -> SyncJournalRoute()
            ROUTE_SYNC_PAIR -> SyncPairRoute(intent.getStringExtra(EXTRA_KEY).orEmpty())
            Network.ROUTE -> NetworkRoute
            ROUTE_MANAGED_APP -> ManagedAppRoute(intent.getStringExtra(EXTRA_KEY).orEmpty())
            SyncthingScreens.ROUTE -> SyncthingRoute
            SyncthingScreens.ROUTE_LOG -> SyncthingLogRoute
            SyncthingScreens.ROUTE_CHANGES -> SyncthingChangesRoute
            SyncthingScreens.ROUTE_DEVICE -> SyncthingDeviceRoute(offer = intent.getStringExtra(EXTRA_KEY))
            SyncthingScreens.ROUTE_FOLDER -> SyncthingFolderRoute(offer = intent.getStringExtra(EXTRA_KEY))
            ROUTE_OPENPGP -> OpenPgpSettingsRoute
            ROUTE_OPENPGP_KEY -> OpenPgpKeyRoute(intent.getStringExtra(EXTRA_KEY).orEmpty())
            ROUTE_FEED -> FeedSettingsRoute
            AutomationsScreens.ROUTE -> AutomationsRoute
            AutomationsScreens.ROUTE_ONE -> AutomationRoute(intent.getStringExtra(EXTRA_KEY).orEmpty())
            NtfyScreens.ROUTE -> NtfySettingsRoute
            NtfyScreens.ROUTE_TOPIC -> NtfyTopicRoute(intent.getStringExtra(EXTRA_KEY).orEmpty())
            ROUTE_SUBSCRIPTIONS -> SubscriptionsRoute
            ROUTE_SEARCH_ACTIONS -> SearchActionsSettingsRoute
            ROUTE_HIDDEN_ITEMS -> HiddenItemsSettingsRoute
            ROUTE_CRASH_REPORT if (intent.hasExtra(EXTRA_CRASH_REPORT_PATH)) -> {
                CrashReportRoute(intent.getStringExtra(EXTRA_CRASH_REPORT_PATH)!!)
            }

            else -> null
        }
    }

    /** Where a long press on one of the tiles in Android's quick settings leads. */
    private fun startOfTile(intent: Intent): NavKey {
        val tile = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
        return if (tile?.className == NetworkTile::class.java.name) NetworkRoute else ScanSettingsRoute
    }

    companion object {
        const val EXTRA_ROUTE = "de.mm20.launcher2.settings.ROUTE"
        const val ROUTE_WEATHER_INTEGRATION = "settings/integrations/weather"
        const val ROUTE_MEDIA_INTEGRATION = "settings/integrations/media"
        const val ROUTE_OPENPGP = "settings/integrations/openpgp"
        const val ROUTE_OPENPGP_KEY = "settings/integrations/openpgp/key"
        const val EXTRA_KEY = "key"
        /** An app's page in the app manager; [EXTRA_KEY] is its package. */
        const val ROUTE_MANAGED_APP = "settings/integrations/appmanager/app"
        const val ROUTE_FEED = "settings/integrations/feed"
        const val ROUTE_SUBSCRIPTIONS = "settings/integrations/feed/subscriptions"
        const val ROUTE_LOCALSEND = "settings/integrations/localsend"
        const val ROUTE_FOLDER_SYNC = FolderSyncScreens.ROUTE
        const val ROUTE_SYNC_PAIR = FolderSyncScreens.ROUTE_PAIR
        const val ROUTE_SYNC_ACTIVITY = FolderSyncScreens.ROUTE_ACTIVITY
        /** The two that Files leads to, besides folder sync (docs/integrations.md). */
        const val ROUTE_WEBDAV = "settings/integrations/webdav"
        const val ROUTE_SHARES = "settings/integrations/shares"
        const val ROUTE_SEARCH_ACTIONS = "settings/search/searchactions"
        const val ROUTE_HIDDEN_ITEMS = "settings/search/hiddenitems"
        const val ROUTE_CRASH_REPORT = "settings/debug/crashreport"
        const val EXTRA_CRASH_REPORT_PATH = "crash_report_path"
    }
}
