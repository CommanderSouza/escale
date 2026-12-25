// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.widget.Toast
import androidx.core.app.ServiceCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import local.escale.ntfy.core.Action
import org.koin.android.ext.android.inject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Keeps the connections to the servers open, so that messages arrive at once. A "special use" foreground service:
 * the "data sync" type is cut off after 6 hours a day on Android 15 and later.
 */
class NtfyService : Service() {
    private val ntfy: Ntfy by inject()
    private val notifications: Notifications by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        running = true
        ServiceCompat.startForeground(
            this, Notifications.SERVICE_ID, notifications.service(getString(R.string.ntfy_connecting)),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        scope.launch(Dispatchers.Default) { ntfy.listen() }
        scope.launch {
            ntfy.connections.map(::summary).distinctUntilChanged().collect { notifications.showService(it) }
        }
    }

    private fun summary(connections: Map<String, Connection>): String {
        val broken = connections.filterValues { it is Connection.Broken }.keys
        return when {
            broken.isNotEmpty() -> getString(R.string.ntfy_no_connection, broken.joinToString { it.substringAfter("://") })
            connections.values.any { it == Connection.Connecting } || connections.isEmpty() -> getString(R.string.ntfy_connecting)
            else -> getString(R.string.ntfy_connected)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    companion object {
        @Volatile var running = false
            private set
    }
}

/** Every quarter of an hour: starts the service again if Android ended it, and asks for what it could not receive. */
class NtfyWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters), KoinComponent {
    private val ntfy: Ntfy by inject()

    override suspend fun doWork(): Result {
        ntfy.ensureRunning()
        ntfy.catchUp()
        return Result.success()
    }
}

/** Starts the service after a reboot, even before Escale's home screen is opened, and after an update. */
class BootReceiver : BroadcastReceiver(), KoinComponent {
    private val ntfy: Ntfy by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // The topics are read in the background; Android lets the service start for a while after this.
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ntfy.ensureRunning()
            } finally {
                pending.finish()
            }
        }
    }
}

/** The buttons of a message that do something without opening anything. */
class ActionReceiver : BroadcastReceiver(), KoinComponent {
    private val ntfy: Ntfy by inject()
    private val notifications: Notifications by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val inbox = ntfy.inbox.filterNotNull().first()
                val message = inbox.messages.find { it.id == intent.getStringExtra(ID) && it.server == intent.getStringExtra(SERVER) } ?: return@launch
                val action = message.actions.getOrNull(intent.getIntExtra(INDEX, -1))?.takeIf { it.works } ?: return@launch
                when (action.action) {
                    Action.COPY -> context.copy(action)
                    // Android gives a button about ten seconds.
                    Action.HTTP -> if (withTimeoutOrNull(9_000) { ntfy.act(action) == null } != true) {
                        Toast.makeText(context, context.getString(R.string.ntfy_action_failed, action.label), Toast.LENGTH_LONG).show()
                        return@launch
                    }
                }
                if (action.clear) notifications.cancel(message)
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        const val SERVER = "server"
        const val ID = "id"
        const val INDEX = "index"
    }
}

/** What a "copy" button does. */
fun Context.copy(action: Action) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(action.label, action.value))
    // Newer versions of Android show it themselves.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.scan_copied, Toast.LENGTH_SHORT).show()
}
