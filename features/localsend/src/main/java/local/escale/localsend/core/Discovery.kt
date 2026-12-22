package local.escale.localsend.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/** Calls out on the local network and hears others do so. Restart it when the network changes. */
class Discovery(
    private val identity: Identity,
    private val client: Client,
    private val info: () -> DeviceInfo,
    private val port: Int = DEFAULT_PORT,
    private val seen: (Peer) -> Unit,
) {
    private var sockets: List<MulticastSocket> = emptyList()
    private val work = Executors.newScheduledThreadPool(3) { Thread(it, "localsend-discovery").apply { isDaemon = true } }
    private val asking = HashSet<String>()

    @Synchronized
    fun start() {
        stopListening()
        sockets = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { nic -> runCatching { nic.isUp && nic.supportsMulticast() && !nic.isLoopback && !nic.isPointToPoint }.getOrDefault(false) }
            .filter { nic -> nic.inetAddresses.toList().any { it is Inet4Address } }
            .mapNotNull { nic ->
                try {
                    MulticastSocket(null).also {
                        it.reuseAddress = true
                        it.bind(InetSocketAddress(port))
                        it.networkInterface = nic
                        it.joinGroup(InetSocketAddress(GROUP, port), nic)
                    }
                } catch (_: IOException) {
                    null
                }
            }
        for (socket in sockets) Thread({ listen(socket) }, "localsend-multicast").apply { isDaemon = true }.start()
        announce()
    }

    /** Calls out three times, as packets get lost; the devices that hear it introduce themselves. */
    @Synchronized
    fun announce() {
        val message = json.encodeToString(DeviceInfo.serializer(), info().copy(announce = true)).toByteArray()
        for (delay in listOf(100L, 500L, 2000L)) try {
            work.schedule({
                for (socket in synchronized(this) { sockets }) runCatching { socket.send(DatagramPacket(message, message.size, GROUP, port)) }
            }, delay, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
        }
    }

    @Synchronized
    private fun stopListening() {
        sockets.forEach { runCatching { it.close() } }
        sockets = emptyList()
    }

    fun stop() {
        stopListening()
        work.shutdownNow()
    }

    private fun listen(socket: MulticastSocket) {
        val packet = DatagramPacket(ByteArray(65536), 65536)
        while (!socket.isClosed) {
            try {
                packet.length = packet.data.size
                socket.receive(packet)
                val message = json.decodeFromString(DeviceInfo.serializer(), String(packet.data, 0, packet.length))
                heard(message, packet.address)
            } catch (_: IOException) {
                if (!socket.isClosed) Thread.sleep(500)
            } catch (_: IllegalArgumentException) {
                // Not a LocalSend message.
            }
        }
    }

    /** Anyone can send a packet with any name in it, so the device is asked itself before it is listed. */
    private fun heard(message: DeviceInfo, address: InetAddress) {
        if (message.fingerprint.equals(identity.fingerprint, ignoreCase = true)) return
        if (message.protocol != "https" || message.port !in 1..65535) return
        val host = address.hostAddress ?: return
        val key = "$host:${message.port}"
        synchronized(asking) { if (asking.size >= 64 || !asking.add(key)) return }
        try {
            work.execute {
                try {
                    client.register(host, message.port, message.fingerprint)?.let(seen)
                } finally {
                    synchronized(asking) { asking -= key }
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    private companion object {
        val GROUP: InetAddress = InetAddress.getByName("224.0.0.167")
    }
}
