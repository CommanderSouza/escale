// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

/** A DNS server as the user writes it. */
sealed interface DnsServer {
    /** DNS over HTTPS: https://dns.example/dns-query */
    data class Https(val url: String) : DnsServer

    /** DNS over TLS: tls://dns.example */
    data class Tls(val host: String) : DnsServer

    /** Unencrypted, by address, several separated by commas: 9.9.9.9 */
    data class Plain(val addresses: List<String>) : DnsServer

    companion object {
        private val hostName = Regex("(?=.{1,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,63}")
        private val secure = Regex("https://([^/?#@:]+|\\[[0-9a-fA-F:.]+])(:\\d{1,5})?(/[^\\s#]*)?", RegexOption.IGNORE_CASE)

        /** Null when [text] is no DNS server Escale can use. */
        fun parse(text: String): DnsServer? {
            val value = text.trim()
            if (value.startsWith("https://", ignoreCase = true)) {
                val host = secure.matchEntire(value)?.groupValues?.get(1) ?: return null
                return Https(value).takeIf { isHost(host.removeSurrounding("[", "]")) }
            }
            if (value.startsWith("tls://", ignoreCase = true)) {
                val address = value.substring(6).trimEnd('/')
                val port = address.substringAfter(':', "853").toIntOrNull()
                return Tls(address).takeIf { hostName.matches(address.substringBefore(':')) && port in 1..65535 }
            }
            val addresses = value.split(',', ' ').filter { it.isNotBlank() }.map { parseAddress(it)?.hostAddress ?: return null }
            return if (addresses.isEmpty()) null else Plain(addresses)
        }

        private fun isHost(text: String) = hostName.matches(text) || parseAddress(text) != null
    }
}

class KnownDns(val name: String, val address: String)

/** Servers to choose from; any other can be typed in. */
val KnownDnsServers = listOf(
    KnownDns("AdGuard DNS", "https://dns.adguard-dns.com/dns-query"),
    KnownDns("AdGuard DNS, unfiltered", "https://unfiltered.adguard-dns.com/dns-query"),
    KnownDns("Quad9", "https://dns.quad9.net/dns-query"),
    KnownDns("Mullvad", "https://dns.mullvad.net/dns-query"),
    KnownDns("Cloudflare", "https://cloudflare-dns.com/dns-query"),
)
