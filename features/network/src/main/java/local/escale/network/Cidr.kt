// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import java.math.BigInteger
import java.net.InetAddress

/** An address, or null when [text] is no literal one. Never asks a DNS server. */
fun parseAddress(text: String): InetAddress? {
    val literal = text.trim()
    val v4 = literal.split('.').let { parts ->
        parts.size == 4 && parts.all { part -> part.length in 1..3 && part.all { it in '0'..'9' } && part.toInt() <= 255 }
    }
    val v6 = ':' in literal && literal.all { it in "0123456789abcdefABCDEF:." }
    return if (v4 || v6) runCatching { InetAddress.getByName(literal) }.getOrNull() else null
}

/** A block of addresses, as in 192.168.0.0/16. The bits after [prefix] are always zero. */
class Cidr private constructor(private val value: BigInteger, val prefix: Int, private val bits: Int) {
    val isV6 get() = bits == 128
    val isDefault get() = prefix == 0
    val address: InetAddress get() = InetAddress.getByAddress(bytes())

    private fun bytes(): ByteArray {
        val raw = value.toByteArray()
        val size = bits / 8
        return ByteArray(size) { i -> raw.getOrElse(raw.size - size + i) { 0 } }
    }

    operator fun contains(other: Cidr) =
        bits == other.bits && prefix <= other.prefix && value.shiftRight(bits - prefix) == other.value.shiftRight(bits - prefix)

    operator fun contains(address: InetAddress) = of(address) in this

    private fun halves(): List<Cidr> =
        listOf(Cidr(value, prefix + 1, bits), Cidr(value.setBit(bits - prefix - 1), prefix + 1, bits))

    /** What is left of this block without [others], in as few blocks as possible. */
    operator fun minus(others: List<Cidr>): List<Cidr> = when {
        others.any { this in it } -> emptyList()
        others.none { it in this } -> listOf(this)
        else -> halves().flatMap { it - others }
    }

    override fun equals(other: Any?) = other is Cidr && bits == other.bits && prefix == other.prefix && value == other.value
    override fun hashCode() = 31 * value.hashCode() + prefix
    override fun toString() = "${address.hostAddress}/$prefix"

    companion object {
        val ALL_V4 = parse("0.0.0.0/0")!!
        val ALL_V6 = parse("::/0")!!

        fun of(address: InetAddress, prefix: Int = address.address.size * 8): Cidr {
            val bits = address.address.size * 8
            val value = BigInteger(1, address.address).shiftRight(bits - prefix).shiftLeft(bits - prefix)
            return Cidr(value, prefix, bits)
        }

        /** Reads 10.0.0.0/8, or a lone address as a block of one. */
        fun parse(text: String): Cidr? {
            val address = parseAddress(text.substringBefore('/')) ?: return null
            val bits = address.address.size * 8
            if ('/' !in text) return of(address)
            val prefix = text.substringAfter('/').trim().toIntOrNull()?.takeIf { it in 0..bits } ?: return null
            return of(address, prefix)
        }
    }
}

/** Which addresses go into the VPN interface. */
object Routes {
    /** The local network and multicast: routers, printers, casting, LocalSend, Syncthing. */
    val local = listOf(
        "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16", "224.0.0.0/3",
        "fc00::/7", "fe80::/10", "ff00::/8",
    ).map { Cidr.parse(it)!! }

    /**
     * Everything, or everything but the local network. What a tunnel asks for by name comes in even
     * then: a home network behind WireGuard has local addresses too.
     */
    fun of(skipLocal: Boolean, tunnels: List<Cidr>, v6: Boolean): List<Cidr> {
        val all = if (v6) listOf(Cidr.ALL_V4, Cidr.ALL_V6) else listOf(Cidr.ALL_V4)
        if (!skipLocal) return all
        val open = all.flatMap { it - local.filter { block -> block in it } }
        val named = tunnels.filter { !it.isDefault && (v6 || !it.isV6) }
        return (open + named.filter { new -> open.none { new in it } }).distinct()
    }
}
