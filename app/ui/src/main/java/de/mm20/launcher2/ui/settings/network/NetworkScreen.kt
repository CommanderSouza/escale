// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.Banner
import de.mm20.launcher2.ui.component.MissingPermissionBanner
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.syncthing.open
import de.mm20.launcher2.ui.settings.syncthing.toast
import kotlinx.serialization.Serializable
import local.escale.network.KnownDnsServers
import local.escale.network.ListState
import local.escale.network.Network
import local.escale.network.NetworkConfig
import local.escale.network.NetworkState
import local.escale.network.Phase
import local.escale.network.Problem
import org.koin.compose.koinInject

@Serializable
data object NetworkRoute : NavKey

private const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/network.md"

/** What the main screen shows. */
internal data class NetworkOverview(
    val enabled: Boolean = false,
    val config: NetworkConfig = NetworkConfig(),
    val state: NetworkState = NetworkState(),
    val lists: Map<String, ListState> = emptyMap(),
    val problem: Problem? = null,
    /** Android 17 asks before an app may reach the local network. */
    val localNetwork: Boolean = true,
)

@Composable
fun NetworkScreen() {
    val context = LocalContext.current
    val backStack = LocalBackStack.current
    val network: Network = koinInject()
    val enabled by network.enabled.collectAsStateWithLifecycle()
    val config by network.config.collectAsStateWithLifecycle()
    val lists by network.listStates.collectAsStateWithLifecycle()
    val state by network.state.collectAsStateWithLifecycle(NetworkState())
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        network.look()
        tick++
        onPauseOrDispose {}
    }
    val localNetwork = remember(tick) { granted(context, 37, Manifest.permission.ACCESS_LOCAL_NETWORK) }
    val askLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val turnOn = {
        network.setEnabled(true)
        if (!granted(context, 33, Manifest.permission.POST_NOTIFICATIONS)) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val askVpn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (network.permission() == null) turnOn() else toast(context, R.string.network_no_permission)
    }
    NetworkMain(
        NetworkOverview(enabled, config, state, lists, remember(enabled, tick) { network.problem }, localNetwork),
        onEnable = { on ->
            val question = if (on) network.permission() else null
            when {
                !on -> network.setEnabled(false)
                question != null -> askVpn.launch(question)
                else -> turnOn()
            }
        },
        onSkipLocal = { on -> network.change { it.copy(skipLocal = on) } },
        onLocalNetwork = { askLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) },
        onSettings = { open(context, Intent(it)) },
        onOpen = { backStack.add(it) },
    )
}

@RequiresApi(33)
private fun addTile(context: Context) = context.getSystemService(StatusBarManager::class.java).requestAddTileService(
    ComponentName(context, NetworkTile::class.java), context.getString(R.string.network_tile), Icon.createWithResource(context, R.drawable.security_24px), context.mainExecutor,
) {}

private fun granted(context: Context, since: Int, permission: String) =
    Build.VERSION.SDK_INT < since || context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun NetworkMain(
    now: NetworkOverview, onEnable: (Boolean) -> Unit, onSkipLocal: (Boolean) -> Unit, onLocalNetwork: () -> Unit,
    onSettings: (String) -> Unit, onOpen: (NavKey) -> Unit,
) = PreferenceScreen(title = stringResource(R.string.network_name), helpUrl = HELP) {
    val warnings = buildList<@Composable () -> Unit> {
        if (now.problem != null && !now.enabled) add { Banner(text = stringResource(now.problem.text), icon = R.drawable.warning_24px) }
        if (now.state.privateDns) add {
            Banner(text = stringResource(R.string.network_private_dns), icon = R.drawable.warning_24px, primaryAction = {
                Button(shape = MaterialTheme.shapes.medium, onClick = { onSettings(Settings.ACTION_WIRELESS_SETTINGS) }) { Text(stringResource(R.string.network_open_settings)) }
            })
        }
        if (now.state.lockdown) add { Banner(text = stringResource(R.string.network_lockdown), icon = R.drawable.info_24px) }
        if (now.enabled && !now.localNetwork) add {
            MissingPermissionBanner(text = stringResource(R.string.network_local_permission), onClick = onLocalNetwork)
        }
    }
    items(warnings.size) { warnings[it]() }
    item {
        PreferenceCategory {
            SwitchPreference(
                title = stringResource(R.string.network_enable), icon = R.drawable.security_24px, summary = status(now),
                value = now.enabled, onValueChanged = onEnable,
            )
        }
    }
    item {
        PreferenceCategory(stringResource(R.string.network_category_rules)) {
            Preference(
                title = stringResource(R.string.network_dns), icon = R.drawable.language_24px, summary = dnsName(now.config.dns),
                onClick = { onOpen(NetworkDnsRoute) },
            )
            Preference(
                title = stringResource(R.string.network_lists), icon = R.drawable.filter_alt_24px, summary = listsSummary(now),
                onClick = { onOpen(NetworkListsRoute) },
            )
            val rules = now.config.apps.size
            Preference(
                title = stringResource(R.string.network_apps), icon = R.drawable.apps_24px,
                summary = if (rules == 0) stringResource(R.string.network_apps_none) else pluralStringResource(R.plurals.network_apps_rules, rules, rules),
                onClick = { onOpen(NetworkAppsRoute) },
            )
            val (through, blocked) = now.config.domains.values.partition { it }
            Preference(
                title = stringResource(R.string.network_domains), icon = R.drawable.rule_settings_24px,
                summary = if (now.config.domains.isEmpty()) stringResource(R.string.network_domains_none)
                else stringResource(R.string.network_domains_summary, blocked.size, through.size),
                onClick = { onOpen(NetworkDomainsRoute) },
            )
            SwitchPreference(
                title = stringResource(R.string.network_skip_local), icon = R.drawable.lan_24px, summary = stringResource(R.string.network_skip_local_summary),
                value = now.config.skipLocal, onValueChanged = onSkipLocal,
            )
        }
    }
    item {
        PreferenceCategory(stringResource(R.string.network_category_vpn)) {
            val on = now.config.tunnels.filter { it.enabled }
            Preference(
                title = stringResource(R.string.network_wireguard), icon = R.drawable.key_24px,
                summary = when {
                    now.config.tunnels.isEmpty() -> stringResource(R.string.network_wireguard_none)
                    on.isEmpty() -> stringResource(R.string.network_tunnel_off)
                    else -> on.map { "${it.name}: ${tunnelStatus(it, now.enabled, now.state)}" }.joinToString("\n")
                },
                onClick = { onOpen(NetworkWireGuardRoute) },
            )
            Preference(
                title = stringResource(R.string.network_always_on), icon = R.drawable.settings_24px, summary = stringResource(R.string.network_always_on_summary),
                onClick = { onSettings(Settings.ACTION_VPN_SETTINGS) },
            )
        }
    }
    if (Build.VERSION.SDK_INT >= 33) item {
        val context = LocalContext.current
        PreferenceCategory {
            Preference(
                title = stringResource(R.string.scan_tile), icon = R.drawable.tune_24px, summary = stringResource(R.string.network_tile_summary),
                onClick = { addTile(context) },
            )
        }
    }
    item {
        PreferenceCategory {
            Preference(
                title = stringResource(R.string.network_activity), icon = R.drawable.history_24px, summary = stringResource(R.string.network_activity_summary),
                onClick = { onOpen(NetworkActivityRoute) },
            )
        }
    }
}

@Composable
private fun status(now: NetworkOverview): String = when {
    !now.enabled -> stringResource(R.string.network_enable_summary)
    now.state.phase == Phase.Starting -> stringResource(R.string.network_starting)
    now.state.phase != Phase.On -> stringResource(R.string.network_not_running)
    now.state.dnsWorks == false -> stringResource(R.string.network_dns_silent)
    else -> stringResource(R.string.network_on, number(now.state.questions), number(now.state.blocked))
}

@Composable
private fun dnsName(address: String) =
    if (address.isBlank()) stringResource(R.string.network_dns_automatic)
    else KnownDnsServers.firstOrNull { it.address == address }?.name ?: address

@Composable
private fun listsSummary(now: NetworkOverview): String {
    val on = now.config.lists.filter { it.enabled }
    if (on.isEmpty()) return stringResource(R.string.network_lists_none)
    return on.joinToString(", ") { it.name }
}
