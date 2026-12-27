// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.PreferenceWithSwitch
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.scan.ScanActivity
import de.mm20.launcher2.ui.settings.feed.Confirm
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import de.mm20.launcher2.ui.settings.syncthing.Field
import de.mm20.launcher2.ui.settings.syncthing.FieldRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.network.Network
import local.escale.network.NetworkState
import local.escale.network.Tunnel
import local.escale.network.TunnelFile
import local.escale.network.WireGuardConfig
import local.escale.network.WireGuardError
import org.koin.compose.koinInject
import java.io.IOException

@Serializable
data object NetworkWireGuardRoute : NavKey

@Serializable
data class NetworkTunnelRoute(val id: Int) : NavKey

/** Writes a tunnel's configuration by hand; a new one without [id]. */
@Serializable
data class NetworkTunnelTextRoute(val id: Int? = null) : NavKey

@Composable
fun NetworkWireGuardScreen() {
    val context = LocalContext.current
    val backStack = LocalBackStack.current
    val scope = rememberCoroutineScope()
    val network: Network = koinInject()
    val config by network.config.collectAsStateWithLifecycle()
    val enabled by network.enabled.collectAsStateWithLifecycle()
    val state by network.state.collectAsStateWithLifecycle(NetworkState())
    var refused by remember { mutableStateOf<String?>(null) }

    /** Adds those that are fine and not there yet, and tells what is wrong with the others. */
    fun add(found: List<Pair<String?, String>>) {
        val (good, bad) = found.map { (name, text) -> Triple(name ?: context.getString(R.string.network_tunnel_new), text, problem(context, text)) }.partition { it.third == null }
        refused = when {
            found.isEmpty() -> context.getString(R.string.network_wg_not_wireguard)
            found.size == 1 -> bad.firstOrNull()?.third
            else -> bad.joinToString("\n") { (name, _, problem) -> "$name: $problem" }.ifEmpty { null }
        }
        val added = good.map { (name, text) -> network.config.value.tunnels.find { it.name == name && it.config == text }?.id ?: network.addTunnel(name, text) }
        if (found.size == 1) added.firstOrNull()?.let { backStack.add(NetworkTunnelRoute(it)) }
    }

    val file = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val read = withContext(Dispatchers.IO) { readFile(context, uri) }
            if (read == null) refused = context.getString(R.string.network_tunnel_unreadable) else add(read)
        }
    }
    val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringExtra("SCAN_RESULT")
        if (result.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) add(listOf(null to text))
    }
    WireGuardTunnels(
        config.tunnels, enabled, state, refused,
        onSwitch = { tunnel, on -> network.changeTunnel(tunnel.id) { it.copy(enabled = on) } },
        onOpen = { backStack.add(NetworkTunnelRoute(it.id)) },
        onFile = { file.launch("*/*") },
        onScan = { scan.launch(Intent(context, ScanActivity::class.java).setAction("com.google.zxing.client.android.SCAN")) },
        onWrite = { backStack.add(NetworkTunnelTextRoute()) },
    )
}

@Composable
internal fun WireGuardTunnels(
    tunnels: List<Tunnel>, protecting: Boolean, state: NetworkState, refused: String?,
    onSwitch: (Tunnel, Boolean) -> Unit, onOpen: (Tunnel) -> Unit, onFile: () -> Unit, onScan: () -> Unit, onWrite: () -> Unit,
) = PreferenceScreen(title = stringResource(R.string.network_wireguard)) {
    if (tunnels.isEmpty()) item { Explanation(stringResource(R.string.network_wireguard_empty)) }
    else item {
        PreferenceCategory {
            for (tunnel in tunnels) PreferenceWithSwitch(
                title = tunnel.name, summary = tunnelStatus(tunnel, protecting, state), onClick = { onOpen(tunnel) },
                switchValue = tunnel.enabled, onSwitchChanged = { onSwitch(tunnel, it) },
            )
        }
    }
    if (tunnels.any { it.enabled } && !protecting) item { Explanation(stringResource(R.string.network_wireguard_off)) }
    item {
        PreferenceCategory(stringResource(R.string.network_tunnel_add)) {
            Preference(title = stringResource(R.string.network_tunnel_file), summary = stringResource(R.string.network_tunnel_file_summary), icon = R.drawable.description_24px, onClick = onFile)
            Preference(title = stringResource(R.string.network_tunnel_scan), icon = R.drawable.qr_code_scanner_24px, onClick = onScan)
            Preference(title = stringResource(R.string.network_tunnel_write), icon = R.drawable.edit_24px, onClick = onWrite)
        }
    }
    if (refused != null) item { Text(refused, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
}

/** The tunnels in a file. */
private fun readFile(context: Context, uri: Uri): List<Pair<String?, String>>? = try {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
    context.contentResolver.openInputStream(uri)?.use { TunnelFile.read(name, it) }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
}

/** What is wrong with a configuration, or null. */
internal fun problem(context: Context, text: String): String? = try {
    WireGuardConfig.parse(text)
    null
} catch (error: WireGuardError) {
    context.getString(
        when (error.reason) {
            WireGuardError.Reason.NotWireGuard -> R.string.network_wg_not_wireguard
            WireGuardError.Reason.UnknownLine -> R.string.network_wg_unknown_line
            WireGuardError.Reason.BadKey -> R.string.network_wg_bad_key
            WireGuardError.Reason.BadAddress -> R.string.network_wg_bad_address
            WireGuardError.Reason.BadEndpoint -> R.string.network_wg_bad_endpoint
            WireGuardError.Reason.BadNumber -> R.string.network_wg_bad_number
            WireGuardError.Reason.NoPrivateKey -> R.string.network_wg_no_private_key
            WireGuardError.Reason.NoAddress -> R.string.network_wg_no_address
            WireGuardError.Reason.NoPeer -> R.string.network_wg_no_peer
            WireGuardError.Reason.NoPublicKey -> R.string.network_wg_no_public_key
        },
        error.line,
    )
}

// ---------------------------------------------------------------- one tunnel

@Composable
fun NetworkTunnelScreen(id: Int) {
    val backStack = LocalBackStack.current
    val network: Network = koinInject()
    val config by network.config.collectAsStateWithLifecycle()
    val enabled by network.enabled.collectAsStateWithLifecycle()
    val state by network.state.collectAsStateWithLifecycle(NetworkState())
    val tunnel = config.tunnels.firstOrNull { it.id == id } ?: return
    TunnelPage(
        tunnel, enabled, state, automaticDns = config.dns.isBlank(),
        onSwitch = { on -> network.changeTunnel(id) { it.copy(enabled = on) } },
        onEdit = { backStack.add(NetworkTunnelTextRoute(id)) },
        onRemove = {
            backStack.removeLastOrNull()
            network.change { all -> all.copy(tunnels = all.tunnels.filter { it.id != id }) }
        },
    )
}

@Composable
internal fun TunnelPage(
    tunnel: Tunnel, protecting: Boolean, state: NetworkState, automaticDns: Boolean, onSwitch: (Boolean) -> Unit, onEdit: () -> Unit, onRemove: () -> Unit,
) {
    val context = LocalContext.current
    var removing by remember { mutableStateOf(false) }
    val config = remember(tunnel.config) { runCatching { WireGuardConfig.parse(tunnel.config) }.getOrNull() }
    val now = state.tunnels.firstOrNull { it.id == tunnel.id }
    PreferenceScreen(title = tunnel.name) {
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.network_tunnel_use), icon = R.drawable.key_24px, summary = tunnelStatus(tunnel, protecting, state),
                    value = tunnel.enabled, onValueChanged = onSwitch,
                )
                if (now != null && !now.paused && tunnel.enabled) Preference(
                    title = stringResource(R.string.network_tunnel_traffic_title),
                    summary = stringResource(R.string.network_tunnel_traffic, bytes(context, now.received), bytes(context, now.sent)), iconPadding = true,
                )
            }
        }
        if (tunnel.enabled && !protecting) item { Explanation(stringResource(R.string.network_wireguard_off)) }
        if (config != null) item {
            PreferenceCategory(stringResource(R.string.network_tunnel_details)) {
                if (config.isFull) Preference(title = stringResource(R.string.network_tunnel_everything))
                else Preference(title = stringResource(R.string.network_tunnel_networks), summary = config.allowedIps.joinToString(", "))
                val servers = config.peers.mapNotNull { it.endpoint }
                if (servers.isNotEmpty()) Preference(title = stringResource(R.string.network_tunnel_server), summary = servers.joinToString(", "))
                if (config.dns.isNotEmpty()) {
                    val dns = config.dns.joinToString(", ") { it.hostAddress.orEmpty() }
                    Preference(
                        title = stringResource(R.string.network_tunnel_dns),
                        summary = if (automaticDns) dns else stringResource(R.string.network_tunnel_dns_used, dns),
                    )
                }
                if (config.forSomeApps) Preference(
                    title = stringResource(R.string.network_tunnel_some_apps), summary = (config.includedApps + config.excludedApps).joinToString(", "),
                )
            }
        }
        item {
            PreferenceCategory {
                Preference(title = stringResource(R.string.network_tunnel_edit), icon = R.drawable.edit_24px, onClick = onEdit)
                Preference(title = stringResource(R.string.network_tunnel_delete), icon = R.drawable.delete_24px, onClick = { removing = true })
            }
        }
    }
    if (removing) Confirm(
        stringResource(R.string.network_tunnel_remove), stringResource(R.string.network_tunnel_remove_text), onDismiss = { removing = false }, onConfirm = onRemove,
    )
}

// ---------------------------------------------------------------- its text

@Composable
fun NetworkTunnelTextScreen(id: Int?) {
    val context = LocalContext.current
    val backStack = LocalBackStack.current
    val network: Network = koinInject()
    val old = remember { network.config.value.tunnels.firstOrNull { it.id == id } }
    TunnelText(old?.name ?: stringResource(R.string.network_tunnel_new), old?.config.orEmpty(), onLeave = { backStack.removeLastOrNull() }) { name, text ->
        val wrong = problem(context, text)
        if (wrong == null) {
            backStack.removeLastOrNull()
            if (old != null) network.changeTunnel(old.id) { it.copy(name = name, config = text) }
            else backStack.add(NetworkTunnelRoute(network.addTunnel(name, text)))
        }
        wrong
    }
}

/** The text holds a private key, so it is neither saved with the screen's state nor learnt by the keyboard. */
@Composable
internal fun TunnelText(oldName: String, oldText: String, onLeave: () -> Unit, onSave: (String, String) -> String?) {
    var name by remember { mutableStateOf(oldName) }
    var text by remember { mutableStateOf(oldText) }
    var wrong by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val changed = name != oldName || text != oldText
    BackHandler(enabled = changed) { leaving = true }
    PreferenceScreen(
        title = { Text(oldName) },
        topBarActions = {
            TextButton(enabled = changed && name.isNotBlank() && text.isNotBlank(), onClick = { wrong = onSave(name.trim(), text) }) {
                Text(stringResource(R.string.network_tunnel_save))
            }
        },
        onBack = { if (changed) leaving = true else onLeave() },
    ) {
        item {
            PreferenceCategory {
                Field(stringResource(R.string.network_tunnel_name), name, { name = it })
                FieldRow {
                    OutlinedTextField(
                        text, { text = it; wrong = null }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.network_tunnel_config)) },
                        minLines = 12, isError = wrong != null, supportingText = wrong?.let { { Text(it) } },
                        placeholder = { Text(EXAMPLE, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)) },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        keyboardOptions = plainKeyboard,
                    )
                }
            }
        }
    }
    if (leaving) Confirm(stringResource(R.string.network_tunnel_discard), stringResource(R.string.network_tunnel_discard_text), { leaving = false }, onLeave)
}

private val plainKeyboard = KeyboardOptions(
    autoCorrectEnabled = false, keyboardType = KeyboardType.Password,
)

private const val EXAMPLE = "[Interface]\nPrivateKey = \nAddress = 10.0.0.2/32\n\n[Peer]\nPublicKey = \nEndpoint = vpn.example.com:51820\nAllowedIPs = 0.0.0.0/0, ::/0"
