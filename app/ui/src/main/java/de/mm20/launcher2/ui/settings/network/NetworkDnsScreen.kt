// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import kotlinx.serialization.Serializable
import local.escale.network.DnsServer
import local.escale.network.KnownDnsServers
import local.escale.network.Network
import org.koin.compose.koinInject

@Serializable
data object NetworkDnsRoute : NavKey

@Composable
fun NetworkDnsScreen() {
    val network: Network = koinInject()
    val config by network.config.collectAsStateWithLifecycle()
    DnsChoice(config.dns) { address -> network.change { it.copy(dns = address) } }
}

@Composable
internal fun DnsChoice(chosen: String, onChoose: (String) -> Unit) {
    val context = LocalContext.current
    val known = KnownDnsServers.any { it.address == chosen }
    var typing by remember { mutableStateOf(false) }
    PreferenceScreen(title = stringResource(R.string.network_dns)) {
        item {
            PreferenceCategory {
                ChoiceRow(stringResource(R.string.network_dns_automatic), stringResource(R.string.network_dns_automatic_summary), chosen.isBlank()) { onChoose("") }
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.network_dns_known)) {
                for (server in KnownDnsServers) ChoiceRow(server.name, server.address, server.address == chosen) { onChoose(server.address) }
            }
        }
        item {
            val own = chosen.takeIf { it.isNotBlank() && !known }
            PreferenceCategory {
                ChoiceRow(stringResource(R.string.network_dns_other), own ?: stringResource(R.string.network_dns_other_summary), own != null) { typing = true }
            }
        }
        item { Explanation(stringResource(R.string.network_dns_note)) }
    }
    if (typing) AddressDialog(
        stringResource(R.string.network_dns_other), if (known) "" else chosen, null, stringResource(R.string.network_dns_other_summary), { typing = false },
    ) { address ->
        if (DnsServer.parse(address) == null) return@AddressDialog context.getString(R.string.network_dns_invalid)
        onChoose(address)
        null
    }
}
