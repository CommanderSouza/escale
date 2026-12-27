// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.CalendarContract
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.automations.core.Appointment
import local.escale.automations.core.Condition
import local.escale.automations.core.Facts
import local.escale.automations.core.Place
import local.escale.automations.core.Power
import local.escale.automations.core.Screen
import local.escale.automations.core.Wifi
import java.util.TimeZone

/** A part of [Facts] that is watched only while an automation asks for it. */
internal sealed interface Watch {
    data object Charge : Watch
    data object Headphones : Watch
    data object Display : Watch
    data object WifiNetwork : Watch
    data object Internet : Watch
    data object BluetoothDevices : Watch
    data object AppInFront : Watch
    data object Modes : Watch
    data object Appointments : Watch
    data class Position(val place: Place) : Watch

    companion object {
        fun of(condition: Condition): Watch? = when (condition.kind) {
            Condition.POWER, Condition.BATTERY -> Charge
            Condition.HEADPHONES -> Headphones
            Condition.SCREEN -> Display
            Condition.WIFI -> WifiNetwork
            Condition.ONLINE -> Internet
            Condition.BLUETOOTH -> BluetoothDevices
            Condition.APP -> AppInFront
            Condition.MODE -> Modes
            Condition.CALENDAR -> Appointments
            Condition.PLACE -> Place.of(condition.values)?.let(::Position)
            else -> null
        }
    }
}

/** Looks at the phone. Everything here waits for Android to tell; the app on the screen is the only thing it has to ask for. */
internal class Phone(private val context: Context, private val has: (Need) -> Boolean) {
    private val main = Handler(Looper.getMainLooper())

    /** Follows what [watch] is about, as changes to the [Facts]. Ends with an error when Escale is not allowed to. */
    fun follow(watch: Watch): Flow<(Facts) -> Facts> = when (watch) {
        Watch.Charge -> broadcasts(Intent.ACTION_BATTERY_CHANGED).map { intent ->
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val power = when (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
                0 -> Power.None
                BatteryManager.BATTERY_PLUGGED_USB -> Power.Usb
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> Power.Wireless
                else -> Power.Cable
            }
            level to power
        }.distinctUntilChanged().map { (level, power) -> { facts: Facts -> facts.copy(battery = level.takeIf { it >= 0 }, power = power) } }
        Watch.Headphones -> headphones().set { copy(headphones = it) }
        Watch.Display -> screen().set { copy(screen = it) }
        Watch.WifiNetwork -> wifi().set { copy(wifi = it) }
        Watch.Internet -> internet().set { copy(online = it) }
        Watch.BluetoothDevices -> bluetooth().set { copy(bluetooth = it) }
        Watch.AppInFront -> app().set { copy(app = it) }
        Watch.Modes -> modes().set { copy(modes = it) }
        Watch.Appointments -> appointments().set { copy(calendar = it) }
        is Watch.Position -> position(watch.place).set { inside -> if (inside == null) this else copy(places = places + (watch.place.key to inside)) }
    }

    /** What nobody follows any more is not known any more. */
    fun forget(watch: Watch): (Facts) -> Facts = { facts ->
        when (watch) {
            Watch.Charge -> facts.copy(battery = null, power = null)
            Watch.Headphones -> facts.copy(headphones = null)
            Watch.Display -> facts.copy(screen = null)
            Watch.WifiNetwork -> facts.copy(wifi = null)
            Watch.Internet -> facts.copy(online = null)
            Watch.BluetoothDevices -> facts.copy(bluetooth = null)
            Watch.AppInFront -> facts.copy(app = null)
            Watch.Modes -> facts.copy(modes = emptyMap())
            Watch.Appointments -> facts.copy(calendar = null)
            is Watch.Position -> facts.copy(places = facts.places - watch.place.key)
        }
    }

    private fun <T> Flow<T>.set(change: Facts.(T) -> Facts): Flow<(Facts) -> Facts> = distinctUntilChanged().map { value -> { facts: Facts -> facts.change(value) } }

    /** Also the last one, for those that Android keeps. [exported] is for what Bluetooth sends, which is not Android's core. */
    private fun broadcasts(vararg actions: String, exported: Boolean = false): Flow<Intent> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(intent)
            }
        }
        val filter = IntentFilter().apply { actions.forEach(::addAction) }
        ContextCompat.registerReceiver(context, receiver, filter, if (exported) ContextCompat.RECEIVER_EXPORTED else ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }

    private fun headphones(): Flow<Boolean> = callbackFlow {
        val audio = context.getSystemService(AudioManager::class.java)
        val callback = object : AudioDeviceCallback() {
            private fun look() {
                trySend(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONES })
            }

            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = look()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = look()
        }
        // Android calls it at once with those that are there.
        audio.registerAudioDeviceCallback(callback, main)
        awaitClose { audio.unregisterAudioDeviceCallback(callback) }
    }

    private fun screen(): Flow<Screen> = broadcasts(Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT)
        .map { intent ->
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> Screen.Off
                Intent.ACTION_USER_PRESENT -> Screen.Unlocked
                else -> screenNow()
            }
        }.onStart { emit(screenNow()) }

    private fun screenNow() = when {
        !context.getSystemService(PowerManager::class.java).isInteractive -> Screen.Off
        context.getSystemService(KeyguardManager::class.java).isKeyguardLocked -> Screen.Locked
        else -> Screen.Unlocked
    }

    private fun wifi(): Flow<Wifi> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val now = mutableMapOf<Network, String?>()
        fun tell() = trySend(if (now.isEmpty()) Wifi(false) else Wifi(true, now.values.firstNotNullOfOrNull { it }))
        fun changed(network: Network, capabilities: NetworkCapabilities) {
            @Suppress("DEPRECATION")
            val info = if (Build.VERSION.SDK_INT >= 31) capabilities.transportInfo as? WifiInfo else context.applicationContext.getSystemService(WifiManager::class.java).connectionInfo
            now[network] = info?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID } ?: now[network]
            tell()
        }
        fun lost(network: Network) {
            now.remove(network)
            tell()
        }
        val callback = if (Build.VERSION.SDK_INT >= 31) object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = changed(network, capabilities)
            override fun onLost(network: Network) = lost(network)
        } else object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = changed(network, capabilities)
            override fun onLost(network: Network) = lost(network)
        }
        // Android says nothing when there is no Wi-Fi.
        @Suppress("DEPRECATION")
        val any = connectivity.allNetworks.any { connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        if (!any) trySend(Wifi(false))
        connectivity.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback, main)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }

    private fun internet(): Flow<Boolean> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            }

            override fun onLost(network: Network) {
                trySend(false)
            }
        }
        if (connectivity.activeNetwork == null) trySend(false)
        connectivity.registerDefaultNetworkCallback(callback, main)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }

    @SuppressLint("MissingPermission")
    private fun bluetooth(): Flow<Set<String>> = callbackFlow {
        // Without it, Android's answer about the connected devices is an error on the main thread, and the home screen would end.
        if (!has(Need.Bluetooth)) throw SecurityException("No access to Bluetooth")
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return@callbackFlow awaitClose()
        val connected = mutableSetOf<String>()
        fun tell() = trySend(connected.toSet())
        // Only audio devices and the like can be asked for; the others are known from when they come.
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                connected += proxy.connectedDevices.map { it.address }
                adapter.closeProfileProxy(profile, proxy)
                tell()
            }

            override fun onServiceDisconnected(profile: Int) = Unit
        }
        val receiver = launch {
            broadcasts(BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothAdapter.ACTION_STATE_CHANGED, exported = true).collect { intent ->
                val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)?.address
                when (intent.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> device?.let(connected::add)
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> device?.let(connected::remove)
                    else -> if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0) == BluetoothAdapter.STATE_OFF) connected.clear()
                }
                tell()
            }
        }
        val asked = adapter.isEnabled && listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP).map { adapter.getProfileProxy(context, listener, it) }.any { it }
        if (!asked) tell()
        awaitClose { receiver.cancel() }
    }.flowOn(Dispatchers.Main)

    /**
     * The app on the screen. Android has no message for that, but Escale knows by itself when its own screens are in front,
     * and nothing is in front while the screen is off. So it only asks while another app is used.
     */
    private fun app(): Flow<String> = channelFlow {
        if (!has(Need.Usage)) throw SecurityException("No access to the usage data")
        val usage = context.getSystemService(UsageStatsManager::class.java)
        // Far enough back for an app that was opened before Escale looked for the first time.
        var since = System.currentTimeMillis() - 12 * 3_600_000L
        var last: String? = null
        combine(screen(), escaleInFront()) { screen, own -> screen to own }.distinctUntilChanged().collectLatest { (screen, own) ->
            if (screen == Screen.Off) return@collectLatest send("")
            if (own) return@collectLatest send(context.packageName)
            while (true) {
                val now = System.currentTimeMillis()
                // Half a day of events is too much for the main thread.
                withContext(Dispatchers.IO) {
                    val events = usage.queryEvents(since, now + 1000)
                    val event = UsageEvents.Event()
                    while (events.getNextEvent(event)) if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) last = event.packageName
                }
                last?.let { send(it) }
                // Android writes an event down a moment after it happened.
                since = now - 3000
                delay(ASK_EVERY)
            }
        }
    }.flowOn(Dispatchers.Main.immediate).conflate()

    private fun escaleInFront(): Flow<Boolean> = callbackFlow {
        val app = context.applicationContext as Application
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                trySend(true)
            }

            override fun onActivityPaused(activity: Activity) {
                trySend(false)
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        trySend(false)
        app.registerActivityLifecycleCallbacks(callbacks)
        awaitClose { app.unregisterActivityLifecycleCallbacks(callbacks) }
    }

    private fun modes(): Flow<Map<String, Boolean>> = broadcasts(
        PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, Intent.ACTION_AIRPLANE_MODE_CHANGED, NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED, AudioManager.RINGER_MODE_CHANGED_ACTION,
    ).map { modesNow() }.onStart { emit(modesNow()) }

    private fun modesNow(): Map<String, Boolean> {
        val ringer = context.getSystemService(AudioManager::class.java).ringerMode
        return mapOf(
            "saver" to context.getSystemService(PowerManager::class.java).isPowerSaveMode,
            "airplane" to (Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1),
            "dnd" to (context.getSystemService(NotificationManager::class.java).currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }),
            "silent" to (ringer == AudioManager.RINGER_MODE_SILENT),
            "vibrate" to (ringer == AudioManager.RINGER_MODE_VIBRATE),
        )
    }

    private fun appointments(): Flow<List<Appointment>> = callbackFlow {
        val observer = object : ContentObserver(main) {
            override fun onChange(self: Boolean) {
                trySend(Unit)
            }
        }
        context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
        val looking = launch {
            while (true) {
                trySend(Unit)
                delay(6 * 3_600_000L)
            }
        }
        awaitClose {
            looking.cancel()
            context.contentResolver.unregisterContentObserver(observer)
        }
    }.conflate().map { appointmentsNow() }.flowOn(Dispatchers.IO)

    /** Those of today and tomorrow. */
    private fun appointmentsNow(): List<Appointment> {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, now - DAY) }.also { ContentUris.appendId(it, now + 2 * DAY) }.build()
        val columns = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.AVAILABILITY, CalendarContract.Instances.STATUS, CalendarContract.Instances.SELF_ATTENDEE_STATUS,
        )
        val found = mutableListOf<Appointment>()
        context.contentResolver.query(uri, columns, null, null, null)?.use { row ->
            while (row.moveToNext()) {
                if (row.getInt(6) == CalendarContract.Events.STATUS_CANCELED && !row.isNull(6) || row.getInt(7) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                val allDay = row.getInt(4) != 0
                // Whole days are kept in UTC, and meant for wherever the phone is.
                fun time(column: Int) = row.getLong(column).let { if (allDay) it - TimeZone.getDefault().getOffset(it) else it }
                found += Appointment(row.getString(0).orEmpty(), row.getString(1).orEmpty(), time(2), time(3), allDay, row.getInt(5) != CalendarContract.Events.AVAILABILITY_FREE)
            }
        }
        return found
    }

    @SuppressLint("MissingPermission")
    private fun position(place: Place): Flow<Boolean?> = callbackFlow {
        if (!has(Need.Location)) throw SecurityException("No access to the location")
        val manager = context.getSystemService(LocationManager::class.java)
        var inside: Boolean? = null
        var asking: Job? = null

        lateinit var ask: (Long) -> Unit
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val distance = FloatArray(1).also { Location.distanceBetween(location.latitude, location.longitude, place.latitude, place.longitude, it) }[0].toDouble()
                inside = Place.isInside(distance, if (location.hasAccuracy()) location.accuracy.toDouble() else 0.0, place.radius, inside)
                trySend(inside)
                ask(pauseAt(distance - place.radius, inside))
            }

            // Without these, older Androids end with an error.
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        var every = 0L
        ask = { wanted ->
            if (wanted != every) {
                every = wanted
                manager.removeUpdates(listener)
                provider(manager)?.let { manager.requestLocationUpdates(it, wanted, 0f, listener, Looper.getMainLooper()) }
            }
        }
        asking = launch(Dispatchers.Main) {
            provider(manager)?.let(manager::getLastKnownLocation)?.takeIf { System.currentTimeMillis() - it.time < 5 * 60_000 }?.let(listener::onLocationChanged)
            if (every == 0L) ask(NEAR)
            // Turning the location on or off changes who can be asked.
            broadcasts(LocationManager.PROVIDERS_CHANGED_ACTION).collect {
                every = 0
                ask(NEAR)
            }
        }
        awaitClose {
            asking.cancel()
            manager.removeUpdates(listener)
        }
    }

    /** The most economical one that is there. microG or Google may bring "network"; "fused" is part of Android 12. */
    private fun provider(manager: LocationManager) =
        listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) }

    companion object {
        private const val ASK_EVERY = 1500L
        private const val DAY = 86_400_000L
        private const val NEAR = 60_000L

        /** Far away, there is no hurry to look again: nobody travels faster than 35 metres a second for long, but by plane. */
        internal fun pauseAt(distance: Double, inside: Boolean?): Long = when {
            inside == true -> 3 * NEAR
            distance > 20_000 -> 10 * NEAR
            distance > 6_000 -> 3 * NEAR
            else -> NEAR
        }

        private val HEADPHONES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
        )
    }
}

/** Follows whatever is asked for, and nothing else. [change] gets each change to the [Facts]. */
internal class Watcher(private val scope: CoroutineScope, private val phone: Phone, private val change: ((Facts) -> Facts) -> Unit) {
    private val jobs = mutableMapOf<Watch, Job>()

    /** Called with the same scope's confinement each time. [again] starts those over that ended, as after a permission was given. */
    fun follow(wanted: Set<Watch>, again: Boolean = false) {
        for (watch in jobs.keys - wanted) {
            jobs.remove(watch)?.cancel()
            change(phone.forget(watch))
        }
        for (watch in wanted) {
            val job = jobs[watch]
            if (job != null && (job.isActive || !again)) continue
            jobs[watch] = scope.launch {
                try {
                    phone.follow(watch).collect(change)
                } catch (e: SecurityException) { // not allowed (any more); the automation's page says what is missing
                    Log.i("Escale", "Cannot follow $watch: ${e.message}")
                    change(phone.forget(watch))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) { // phones differ, and the home screen must not end because of one of them
                    Log.e("Escale", "Could not follow $watch", e)
                    change(phone.forget(watch))
                }
            }
        }
    }
}
