// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import kotlinx.serialization.Serializable

@Serializable
enum class Phase { Off, Starting, On, Failed }

/** How the network's process is doing, as it tells the launcher. */
@Serializable
data class NetworkState(
    val phase: Phase = Phase.Off,
    /** What went wrong, in the engine's or Android's words. */
    val error: String = "",
    /** When it was turned on, in milliseconds since 1970. */
    val since: Long = 0,
    /** DNS questions since the start, and how many of them were blocked. */
    val questions: Long = 0,
    val blocked: Long = 0,
    /** Whether the DNS server answers; null before the first answer. */
    val dnsWorks: Boolean? = null,
    /** Android's own Private DNS setting goes past Escale's DNS. */
    val privateDns: Boolean = false,
    /** Android blocks everything while the VPN is not running. */
    val lockdown: Boolean = false,
    val tunnels: List<TunnelState> = emptyList(),
)

@Serializable
data class TunnelState(
    val id: Int,
    /** Whether the other side answered lately. */
    val up: Boolean = false,
    /** When it last did, in milliseconds since 1970; 0 for never. */
    val lastAnswer: Long = 0,
    val received: Long = 0,
    val sent: Long = 0,
    val error: String = "",
    /** Not in use: the phone is on the network it leads to. */
    val paused: Boolean = false,
)

/** Something that went out or was kept in. Kept in memory only, and only the last few hundred. */
@Serializable
data class Event(
    val time: Long,
    /** The app's package; empty when Android does not tell, as with DNS questions. */
    val app: String = "",
    /** The domain, or the address without one. */
    val target: String,
    val blocked: Reason? = null,
    val list: String? = null,
    val tunnel: String? = null,
    val count: Int = 1,
    /** A DNS question, not a connection. */
    val dns: Boolean = false,
)

/** The last events, newest first. */
internal class Journal(private val limit: Int = 300) {
    private val events = ArrayDeque<Event>()

    @Synchronized
    fun add(event: Event) {
        // An app that is blocked asks again and again: that is one line.
        val same = events.indexOfFirst { it.copy(time = 0, count = 1) == event.copy(time = 0) }
        val old = if (same in 0..20) events.removeAt(same) else null
        events.addFirst(if (old == null) event else event.copy(count = old.count + 1))
        if (events.size > limit) events.removeLast()
    }

    @Synchronized
    fun all(): List<Event> = events.toList()

    @Synchronized
    fun clear() = events.clear()
}
