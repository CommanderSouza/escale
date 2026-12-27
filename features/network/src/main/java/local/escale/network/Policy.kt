// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import java.net.InetAddress

/** Why something was blocked. */
enum class Reason {
    /** The app has no access at all, or none away from Wi-Fi. */
    App, Mobile,

    /** The user blocked the domain. */
    Domain,

    /** A list has the domain. */
    List,

    /** A tunnel takes all of the app's traffic but not this kind, IPv6 most of the time. */
    Tunnel,
}

/** What happens to a connection or a DNS question. */
sealed interface Verdict {
    /** [tunnel] is the WireGuard tunnel it goes through, null for none. */
    data class Allow(val tunnel: Int? = null) : Verdict
    data class Block(val reason: Reason, val list: String? = null) : Verdict
}

/** A tunnel that is on, read. */
class ActiveTunnel(val id: Int, val name: String, val config: WireGuardConfig)

/** A list that is on, ready to search. */
class ActiveList(val name: String, val list: BlockList)

/** Decides, from the user's choices alone. Everything here is called from the engine's threads. */
class Policy(val config: NetworkConfig, val lists: List<ActiveList> = emptyList(), val tunnels: List<ActiveTunnel> = emptyList()) {
    /** The tunnel that takes everything from every app, which DNS then has to go through as well. */
    private val full = tunnels.firstOrNull { it.config.isFull && !it.config.forSomeApps }

    /** The tunnel whose own DNS servers answer, as in the official app, when the user chose no server. */
    val tunnelWithDns = if (config.dns.isNotBlank()) null else (listOfNotNull(full) + tunnels).firstOrNull { it.config.dns.isNotEmpty() }

    /** The tunnel to ask the user's own DNS server through. */
    val tunnelForDns = if (config.dns.isBlank()) null else full

    /** Which of the VPN's routes are for tunnels. */
    val tunnelRoutes = tunnels.flatMap { it.config.allowedIps }

    /** The tunnels to the network on which the phone has [addresses]. */
    fun leadingTo(addresses: Collection<InetAddress>): Set<Int> = tunnels.filter { it.config.leadsTo(addresses) }.map { it.id }.toSet()

    fun without(paused: Set<Int>) = if (paused.isEmpty()) this else Policy(config, lists, tunnels.filter { it.id !in paused })

    val leftOut = config.apps.filterValues { it == AppRule.LeftOut }.keys

    fun question(name: String): Verdict = when (Domains.rule(config.domains, name)) {
        true -> Verdict.Allow()
        false -> Verdict.Block(Reason.Domain)
        null -> lists.firstOrNull { it.list.blocks(name) }?.let { Verdict.Block(Reason.List, it.name) } ?: Verdict.Allow()
    }

    /**
     * An answer that only leads on to other names: trackers hide behind a name of the site itself.
     * A name the user let through stays let through.
     */
    fun aliases(name: String, targets: List<String>): Verdict {
        if (Domains.rule(config.domains, name) == true) return Verdict.Allow()
        return targets.asSequence().map(::question).firstOrNull { it is Verdict.Block } ?: Verdict.Allow()
    }

    /**
     * A new connection. [packages] are the apps that share the owner's ID, none when Android does not
     * tell who it is. [names] are the domains that led to [to]; several sites can share an address, so
     * it is only blocked when all of them are.
     */
    fun connection(packages: List<String>, to: InetAddress, names: List<String>, onWifi: Boolean): Verdict {
        val rules = packages.mapNotNull { config.apps[it] }
        if (AppRule.Blocked in rules) return Verdict.Block(Reason.App)
        // Android ignores this list while it blocks everything outside the VPN: then they pass here.
        if (AppRule.LeftOut in rules) return Verdict.Allow()
        if (AppRule.WifiOnly in rules && !onWifi) return Verdict.Block(Reason.Mobile)
        if (names.isNotEmpty()) {
            val answers = names.map(::question)
            if (answers.all { it is Verdict.Block }) return answers.first()
        }
        return route(packages, to)
    }

    private fun route(packages: List<String>, to: InetAddress): Verdict {
        val mine = tunnels.filter { it.config.isFor(packages) }
        val best = mine.flatMap { tunnel -> tunnel.config.allowedIps.filter { to in it }.map { it.prefix to tunnel } }.maxByOrNull { it.first }
        if (best != null) return Verdict.Allow(best.second.id)
        // Around a tunnel that should take everything there is no way out, or the address would show.
        val local = Routes.local.any { to in it }
        return if (!local && mine.any { it.config.isFull }) Verdict.Block(Reason.Tunnel) else Verdict.Allow()
    }
}
