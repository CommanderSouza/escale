// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Keeps folder sync running, like Navette's service. A "special use" foreground service: the
 * "data sync" type is cut off after 6 hours a day on Android 15 and later.
 */
class SyncService : Service() {
    private val folderSync: FolderSync by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val failing = mutableMapOf<String, Long>() // per pair: since when its runs fail
    private val warned = mutableMapOf<String, PairStatus.State>() // per pair: the problem last shown
    private lateinit var notes: Notifications

    override fun onCreate() {
        super.onCreate()
        running = true
        notes = Notifications(this, get())
        ServiceCompat.startForeground(
            this, Notifications.SERVICE_ID, notification(getString(R.string.sync_starting)),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        folderSync.startWatching()
        scope.launch {
            combine(folderSync.status, folderSync.online, folderSync.config) { status, online, config -> summary(status, online, config) }
                .distinctUntilChanged().collect { notes.show(Notifications.SERVICE_ID, notification(it)) }
        }
        scope.launch { folderSync.status.collect { warn(it) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        running = false
        scope.cancel()
        folderSync.stopWatching()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    /**
     * A pair that needs a hand says so once: at once when deletions wait for a forced sync, and
     * after half an hour of failed runs otherwise. The notice goes when the pair syncs again.
     */
    private fun warn(status: Map<String, PairStatus>) {
        for (name in warned.keys - status.keys) notes.cancel(Notifications.PROBLEM_ID, name)
        warned.keys.retainAll(status.keys)
        for ((name, pair) in status) when (pair.state) {
            PairStatus.State.Idle, PairStatus.State.Paused -> {
                failing -= name
                if (warned.remove(name) != null) notes.cancel(Notifications.PROBLEM_ID, name)
            }
            PairStatus.State.Error, PairStatus.State.Stopped -> {
                val stopped = pair.state == PairStatus.State.Stopped
                val since = failing.getOrPut(name) { System.currentTimeMillis() }
                if ((stopped || System.currentTimeMillis() - since >= 30 * 60_000) && warned[name] != pair.state) {
                    warned[name] = pair.state
                    val title = getString(if (stopped) R.string.sync_deletions_wait else R.string.sync_failing, name)
                    notes.show(Notifications.PROBLEM_ID, notes.build(Notifications.PROBLEMS, title, pair.error, name)
                        .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(pair.error)).setAutoCancel(true).build(), name)
                }
            }
            else -> {} // a run under way or no network says nothing yet
        }
    }

    private fun summary(status: Map<String, PairStatus>, online: Boolean, config: SyncConfig): String {
        val busy = status.entries.firstOrNull { it.value.state == PairStatus.State.Syncing }
        val failing = status.entries.filter { it.value.failed }
        val active = config.pairs.count { !it.paused }
        return when {
            busy != null -> getString(R.string.sync_service_syncing, busy.key, busy.value.done, busy.value.total)
            !online -> getString(R.string.sync_service_offline)
            failing.isNotEmpty() -> getString(R.string.sync_service_attention, failing.joinToString { it.key })
            else -> resources.getQuantityString(R.plurals.sync_service_watching, active, active)
        }
    }

    private fun notification(text: String) =
        notes.build(Notifications.SERVICE, getString(R.string.sync_name), text).setOngoing(true).build()

    companion object {
        @Volatile var running = false
            private set
    }
}

/** Starts the service after a reboot, even before Escale's home screen is opened, and after an update. */
class BootReceiver : BroadcastReceiver(), KoinComponent {
    private val folderSync: FolderSync by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // The login is read in the background; Android lets the service start for a while after this.
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                folderSync.start()
            } finally {
                pending.finish()
            }
        }
    }
}
