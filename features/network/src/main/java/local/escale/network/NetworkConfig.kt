// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** What an app may do. An app without a rule uses the network as usual. */
@Serializable
enum class AppRule {
    /** Never reaches the network. */
    Blocked,

    /** Only when the phone is on Wi-Fi or a cable. */
    WifiOnly,

    /** Goes around Escale: none of the DNS, lists, rules or tunnels apply to it. */
    LeftOut,
}

/** A list of domains to block, fetched from [url]. */
@Serializable
data class ListSource(val id: String, val name: String, val url: String, val enabled: Boolean = true)

/** A WireGuard configuration as its file has it. */
@Serializable
data class Tunnel(val id: Int, val name: String, val config: String, val enabled: Boolean = false)

/** Everything the user chose. */
@Serializable
data class NetworkConfig(
    /** A DNS server's address (see [DnsServer]); empty follows the tunnel or the network. */
    val dns: String = "",
    val lists: List<ListSource> = listOf(KnownLists.first()),
    /** By package name. */
    val apps: Map<String, AppRule> = emptyMap(),
    /** Domains with their subdomains: true lets them through the lists, false blocks them. */
    val domains: Map<String, Boolean> = emptyMap(),
    val tunnels: List<Tunnel> = emptyList(),
    /** Leaves the local network alone. */
    val skipLocal: Boolean = true,
)

/** Lists to choose from. All of them are fetched from their authors, none is part of Escale. */
val KnownLists = listOf(
    ListSource("hagezi-light", "HaGeZi Light", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/light.txt"),
    ListSource("hagezi-normal", "HaGeZi Normal", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/multi.txt"),
    ListSource("hagezi-pro", "HaGeZi Pro", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/pro.txt"),
    ListSource("stevenblack", "StevenBlack", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"),
)

/**
 * The files that the launcher's process and the network's process share. Only the launcher writes the
 * config; the network's process reads it again when it is told to. WireGuard's private keys are in it,
 * so the directory has to be out of Android's backup.
 */
class NetworkStore(private val directory: File) {
    private val config = File(directory, "config.json")
    private val on = File(directory, "on")
    private val trouble = File(directory, "problem")
    val lists = File(directory, "lists")
    internal val starts = File(directory, "starts")

    fun listFile(id: String) = File(lists, "$id.bin")

    /** Why protection ended by itself, until it runs again. */
    var problem: Problem?
        get() = if (!trouble.exists()) null else runCatching { Problem.valueOf(trouble.readText()) }.getOrNull()
        set(value) {
            if (value != null) trouble.writeText(value.name) else trouble.delete()
        }

    /** Whether protection should run. Both processes may change it: Android can take the VPN away. */
    var enabled: Boolean
        get() = on.exists()
        set(value) {
            directory.mkdirs()
            if (value) on.createNewFile() else on.delete()
        }

    fun read(): NetworkConfig = try {
        json.decodeFromString(NetworkConfig.serializer(), config.readText())
    } catch (_: IOException) {
        NetworkConfig()
    } catch (_: IllegalArgumentException) { // damaged
        NetworkConfig()
    }

    @Throws(IOException::class)
    fun write(value: NetworkConfig) {
        directory.mkdirs()
        replace(config) { it.writeText(json.encodeToString(NetworkConfig.serializer(), value)) }
    }

    companion object {
        internal val json = Json { ignoreUnknownKeys = true }

        /** Writes a file in one step, so that a reader sees the old or the new one, never half. */
        internal fun replace(file: File, write: (File) -> Unit) {
            val fresh = File(file.path + ".new")
            write(fresh)
            if (!fresh.renameTo(file)) throw IOException("Cannot replace $file")
        }
    }
}
