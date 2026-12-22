package local.escale.localsend

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Keeps LocalSend reachable. Devices are listened for only while the screen is on, because that
 * keeps Wi-Fi awake for every multicast packet; files from a device that already knows this one
 * arrive at any time.
 */
class LocalSendService : Service() {
    private val localSend: LocalSend by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val multicast by lazy {
        applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("escale:localsend").apply { setReferenceCounted(false) }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = listen(intent.action == Intent.ACTION_SCREEN_ON)
    }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = localSend.networkChanged()
        override fun onLost(network: Network) = localSend.networkChanged()
    }

    private fun listen(on: Boolean) {
        if (on) {
            multicast.acquire()
            localSend.announce()
        } else if (multicast.isHeld) multicast.release()
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        val notes = Notifications(this, get())
        ServiceCompat.startForeground(
            this, Notifications.SERVICE_ID, notes.service(Build.MODEL.orEmpty(), null),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        localSend.start()
        scope.launch {
            combine(localSend.name, localSend.error, notes::service).collect {
                try {
                    NotificationManagerCompat.from(this@LocalSendService).notify(Notifications.SERVICE_ID, it)
                } catch (_: SecurityException) {
                }
            }
        }
        registerReceiver(screen, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) })
        getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
            network,
        )
        listen(getSystemService(PowerManager::class.java).isInteractive)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY
    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        running = false
        unregisterReceiver(screen)
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        if (multicast.isHeld) multicast.release()
        scope.cancel()
        localSend.stop()
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
            private set
    }
}

/** Starts the service after a reboot, even before Escale's home screen is opened, and after an update. */
class BootReceiver : BroadcastReceiver(), KoinComponent {
    private val localSend: LocalSend by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) localSend.ensureRunning()
    }
}

/** The buttons of the notifications. */
class AnswerReceiver : BroadcastReceiver(), KoinComponent {
    private val localSend: LocalSend by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("id", 0)
        val value = intent.getStringExtra("value").orEmpty()
        when (intent.action) {
            ACCEPT -> localSend.answer(value, true)
            DECLINE -> localSend.answer(value, false)
            STOP_RECEIVING -> localSend.cancelReceiving(value)
            STOP_SENDING -> localSend.cancelSending(id)
            COPY -> {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, value))
                NotificationManagerCompat.from(context).cancel(id)
            }
        }
    }

    internal companion object {
        const val ACCEPT = "accept"
        const val DECLINE = "decline"
        const val STOP_RECEIVING = "stop-receiving"
        const val STOP_SENDING = "stop-sending"
        const val COPY = "copy"
    }
}
