// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val networkModule = module {
    single { Network(androidContext()) }
}

/** The only door to the network's process for the rest of Escale. */
class Network(private val context: Context) {
    private val store = NetworkFiles.store(context)
    private val lists = Lists(store)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val one = Mutex()
    private val mutableConfig = MutableStateFlow(store.read())
    private val mutableEnabled = MutableStateFlow(store.enabled)

    val config: StateFlow<NetworkConfig> = mutableConfig.asStateFlow()

    /** Whether the switch is on. The VPN's process turns it off too, see [look]. */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()
    val listStates: StateFlow<Map<String, ListState>> get() = lists.states
    val listsLoading: StateFlow<Set<String>> get() = lists.loading

    /** Why it ended by itself, null when it did not. */
    val problem: Problem? get() = store.problem

    /** Reads the switch again, which Android may have moved. */
    fun look() {
        mutableEnabled.value = store.enabled
    }

    /** Android's question to the user, to be started for a result; null when it was answered with yes. */
    fun permission(): Intent? = VpnService.prepare(context)

    fun setEnabled(on: Boolean) {
        store.enabled = on
        store.problem = null
        mutableEnabled.value = on
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, NetworkBootReceiver::class.java),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
        ListWorker.schedule(context, on)
        tellService()
        if (on) scope.launch { refreshLists(all = false) }
    }

    /** Starts it again if Android ended it, when Escale comes to the front. */
    fun ensureRunning() {
        look()
        if (enabled.value) tellService()
    }

    fun change(edit: (NetworkConfig) -> NetworkConfig) {
        scope.launch {
            one.withLock {
                val old = mutableConfig.value
                val new = edit(old)
                if (new == old) return@launch
                store.write(new)
                mutableConfig.value = new
            }
            if (enabled.value) {
                tellService()
                refreshLists(all = false)
            }
        }
    }

    /** Adds a tunnel, off at first, and tells its number. */
    fun addTunnel(name: String, text: String): Int {
        val id = (config.value.tunnels.maxOfOrNull { it.id } ?: 0) + 1
        change { it.copy(tunnels = it.tunnels + Tunnel(id, name, text)) }
        return id
    }

    fun changeTunnel(id: Int, edit: (Tunnel) -> Tunnel) =
        change { all -> all.copy(tunnels = all.tunnels.map { if (it.id == id) edit(it) else it }) }

    /** Fetches lists: the missing ones, or whatever is new in [all] of them. */
    suspend fun refreshLists(all: Boolean) {
        if (lists.refresh(config.value.lists, all) && enabled.value) tellService()
    }

    private fun tellService() = try {
        NetworkService.sync(context)
        Unit
    } catch (e: IllegalStateException) { // Escale is not in front
        Log.w("Network", "Android did not let the VPN start", e)
        Unit
    }

    // ------------------------------------------------------------ the running service

    /** The service's binder while it runs. Never starts it. */
    private val service: Flow<INetwork?> = callbackFlow {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                trySend(INetwork.Stub.asInterface(binder))
            }

            override fun onServiceDisconnected(name: ComponentName) {
                trySend(null)
            }
        }
        trySend(null)
        context.bindService(Intent(context, NetworkService::class.java).setAction(NetworkService.ACTION_ASK), connection, 0)
        awaitClose { context.unbindService(connection) }
    }

    private fun <T> ask(whenOff: T, question: (INetwork) -> T): Flow<T> = service.transformLatest { service ->
        if (service == null) {
            look()
            emit(whenOff)
            awaitCancellation()
        }
        while (true) {
            emit(try {
                question(service)
            } catch (_: RemoteException) {
                whenOff
            })
            look()
            delay(1000)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** How it is doing, once a second. */
    val state: Flow<NetworkState> = ask(NetworkState()) { NetworkStore.json.decodeFromString(NetworkState.serializer(), it.state()) }

    /** The last connections and questions, newest first. */
    val events: Flow<List<Event>> = ask(emptyList()) { service ->
        NetworkStore.json.decodeFromString(ListSerializer(Event.serializer()), service.events()).also { lastService = service }
    }

    @Volatile
    private var lastService: INetwork? = null

    suspend fun clearEvents() = withContext(Dispatchers.IO) {
        try {
            lastService?.clearEvents()
        } catch (_: RemoteException) {
            // Then they are gone anyway.
        }
    }

    companion object {
        /** Must match SettingsActivity. */
        const val ROUTE = "settings/integrations/network"
        private const val PROCESS = ":network"

        /** Whether this is the VPN's own process, which needs nothing of the launcher. */
        fun isNetworkProcess(application: Application): Boolean {
            val name = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
            else application.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty().firstOrNull { it.pid == Process.myPid() }?.processName
            return name?.endsWith(PROCESS) == true
        }
    }
}
