// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import android.os.Build
import android.util.Log
import com.celzero.firestack.backend.Backend
import com.celzero.firestack.backend.DNSOpts
import com.celzero.firestack.backend.DNSSummary
import com.celzero.firestack.backend.DomainOpts
import com.celzero.firestack.backend.ServerSummary
import com.celzero.firestack.backend.Tab
import com.celzero.firestack.intra.Bridge
import com.celzero.firestack.intra.FlowSummary
import com.celzero.firestack.intra.Intra
import com.celzero.firestack.intra.Mark
import com.celzero.firestack.intra.PreMark
import com.celzero.firestack.settings.Settings
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** What the engine needs from Android. Called from the engine's threads. */
internal interface Host {
    /** Keeps the engine's own socket out of the VPN, or it would talk to itself. */
    fun keepOut(socket: Int)

    /** The user ID of the app behind a connection, -1 when unknown. */
    fun ownerOf(protocol: Int, from: Endpoint, to: Endpoint): Int
    fun packagesOf(uid: Int): List<String>
    val ownUid: Int
    val onWifi: Boolean
}

/** An address and a port, as the engine writes them: 1.2.3.4:53 or [::1]:53. */
internal class Endpoint(val address: java.net.InetAddress, val port: Int) {
    companion object {
        fun parse(text: String?): Endpoint? {
            val address = parseAddress(text?.substringBeforeLast(':').orEmpty().trim('[', ']').substringBefore('%')) ?: return null
            return Endpoint(address, text!!.substringAfterLast(':').toIntOrNull() ?: return null)
        }
    }
}

/**
 * Firestack, the engine of RethinkDNS: it reads the packets from the VPN interface, resolves names, opens the
 * connections on the apps' behalf and speaks WireGuard. For each connection and question it asks
 * [Policy] through this class, on threads of its own. Everything public here blocks and belongs on the
 * service's worker thread.
 */
internal class Engine(private val host: Host, private val journal: Journal) : Bridge {
    @Volatile
    private var policy = Policy(NetworkConfig())

    /** Where questions go; see [answer]. */
    @Volatile
    private var dnsId = Backend.System
    private var tunnel: com.celzero.firestack.intra.Tunnel? = null
    private var appliedDns: String? = null
    private val appliedTunnels = mutableMapOf<Int, String>()
    private val tunnelErrors = ConcurrentHashMap<Int, String>()

    private val questions = AtomicLong()
    private val blocked = AtomicLong()

    @Volatile
    private var dnsWorks: Boolean? = null

    val isRunning get() = tunnel != null

    /** Takes over the interface behind [fd], of which it makes a copy of its own. */
    fun start(fd: Int, systemDns: List<String>) {
        Intra.logLevel(LOG_ERRORS, LOG_NONE, 1)
        Settings.dupTunFd(true)
        // The phone's own DNS finds the address of the chosen DNS server and of WireGuard's endpoints.
        val first = Intra.newDefaultDNS(Backend.DNS53, systemDns.joinToString(","), "")
        val new = Intra.connect(fd.toLong(), MTU.toLong(), MTU.toLong(), "$ADDRESS_V4/24,$ADDRESS_V6/120", "$DNS_V4:53,[$DNS_V6]:53", first, this)
        tunnel = new
        // Every question on port 53 is answered here, also from apps that name a server themselves.
        val filter = if (Build.VERSION.SDK_INT >= 29) Settings.BlockModeFilter else Settings.BlockModeFilterProc
        Settings.setTunMode(Settings.DNSModePort, filter, Settings.PtModeAuto)
        Intra.loopback(false)
        // Without an answer from the chosen server there is none: never quietly ask another one.
        Intra.defaultDNSAsFallback(false)
        // Names of the local network, as router.lan, are known there only.
        Intra.undelegatedDomains(true)
        new.resolver.translate(false, false)
        Intra.setSystemDNS(new, systemDns.joinToString(","))
    }

    fun stop() {
        tunnel?.disconnect()
        tunnel = null
        appliedDns = null
        appliedTunnels.clear()
        tunnelErrors.clear()
        dnsWorks = null
    }

    /** Goes on with a new interface, whose routes or apps changed. */
    fun relink(fd: Int, v6: Boolean) {
        tunnel?.setLinkAndRoutes2(fd.toLong(), MTU.toLong(), MTU.toLong(), if (v6) Settings.Ns46 else Settings.Ns4)
    }

    /** Before a new interface is made while Android blocks everything else: some phones get stuck otherwise. */
    fun unlink() {
        tunnel?.unlink()
    }

    /** Follows the user's choices, and only touches what changed. */
    fun apply(new: Policy) {
        val tunnel = tunnel ?: return
        val old = policy
        val ids = new.tunnels.associateBy { it.id }
        val gone = appliedTunnels.keys - ids.keys
        // First the rules, so that nothing goes to a tunnel that is being removed.
        policy = new
        for (id in gone) {
            tunnel.proxies.removeProxy(proxyId(id))
            tunnel.resolver.remove(proxyId(id))
            appliedTunnels -= id
            tunnelErrors -= id
        }
        for ((id, active) in ids) {
            val text = active.config.toEngine()
            if (appliedTunnels[id] == text) continue
            try {
                val proxy = tunnel.proxies.addProxy(proxyId(id), text)
                if (active.config.dns.isNotEmpty()) Intra.addProxyDNS(tunnel, proxy)
                appliedTunnels[id] = text
                tunnelErrors -= id
            } catch (e: Exception) {
                Log.w(TAG, "Tunnel $id", e)
                tunnelErrors[id] = e.message.orEmpty()
            }
        }
        applyDns(new)
        when {
            // Open connections keep the way they were opened, so they have to be opened again.
            old.tunnels.map { it.id to it.config.toEngine() } != new.tunnels.map { it.id to it.config.toEngine() } -> tunnel.closeConns("")
            old.config.apps != new.config.apps -> close((old.config.apps.entries xor new.config.apps.entries).map { it.key })
        }
    }

    /** Sets up [tunnels] anew at the next [apply]: they look their servers up again and start from zero. */
    fun forget(tunnels: Collection<Int>) {
        appliedTunnels -= tunnels.toSet()
    }

    private infix fun <T> Set<T>.xor(other: Set<T>) = (this - other) + (other - this)

    private fun applyDns(new: Policy) {
        val tunnel = tunnel ?: return
        val server = DnsServer.parse(new.config.dns)
        if (server != null && new.config.dns != appliedDns) {
            when (server) {
                is DnsServer.Https -> Intra.addDoHTransport(tunnel, Backend.Preferred, server.url, "")
                is DnsServer.Tls -> Intra.addDoTTransport(tunnel, Backend.Preferred, "tls://${server.host}", "")
                is DnsServer.Plain -> Intra.addDNSProxy(tunnel, Backend.Preferred, server.addresses.joinToString(","))
            }
            appliedDns = new.config.dns
        }
        dnsWorks = null
        val own = new.tunnelWithDns
        dnsId = when {
            own != null -> proxyId(own.id)
            server == null -> Backend.System
            else -> Backend.Preferred + new.tunnelForDns?.let { ":" + proxyId(it.id) }.orEmpty()
        }
    }

    /** The phone is on another network, whose packets hold [mtu] bytes. */
    fun networkChanged(systemDns: List<String>, mtu: Int) {
        val tunnel = tunnel ?: return
        val servers = systemDns.joinToString(",")
        try {
            tunnel.setLinkMtu(mtu.toLong())
            Intra.setSystemDNS(tunnel, servers)
            Intra.addDefaultTransport(tunnel, Backend.DNS53, servers, "")
            tunnel.resolver.refresh()
            tunnel.proxies.refreshProxies()
        } catch (e: Exception) {
            Log.w(TAG, "New network", e)
        }
        if (!host.onWifi) close(policy.config.apps.filterValues { it == AppRule.WifiOnly }.keys)
    }

    /** Ends the open connections of [packages], so that a new rule counts at once. */
    private fun close(packages: Collection<String>) {
        val uids = uidOf.filterValues { apps -> apps.any { it in packages } }.keys
        if (uids.isNotEmpty()) tunnel?.closeConns(uids.joinToString(",") { shown(it) })
    }

    fun state(): NetworkState {
        val tunnel = tunnel ?: return NetworkState()
        val tunnels = policy.tunnels.map { active ->
            val id = proxyId(active.id)
            val error = tunnelErrors[active.id].orEmpty()
            val stat = if (tunnel.proxies.hasProxy(id)) runCatching { tunnel.proxies.getProxy(id).router().stat() }.getOrNull() else null
            if (stat == null) TunnelState(active.id, error = error)
            else TunnelState(
                active.id, up = System.currentTimeMillis() - stat.lastOK < HANDSHAKE_OLD, lastAnswer = maxOf(0, stat.lastOK),
                received = maxOf(0, stat.rx), sent = maxOf(0, stat.tx), error = error,
            )
        }
        return NetworkState(Phase.On, questions = questions.get(), blocked = blocked.get(), dnsWorks = dnsWorks, tunnels = tunnels)
    }

    // ------------------------------------------------------------ the engine's questions about names

    private fun answer(uid: String?, transport: String) = DNSOpts().apply {
        setUID(uid.orEmpty())
        setTIDCSV(transport)
    }

    private fun name(text: String?) = text.orEmpty().trimEnd('.').lowercase()

    override fun onQuery(who: String?, id: String?, uid: String?, domain: String?, type: Long): DNSOpts {
        // The engine itself asks for the DNS server or a WireGuard endpoint. That cannot go through them.
        if (who == Backend.OriginInternal) return answer(uid, Backend.Default)
        questions.incrementAndGet()
        val name = name(domain)
        val verdict = policy.question(name)
        if (verdict !is Verdict.Block) return answer(uid, dnsId)
        refused(name, verdict)
        return answer(uid, Backend.BlockAll)
    }

    override fun onUpstreamAnswer(who: String?, id: String?, summary: DNSSummary?, asked: DNSOpts?, addresses: String?): DNSOpts? {
        if (who == Backend.OriginInternal || summary == null) return null
        val name = name(summary.qName)
        val targets = summary.targets.orEmpty().split(',').map(::name).filter { it.isNotEmpty() && it != name }
        val verdict = policy.aliases(name, targets) as? Verdict.Block ?: return null
        refused(name, verdict)
        return answer(asked?.uid, Backend.BlockAll)
    }

    private fun refused(name: String, verdict: Verdict.Block) {
        blocked.incrementAndGet()
        journal.add(Event(System.currentTimeMillis(), target = name, blocked = verdict.reason, list = verdict.list, dns = true))
    }

    override fun onResponse(summary: DNSSummary?) {
        if (summary == null || summary.origin == Backend.OriginInternal || summary.id == Backend.BlockAll) return
        when (summary.status) {
            Backend.Complete -> dnsWorks = true
            Backend.SendFailed, Backend.NoResponse, Backend.TransportError -> dnsWorks = false
        }
    }

    // Would fetch how popular a domain is, from Rethink's servers.
    override fun onPrequery(who: String?, id: String?, uid: String?, domain: String?, type: Long): DomainOpts? = null

    // ------------------------------------------------------------ the engine's questions about connections

    /** The apps behind the user IDs seen so far. */
    private val uidOf = ConcurrentHashMap<Int, List<String>>()

    /** An app was installed, updated or removed. */
    fun appsChanged() = uidOf.clear()

    /**
     * The engine shares its user ID with the launcher, and what comes from that ID it always lets out
     * directly. Under another number the launcher is an app like any other, so that its sync reaches a
     * server behind WireGuard. The engine's own sockets never get here, as they are all protected.
     */
    private fun shown(uid: Int) = if (uid == host.ownUid) OWN_ALIAS.toString() else uid.toString()

    override fun preflow(protocol: Int, uid: Int, id: String?, from: String?, to: String?): PreMark {
        val source = Endpoint.parse(from)
        val target = Endpoint.parse(to)
        val owner = if (uid >= 0 || source == null || target == null) uid else host.ownerOf(protocol, source, target)
        return PreMark().apply {
            setUID(shown(owner))
            setIsUidSelf(false)
        }
    }

    override fun flow(
        protocol: Int, uid: Int, id: String?, from: String?, to: String?, addresses: String?,
        domains: String?, maybeDomains: String?, lists: String?, translated: Boolean,
    ): Mark {
        val owner = if (uid == OWN_ALIAS) host.ownUid else uid
        val target = Endpoint.parse(to) ?: return mark(id, uid, Backend.Block)
        val policy = policy
        val packages = if (owner < 0) emptyList() else uidOf.getOrPut(owner) { host.packagesOf(owner) }
        val names = domains.orEmpty().ifEmpty { maybeDomains.orEmpty() }.split(',').map(::name).filter { it.isNotEmpty() }
        val verdict = policy.connection(packages, target.address, names, host.onWifi)
        val isDns = target.port == 53
        if (!isDns || verdict is Verdict.Block) journal.add(
            Event(
                System.currentTimeMillis(), packages.firstOrNull().orEmpty(), names.firstOrNull() ?: target.address.hostAddress.orEmpty(),
                (verdict as? Verdict.Block)?.reason, (verdict as? Verdict.Block)?.list,
                (verdict as? Verdict.Allow)?.tunnel?.let { id -> policy.tunnels.firstOrNull { it.id == id }?.name },
            ),
        )
        return mark(
            id, uid,
            when {
                verdict is Verdict.Block && !(isDns && verdict.reason == Reason.Tunnel) -> Backend.Block
                isDns -> Backend.Base // where the engine answers questions itself
                verdict is Verdict.Allow && verdict.tunnel != null -> proxyId(verdict.tunnel)
                else -> Backend.Exit
            },
        )
    }

    private fun mark(id: String?, uid: Int, proxy: String) = Mark().apply {
        setCID(id.orEmpty())
        setUID(uid.toString())
        setPIDCSV(proxy)
    }

    override fun inflow(protocol: Int, uid: Int, id: String?, to: String?, from: String?): Mark = mark(id, uid, Backend.Block)

    override fun protect(who: String?, socket: Long) = host.keepOut(socket.toInt())
    override fun bind4(who: String?, to: String?, socket: Long) = host.keepOut(socket.toInt())
    override fun bind6(who: String?, to: String?, socket: Long) = host.keepOut(socket.toInt())

    // ------------------------------------------------------------ what it only tells

    override fun flowing(mark: Mark?) {}
    override fun postflow(summary: FlowSummary?) {}
    override fun onDNSAdded(id: String?) {}
    override fun onDNSRemoved(id: String?) {}
    override fun onDNSStopped() {}
    override fun onProxiesStopped() {}
    override fun onProxyAdded(id: String?, handle: String?) {}
    override fun onProxyRemoved(id: String?, handle: String?) {}
    override fun onProxyStopped(id: String?, handle: String?) {}
    override fun onProxyUpdated(id: String?, handle: String?) {}
    override fun onSvcComplete(summary: ServerSummary?) {}
    override fun svcRoute(sid: String?, pid: String?, network: String?, sipport: String?, domain: String?, dipport: String?): Tab = Tab()

    companion object {
        private const val TAG = "NetworkEngine"
        const val MTU = 1500
        const val ADDRESS_V4 = "10.111.222.1"
        const val DNS_V4 = "10.111.222.3"
        const val ADDRESS_V6 = "fd66:f83a:c650::1"
        const val DNS_V6 = "fd66:f83a:c650::3"

        /** No app has this user ID. */
        const val OWN_ALIAS = 999_999_999

        /** WireGuard shakes hands every two minutes while there is traffic, and gives up after three. */
        private const val HANDSHAKE_OLD = 180_000L
        private const val LOG_ERRORS = 5
        private const val LOG_NONE = 8

        /** The engine takes a proxy for WireGuard when its name starts with this. */
        private fun proxyId(tunnel: Int) = Backend.WG + tunnel
    }
}
