// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

/** What protection uses right now, in as few words as a widget or a tile has room for. */
class Summary(config: NetworkConfig, state: NetworkState) {
    /** The tunnels in use, without those that wait for another network. */
    val tunnels: List<Tunnel> = config.tunnels.filter { tunnel -> tunnel.enabled && state.tunnels.none { it.id == tunnel.id && it.paused } }

    /** The name of the DNS server; null when the network's own answers. */
    val dns: String? = if (config.dns.isNotBlank()) dnsName(config.dns) else {
        val active = tunnels.mapNotNull { runCatching { ActiveTunnel(it.id, it.name, WireGuardConfig.parse(it.config)) }.getOrNull() }
        Policy(config, tunnels = active).tunnelWithDns?.name
    }

    /** Blocked questions among a hundred. */
    val blockedShare = if (state.questions == 0L) 0 else (state.blocked * 100 / state.questions).toInt()

    private fun dnsName(address: String) = KnownDnsServers.firstOrNull { it.address == address }?.name
        ?: address.substringAfter("://").substringBefore('/')
}
