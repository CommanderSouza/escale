// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.companion

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.settings.network.bytes
import de.mm20.launcher2.ui.settings.network.networkIntent
import de.mm20.launcher2.ui.settings.network.number
import de.mm20.launcher2.ui.settings.network.tunnelStatus
import local.escale.network.Network
import local.escale.network.NetworkConfig
import local.escale.network.NetworkState
import local.escale.network.Phase
import local.escale.network.Summary
import org.koin.compose.koinInject

@Composable
internal fun NetworkContent() {
    val context = LocalContext.current
    val network: Network = koinInject()
    val enabled by network.enabled.collectAsStateWithLifecycle()
    val config by network.config.collectAsStateWithLifecycle()
    val state by network.state.collectAsStateWithLifecycle(NetworkState())
    LaunchedEffect(Unit) { network.look() }
    val open = { context.tryStartActivity(networkIntent(context)); Unit }
    NetworkStats(
        enabled, config, state, onOpen = open,
        // Android's question for a VPN is asked on the page.
        onEnable = { on -> if (on && network.permission() != null) open() else network.setEnabled(on) },
    )
}

@Composable
internal fun NetworkStats(enabled: Boolean, config: NetworkConfig, state: NetworkState, onOpen: () -> Unit, onEnable: (Boolean) -> Unit) {
    val context = LocalContext.current
    Header(stringResource(R.string.network_name)) { Switch(checked = enabled, onCheckedChange = onEnable, modifier = Modifier.padding(end = 8.dp)) }
    if (!enabled) return Tile(onClick = onOpen) { Hint(stringResource(R.string.network_widget_off)) }
    if (state.phase != Phase.On) return Tile(onClick = onOpen) { Hint(stringResource(R.string.network_starting)) }
    val now = remember(config, state) { Summary(config, state) }
    Tile(onClick = onOpen) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Figure(number(state.questions), stringResource(R.string.network_widget_questions), Modifier.weight(1f))
            Figure(number(state.blocked), stringResource(R.string.network_widget_blocked, now.blockedShare), Modifier.weight(1f))
            // Without the seconds, which would only make it restless.
            val minutes = (System.currentTimeMillis() - state.since).coerceAtLeast(0) / DateUtils.MINUTE_IN_MILLIS
            Figure(stringResource(R.string.network_widget_time, minutes / 60, minutes % 60), stringResource(R.string.network_widget_on), Modifier.weight(1f))
        }
    }
    Tile(onClick = onOpen) {
        Line(
            R.drawable.language_24px, now.dns ?: stringResource(R.string.network_dns_automatic),
            stringResource(if (state.dnsWorks == false) R.string.network_dns_no_answer else R.string.network_dns), bad = state.dnsWorks == false,
        )
        for (tunnel in config.tunnels.filter { it.enabled }) {
            val stat = state.tunnels.firstOrNull { it.id == tunnel.id }
            val traffic = stat?.takeIf { !it.paused && it.error.isEmpty() }?.let { stringResource(R.string.network_tunnel_traffic, bytes(context, it.received), bytes(context, it.sent)) }
            Line(R.drawable.key_24px, tunnel.name, listOfNotNull(tunnelStatus(tunnel, true, state), traffic).joinToString("\n"), bad = stat?.error?.isNotEmpty() == true)
        }
    }
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier) = Column(modifier) {
    Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
}

@Composable
private fun Line(@DrawableRes icon: Int, title: String, detail: String, bad: Boolean) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    val color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Icon(painterResource(icon), contentDescription = null, tint = color)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = if (bad) color else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
