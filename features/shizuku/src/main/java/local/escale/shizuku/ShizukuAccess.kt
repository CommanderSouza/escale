// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider

enum class ShizukuState { NotInstalled, NotRunning, NotAllowed, Ready }

/** The Shizuku that runs: its version, and whether it has root or what adb has. */
data class RunningShizuku(val version: String, val root: Boolean)

/** Escale's connection to the installed Shizuku app. The helper starts at the first use and ends with Escale. */
class ShizukuAccess(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(ShizukuState.NotInstalled)
    val state: StateFlow<ShizukuState> = _state

    private val _running = MutableStateFlow<RunningShizuku?>(null)

    /** Null while it does not run. */
    val running: StateFlow<RunningShizuku?> = _running

    private val connecting = Mutex()
    @Volatile private var helper: IHelper? = null

    private val service = Shizuku.UserServiceArgs(ComponentName(context, Helper::class.java))
        .daemon(false).tag("helper").processNameSuffix("shizuku").version(VERSION)

    init {
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener { helper = null; refresh() }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
        refresh()
    }

    fun refresh() {
        _running.value = try {
            if (Shizuku.pingBinder()) RunningShizuku("${Shizuku.getVersion()}.${Shizuku.getServerPatchVersion().coerceAtLeast(0)}", Shizuku.getUid() == 0) else null
        } catch (e: Exception) {
            // It ended between the two questions
            null
        }
        _state.value = when {
            !Shizuku.pingBinder() -> if (manager() == null) ShizukuState.NotInstalled else ShizukuState.NotRunning
            Shizuku.isPreV11() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuState.NotAllowed
            else -> ShizukuState.Ready
        }
    }

    /** The app that provides Shizuku: the original or a fork that takes its place. */
    fun manager(): String? = try {
        context.packageManager.getPermissionInfo(ShizukuProvider.PERMISSION, 0).packageName
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Opens Shizuku's own pages. Null when it is not installed. */
    fun settings(): Intent? = manager()?.let { context.packageManager.getLaunchIntentForPackage(it) }

    /** Whether the installed Shizuku shows no icon among the apps, so that Escale's settings have to lead to it. */
    fun isWithoutIcon(): Boolean {
        val manager = manager() ?: return false
        val icon = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(manager)
        return context.packageManager.queryIntentActivities(icon, 0).isEmpty()
    }

    /** Asks for Escale to be let in. False when the answer was "never": then only Shizuku's own list can change it. */
    fun request(): Boolean {
        if (!Shizuku.pingBinder() || Shizuku.isPreV11() || Shizuku.shouldShowRequestPermissionRationale()) return false
        Shizuku.requestPermission(0)
        return true
    }

    val isReady get() = state.value == ShizukuState.Ready

    fun lockScreen() {
        scope.launch { use { lockScreen() } }
    }

    fun openRecents() {
        scope.launch { use { recents() } }
    }

    /** Null when all went well, or what went wrong. */
    suspend fun use(action: IHelper.() -> String?): String? = withContext(Dispatchers.IO) {
        try {
            connect().action()
        } catch (e: Exception) {
            Log.w("Shizuku", "Shizuku did not answer", e)
            e.message ?: e.javaClass.simpleName
        }
    }

    private suspend fun connect(): IHelper = connecting.withLock {
        helper?.takeIf { it.asBinder().pingBinder() } ?: withTimeout(15_000) {
            val answer = CompletableDeferred<IHelper>()
            Shizuku.bindUserService(service, object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    answer.complete(IHelper.Stub.asInterface(binder))
                }

                override fun onServiceDisconnected(name: ComponentName) {
                    helper = null
                }
            })
            answer.await().also { helper = it }
        }
    }

    private companion object {
        /** To be raised with every change of [Helper], or an old one may answer. */
        const val VERSION = 4
    }
}
