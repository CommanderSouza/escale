// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import java.net.InetAddress
import java.util.Base64

/** Why a WireGuard file cannot be used. [line] is the text at fault, never a key. */
class WireGuardError(val reason: Reason, val line: String = "") : Exception("$reason: $line") {
    enum class Reason { NotWireGuard, UnknownLine, BadKey, BadAddress, BadEndpoint, BadNumber, NoPrivateKey, NoAddress, NoPeer, NoPublicKey }
}

class WireGuardPeer(
    val publicKey: String,
    val presharedKey: String?,
    val endpoint: String?,
    val allowedIps: List<Cidr>,
    val keepalive: Int?,
)

/** A WireGuard file, read by the rules of the official app. */
class WireGuardConfig(
    private val privateKey: String,
    val addresses: List<Cidr>,
    val dns: List<InetAddress>,
    val searchDomains: List<String>,
    val mtu: Int?,
    val listenPort: Int?,
    /** Only these apps use the tunnel; all of them when empty. */
    val includedApps: Set<String>,
    val excludedApps: Set<String>,
    val peers: List<WireGuardPeer>,
) {
    val allowedIps = peers.flatMap { it.allowedIps }

    /** Whether some apps go without this tunnel. */
    val forSomeApps get() = includedApps.isNotEmpty() || excludedApps.isNotEmpty()

    /** Takes all IPv4 traffic, or all IPv6 traffic. */
    fun takesAll(v6: Boolean) = allowedIps.any { it.isDefault && it.isV6 == v6 }

    /** Takes everything there is, rather than some networks. */
    val isFull get() = takesAll(false) || takesAll(true)

    /**
     * Whether a phone with these [addresses] is on the network that this tunnel leads to. Never for one that leads
     * anywhere but to private networks, as its traffic must not go out another way.
     */
    fun leadsTo(addresses: Collection<InetAddress>) = allowedIps.isNotEmpty() && allowedIps.all { block -> Routes.local.any { block in it } } &&
        allowedIps.any { block -> addresses.any { it in block } }

    fun isFor(packages: Collection<String>) = when {
        includedApps.isNotEmpty() -> packages.any { it in includedApps }
        else -> packages.none { it in excludedApps }
    }

    /**
     * The form the engine reads: WireGuard's own userspace format, with address, dns and mtu added.
     *
     * The engine refuses a configuration without a DNS server ("proxy: invalid config"), which a split
     * tunnel usually is, and it routes whatever server it gets into the tunnel. The tunnel's own
     * address satisfies it and changes nothing.
     */
    fun toEngine(): String = buildString {
        appendLine("private_key=${hex(privateKey)}")
        listenPort?.let { appendLine("listen_port=$it") }
        appendLine("replace_peers=true")
        appendLine("address=${addresses.joinToString(",")}")
        val servers = dns.map { it.hostAddress } + searchDomains
        appendLine("dns=${if (dns.isEmpty()) addresses.first().address.hostAddress else servers.joinToString(",")}")
        appendLine("mtu=${mtu ?: "auto"}")
        for (peer in peers) {
            appendLine("public_key=${hex(peer.publicKey)}")
            peer.presharedKey?.let { appendLine("preshared_key=${hex(it)}") }
            for (block in peer.allowedIps) appendLine("allowed_ip=$block")
            peer.endpoint?.let { appendLine("endpoint=$it") }
            peer.keepalive?.let { appendLine("persistent_keepalive_interval=$it") }
        }
    }

    companion object {
        private val comment = Regex("[#;].*")
        // What wg-quick does on a computer has no meaning on a phone.
        private val ignored = setOf("table", "preup", "postup", "predown", "postdown", "saveconfig", "fwmark")
        private val endpointForm = Regex("(\\[[0-9a-fA-F:.]+]|[A-Za-z0-9._-]+):(\\d{1,5})")

        private fun hex(key: String) = Base64.getDecoder().decode(key).joinToString("") { "%02x".format(it) }

        private fun key(value: String): String {
            val size = runCatching { Base64.getDecoder().decode(value).size }.getOrDefault(0)
            if (size != 32) throw WireGuardError(WireGuardError.Reason.BadKey)
            return value
        }

        private fun items(value: String) = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }

        private fun blocks(value: String) =
            items(value).map { Cidr.parse(it) ?: throw WireGuardError(WireGuardError.Reason.BadAddress, it) }

        /** A network's address keeps its host bits here: 10.20.0.2/24 is this phone, 10.20.0.0/24 is not. */
        private fun hosts(value: String) = items(value).map {
            Cidr.parse(it) ?: throw WireGuardError(WireGuardError.Reason.BadAddress, it)
            Cidr.of(parseAddress(it.substringBefore('/'))!!)
        }

        private fun number(value: String, range: IntRange) =
            value.toIntOrNull()?.takeIf { it in range } ?: throw WireGuardError(WireGuardError.Reason.BadNumber, value)

        private fun endpoint(value: String): String {
            val match = endpointForm.matchEntire(value) ?: throw WireGuardError(WireGuardError.Reason.BadEndpoint, value)
            val host = match.groupValues[1]
            if (host.startsWith("[") && parseAddress(host.trim('[', ']')) == null || match.groupValues[2].toInt() !in 1..65535)
                throw WireGuardError(WireGuardError.Reason.BadEndpoint, value)
            return value
        }

        /** Reads a .conf file or the text of its QR code. Throws [WireGuardError]. */
        fun parse(text: String): WireGuardConfig {
            val phone = mutableListOf<Pair<String, String>>()
            val peers = mutableListOf<MutableList<Pair<String, String>>>()
            var section: MutableList<Pair<String, String>>? = null
            for (raw in text.removePrefix("\uFEFF").lineSequence()) {
                val line = raw.replace(comment, "").trim()
                when {
                    line.isEmpty() -> {}
                    line.equals("[Interface]", ignoreCase = true) -> section = phone
                    line.equals("[Peer]", ignoreCase = true) -> section = mutableListOf<Pair<String, String>>().also { peers += it }
                    section == null -> throw WireGuardError(WireGuardError.Reason.NotWireGuard)
                    '=' !in line -> throw WireGuardError(WireGuardError.Reason.UnknownLine, line.take(20))
                    else -> section += line.substringBefore('=').trim().lowercase() to line.substringAfter('=').trim()
                }
            }
            if (section == null) throw WireGuardError(WireGuardError.Reason.NotWireGuard)
            return build(phone, peers)
        }

        private fun build(phone: List<Pair<String, String>>, peers: List<List<Pair<String, String>>>): WireGuardConfig {
            var privateKey: String? = null
            val addresses = mutableListOf<Cidr>()
            val dns = mutableListOf<InetAddress>()
            val search = mutableListOf<String>()
            var mtu: Int? = null
            var port: Int? = null
            val included = mutableSetOf<String>()
            val excluded = mutableSetOf<String>()
            for ((name, value) in phone) when (name) {
                "privatekey" -> privateKey = key(value)
                "address" -> addresses += hosts(value)
                "dns" -> for (item in items(value)) parseAddress(item)?.let { dns += it } ?: run { search += item }
                "mtu" -> mtu = number(value, 0..65535).takeIf { it > 0 }
                "listenport" -> port = number(value, 0..65535).takeIf { it > 0 }
                "includedapplications" -> included += items(value)
                "excludedapplications" -> excluded += items(value)
                in ignored -> {}
                else -> throw WireGuardError(WireGuardError.Reason.UnknownLine, name)
            }
            return WireGuardConfig(
                privateKey ?: throw WireGuardError(WireGuardError.Reason.NoPrivateKey),
                addresses.ifEmpty { throw WireGuardError(WireGuardError.Reason.NoAddress) },
                dns, search, mtu, port, included, excluded,
                peers.map(::peer).ifEmpty { throw WireGuardError(WireGuardError.Reason.NoPeer) },
            )
        }

        private fun peer(lines: List<Pair<String, String>>): WireGuardPeer {
            var publicKey: String? = null
            var shared: String? = null
            var endpoint: String? = null
            val allowed = mutableListOf<Cidr>()
            var keepalive: Int? = null
            for ((name, value) in lines) when (name) {
                "publickey" -> publicKey = key(value)
                "presharedkey" -> shared = key(value)
                "endpoint" -> endpoint = endpoint(value)
                "allowedips" -> allowed += blocks(value)
                "persistentkeepalive" -> keepalive = if (value.equals("off", ignoreCase = true)) null else number(value, 0..65535).takeIf { it > 0 }
                in ignored -> {}
                else -> throw WireGuardError(WireGuardError.Reason.UnknownLine, name)
            }
            return WireGuardPeer(publicKey ?: throw WireGuardError(WireGuardError.Reason.NoPublicKey), shared, endpoint, allowed.distinct(), keepalive)
        }
    }
}
