// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network as AndroidNetwork
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress

/** What the VPN interface is made from: when it changes, a new one is needed. */
internal data class Link(val routes: List<Cidr>, val v6: Boolean, val leftOut: Set<String>)

/**
 * The VPN, in the process ":network" of its own: neither a crash of the launcher takes the phone's
 * connection down, nor one of the engine the launcher. Everything but Android's calls runs on
 * [worker], one step after the other.
 */
class NetworkService : VpnService() {
    private lateinit var store: NetworkStore
    private lateinit var guard: StartGuard
    private lateinit var connectivity: ConnectivityManager
    private lateinit var worker: Handler
    private val journal = Journal()
    private val engine by lazy { Engine(host, journal) }

    @Volatile
    private var phase = Phase.Off
    private var link: Link? = null
    private var systemDns = FALLBACK_DNS
    private var mtu = Engine.MTU

    /** Where the tunnels were last given a new try. */
    private var tried: AndroidNetwork? = null
    private var hasV6 = false
    private var below: AndroidNetwork? = null

    /** The phone's own on [below], none on mobile data. */
    private var addresses = emptySet<InetAddress>()

    /** Tunnels to the network that the phone is on, whose server does not answer from there; see [checkTunnels]. */
    @Volatile
    private var paused = emptySet<Int>()

    @Volatile
    private var since = 0L

    @Volatile
    private var lastStart = 0

    @Volatile
    private var privateDns = false

    @Volatile
    private var onWifi = true

    override fun onCreate() {
        super.onCreate()
        store = NetworkFiles.store(this)
        guard = StartGuard(store.starts)
        connectivity = getSystemService(ConnectivityManager::class.java)
        worker = Handler(HandlerThread("network").apply { start() }.looper)
        followNetwork()
        ContextCompat.registerReceiver(this, packages, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }, null, worker, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        startForeground()
        // Android itself starts it when the user made it the always-on VPN.
        val alwaysOn = intent?.action == SERVICE_INTERFACE
        worker.post { sync(alwaysOn) }
        return START_STICKY
    }

    /** Brings the engine in line with the switch and the config. */
    private fun sync(turnOn: Boolean = false) {
        if (turnOn && !store.enabled) store.enabled = true
        if (!store.enabled) return shutDown(null)
        try {
            val all = NetworkFiles.policy(store)
            // One that is turned off and on again gets another try.
            paused = paused intersect all.tunnels.map { it.id }.toSet()
            val policy = all.without(paused)
            val lockdown = Build.VERSION.SDK_INT >= 29 && isLockdownEnabled
            val v6 = hasV6 || policy.tunnelRoutes.any { it.isV6 && it.isDefault }
            val wanted = Link(
                Routes.of(policy.config.skipLocal, policy.tunnelRoutes, v6), v6,
                // While Android blocks everything outside the VPN, apps left out would have no network.
                if (lockdown) emptySet() else policy.leftOut,
            )
            if (!engine.isRunning) {
                if (!guard.starting()) return shutDown(Problem.Crashes)
                phase = Phase.Starting
                since = System.currentTimeMillis()
                val fd = establish(wanted) ?: return shutDown(Problem.NoPermission)
                fd.use { engine.start(it.fd, systemDns) }
                worker.postDelayed(settled, StartGuard.WINDOW)
            } else if (wanted != link) {
                if (lockdown) engine.unlink()
                val fd = establish(wanted) ?: return shutDown(Problem.NoPermission)
                fd.use { engine.relink(it.fd, v6) }
            }
            link = wanted
            engine.apply(policy)
            store.problem = null
            phase = Phase.On
            worker.removeCallbacks(checkTunnels)
            if (policy.leadingTo(addresses).isNotEmpty()) worker.postDelayed(checkTunnels, TUNNEL_TRIAL)
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start", e)
            shutDown(Problem.Engine)
        }
    }

    /**
     * At home, a tunnel to home often cannot work: many routers do not let their own public address be reached from
     * inside. It would only cut the phone off from the devices around it, so then they are reached directly, until the
     * phone is on another network. A foreign network with the same addresses does not count, as the tunnel works there.
     */
    private val checkTunnels = object : Runnable {
        override fun run() {
            val here = NetworkFiles.policy(store).without(paused).leadingTo(addresses)
            if (!engine.isRunning || here.isEmpty()) return
            val silent = engine.state().tunnels.filter { it.id in here && it.received == 0L }
            val dead = silent.filter { it.sent > 0 }.map { it.id }
            if (dead.isNotEmpty()) {
                paused = paused + dead
                sync()
            } else if (silent.isNotEmpty()) worker.postDelayed(this, TUNNEL_TRIAL) // nothing was sent yet
        }
    }

    private val settled = Runnable { guard.settled() }

    private fun establish(link: Link) = Builder().apply {
        setSession(getString(R.string.network_name))
        setConfigureIntent(open(this@NetworkService))
        setMtu(Engine.MTU)
        addAddress(Engine.ADDRESS_V4, 24)
        addDnsServer(Engine.DNS_V4)
        addRoute(Engine.DNS_V4, 32)
        // Without an IPv6 address, Android keeps IPv6 back: it never goes around the VPN.
        if (link.v6) {
            addAddress(Engine.ADDRESS_V6, 120)
            addDnsServer(Engine.DNS_V6)
            addRoute(Engine.DNS_V6, 128)
        }
        for (route in link.routes) addRoute(route.address, route.prefix)
        for (app in link.leftOut) try {
            addDisallowedApplication(app)
        } catch (_: PackageManager.NameNotFoundException) {
            // Not installed any more.
        }
        // As metered as the network below it.
        if (Build.VERSION.SDK_INT >= 29) setMetered(false)
    }.establish()

    /** Lets the phone's traffic go its usual way again. */
    private fun shutDown(problem: Problem?) {
        worker.removeCallbacks(settled)
        worker.removeCallbacks(checkTunnels)
        paused = emptySet()
        if (problem == null) guard.settled() else {
            store.enabled = false
            tell(problem)
        }
        store.problem = problem
        engine.stop()
        link = null
        phase = Phase.Off
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Not when it was turned on again meanwhile.
        stopSelf(lastStart)
    }

    /** The user turned another VPN on, or this one off in Android's settings. */
    override fun onRevoke() {
        worker.post { shutDown(Problem.Revoked) }
    }

    override fun onDestroy() {
        connectivity.unregisterNetworkCallback(callback)
        unregisterReceiver(packages)
        worker.removeCallbacksAndMessages(null)
        worker.post {
            engine.stop()
            worker.looper.quitSafely()
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------ the network below

    private fun followNetwork() {
        // By default a request is for networks that are no VPN. It never keeps a second one awake: the
        // best network the phone has anyway fulfils it.
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        if (Build.VERSION.SDK_INT >= 31) connectivity.registerBestMatchingNetworkCallback(request, callback, worker)
        else connectivity.requestNetwork(request, callback, worker)
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: AndroidNetwork, capabilities: NetworkCapabilities) {
            val wifi = !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            if (wifi == onWifi) return
            onWifi = wifi
            engine.networkChanged(systemDns, mtu)
        }

        override fun onLinkPropertiesChanged(network: AndroidNetwork, properties: LinkProperties) {
            // An address that only counts on one interface means nothing to the engine.
            val servers = properties.dnsServers.filterNot { it.isLinkLocalAddress }.mapNotNull { it.hostAddress }.ifEmpty { FALLBACK_DNS }
            val size = if (Build.VERSION.SDK_INT >= 29 && properties.mtu > 0) properties.mtu else Engine.MTU
            val v6 = properties.routes.any { it.isDefaultRoute && it.destination.address is Inet6Address }
            privateDns = Build.VERSION.SDK_INT >= 28 && properties.privateDnsServerName != null
            if (network != below || servers != systemDns || size != mtu) {
                below = network
                systemDns = servers
                mtu = size
                engine.networkChanged(servers, size)
            }
            val own = if (onWifi) properties.linkAddresses.map { it.address }.filterNot { it.isLinkLocalAddress }.toSet() else emptySet()
            val moved = network != tried || own != addresses
            if (moved) {
                tried = network
                addresses = own
                paused = emptySet()
                if (engine.isRunning) engine.forget(NetworkFiles.policy(store).leadingTo(own))
            }
            if (moved || v6 != hasV6) {
                hasV6 = v6
                if (engine.isRunning) sync()
            }
        }
    }

    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            engine.appsChanged()
            // An app that is installed again has to be left out again.
            val app = intent.data?.schemeSpecificPart
            if (intent.action == Intent.ACTION_PACKAGE_ADDED && app in link?.leftOut.orEmpty()) {
                link = null
                sync()
            }
        }
    }

    // ------------------------------------------------------------ what the engine asks

    private val host = object : Host {
        override val ownUid = Process.myUid()
        override val onWifi get() = this@NetworkService.onWifi

        override fun keepOut(socket: Int) {
            if (!protect(socket)) Log.w(TAG, "A socket stays unprotected")
        }

        override fun ownerOf(protocol: Int, from: Endpoint, to: Endpoint): Int {
            if (Build.VERSION.SDK_INT < 29 || protocol != TCP && protocol != UDP) return -1
            val source = InetSocketAddress(from.address, from.port)
            val target = InetSocketAddress(to.address, to.port)
            for (pause in LOOKUP_PAUSES) {
                Thread.sleep(pause)
                val uid = connectivity.getConnectionOwnerUid(protocol, source, target)
                if (uid != Process.INVALID_UID) return uid
            }
            return -1
        }

        override fun packagesOf(uid: Int): List<String> = packageManager.getPackagesForUid(uid)?.toList().orEmpty()
    }

    // ------------------------------------------------------------ what the launcher asks

    private val binder = object : INetwork.Stub() {
        override fun state(): String {
            val now = engine.state()
            val state = now.copy(
                phase = phase, since = since, tunnels = now.tunnels + paused.map { TunnelState(it, paused = true) }, privateDns = privateDns, lockdown = Build.VERSION.SDK_INT >= 29 && isLockdownEnabled,
            )
            return NetworkStore.json.encodeToString(NetworkState.serializer(), state)
        }

        override fun events(): String = NetworkStore.json.encodeToString(ListSerializer(Event.serializer()), journal.all())

        override fun clearEvents() = journal.clear()
    }

    override fun onBind(intent: Intent): IBinder? = if (intent.action == ACTION_ASK) binder else super.onBind(intent)

    // ------------------------------------------------------------ notifications

    private fun startForeground() = ServiceCompat.startForeground(
        this, NOTIFICATION, notification(CHANNEL, getString(R.string.network_notification_on)).setOngoing(true).setSilent(true).build(),
        if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
    )

    private fun tell(problem: Problem) {
        val note: Notification = notification(CHANNEL_PROBLEMS, getString(problem.text)).setAutoCancel(true)
            .setStyle(NotificationCompat.BigTextStyle().bigText(getString(problem.text))).build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_PROBLEM, note)
    }

    private fun notification(channel: String, text: String): NotificationCompat.Builder {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.network_name), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        manager.createNotificationChannel(NotificationChannel(CHANNEL_PROBLEMS, getString(R.string.network_channel_problems), NotificationManager.IMPORTANCE_DEFAULT))
        return NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.security_24px).setContentTitle(getString(R.string.network_name))
            .setContentText(text).setContentIntent(open(this)).setShowWhen(false)
    }

    companion object {
        private const val TAG = "NetworkService"
        internal const val ACTION_ASK = "local.escale.network.ASK"
        private const val CHANNEL = "network"
        private const val CHANNEL_PROBLEMS = "network_problems"
        private const val NOTIFICATION = 0x4e01
        private const val NOTIFICATION_PROBLEM = 0x4e02
        private const val TCP = 6

        /** WireGuard knocks every five seconds. */
        private const val TUNNEL_TRIAL = 12_000L
        private const val UDP = 17

        /** Right after it was opened, Android does not always know yet whose a connection is. */
        private val LOOKUP_PAUSES = longArrayOf(0, 15, 40, 100)

        /** Only until the network has told its own servers: Quad9. */
        private val FALLBACK_DNS = listOf("9.9.9.9", "149.112.112.112")

        /** Starts or stops the VPN, whichever the switch says, and makes it read the config again. */
        fun sync(context: Context) = context.startForegroundService(Intent(context, NetworkService::class.java))

        /** Escale's page for all this; the settings live in another module. */
        internal fun open(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0x4e00,
            Intent().setClassName(context.packageName, "de.mm20.launcher2.ui.settings.SettingsActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("de.mm20.launcher2.settings.ROUTE", Network.ROUTE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Why the VPN ended by itself. */
enum class Problem(val text: Int) {
    Revoked(R.string.network_problem_revoked),
    NoPermission(R.string.network_problem_permission),
    Crashes(R.string.network_problem_crashes),
    Engine(R.string.network_problem_engine),
}

/** After a restart of the phone and an update of Escale. Off while the switch is off. */
class NetworkBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!NetworkFiles.store(context).enabled) return
        try {
            NetworkService.sync(context)
        } catch (e: IllegalStateException) {
            Log.w("NetworkBootReceiver", "Android did not let the VPN start", e)
        }
    }
}

/** Where both processes find the files, outside Android's backup. */
internal object NetworkFiles {
    fun store(context: Context) = NetworkStore(File(context.noBackupFilesDir, "network"))

    /** Opens the lists and reads the tunnels that are on. What cannot be read is left out, and the page says so. */
    fun policy(store: NetworkStore): Policy {
        val config = store.read()
        return Policy(
            config,
            config.lists.filter { it.enabled }.mapNotNull { source -> BlockList.open(store.listFile(source.id))?.let { ActiveList(source.name, it) } },
            config.tunnels.filter { it.enabled }.mapNotNull { tunnel ->
                runCatching { ActiveTunnel(tunnel.id, tunnel.name, WireGuardConfig.parse(tunnel.config)) }.getOrNull()
            },
        )
    }
}
