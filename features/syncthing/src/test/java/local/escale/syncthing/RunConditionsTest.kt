// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.content.SyncStatusObserver
import android.content.pm.PackageInfo
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.BatteryManager
import android.os.Looper
import android.os.PowerManager
import org.robolectric.RuntimeEnvironment
import com.nutomic.syncthingandroid.SyncthingApp
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.service.RunConditionMonitor
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowNetworkInfo
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Robolectric has no service behind the observer of Android's own sync switch. */
@Implements(ContentResolver::class)
class NoSyncObserver : ShadowContentResolver() {
    companion object {
        @JvmStatic
        @Implementation
        fun addStatusChangeListener(mask: Int, callback: SyncStatusObserver): Any = callback

        @JvmStatic
        @Implementation
        fun removeStatusChangeListener(handle: Any) = Unit
    }
}

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], shadows = [NoSyncObserver::class])
class RunConditionsTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    private fun set(vararg values: Pair<String, Any>) = SyncthingApp.preferences(context).edit().apply {
        for ((key, value) in values) when (value) {
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is String -> putString(key, value)
        }
    }.commit()

    private fun network(type: Int?) {
        val info = type?.let { ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, it, 0, true, NetworkInfo.State.CONNECTED) }
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(info)
    }

    private fun battery(percent: Int, plugged: Boolean) = context.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, percent).putExtra(BatteryManager.EXTRA_SCALE, 100)
            .putExtra(BatteryManager.EXTRA_PLUGGED, if (plugged) BatteryManager.BATTERY_PLUGGED_AC else 0),
    )

    /** What a new monitor decides about the conditions as they are now. */
    private fun shouldRun(): Boolean {
        var decision = false
        val monitor = RunConditionMonitor(context, { decision = it }, {})
        shadowOf(Looper.getMainLooper()).idle()
        monitor.shutdown()
        return decision
    }

    @Test
    fun itRunsOnWifiAndNotOnMobileData() {
        network(ConnectivityManager.TYPE_WIFI)
        set(Constants.PREF_RUN_ON_METERED_WIFI to true)
        assertTrue(shouldRun())
        network(ConnectivityManager.TYPE_MOBILE)
        assertFalse(shouldRun())
        set(Constants.PREF_RUN_ON_MOBILE_DATA to true)
        assertTrue(shouldRun())
        network(null)
        assertFalse(shouldRun())
    }

    @Test
    fun theButtonsWinOverTheConditions() {
        network(null)
        set(Constants.PREF_BTNSTATE_FORCE_START_STOP to Constants.BTNSTATE_FORCE_START)
        assertTrue(shouldRun())
        network(ConnectivityManager.TYPE_WIFI)
        set(Constants.PREF_RUN_ON_METERED_WIFI to true, Constants.PREF_BTNSTATE_FORCE_START_STOP to Constants.BTNSTATE_FORCE_STOP)
        assertFalse(shouldRun())
    }

    @Test
    fun relaisWinsOverEverything() {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = "local.relais.android" })
        set(Constants.PREF_BTNSTATE_FORCE_START_STOP to Constants.BTNSTATE_FORCE_START)
        assertFalse(shouldRun())
    }

    @Test
    fun theBatteryCounts() {
        network(ConnectivityManager.TYPE_WIFI)
        set(Constants.PREF_RUN_ON_METERED_WIFI to true, Constants.PREF_MINIMUM_BATTERY_LEVEL to 30)
        battery(20, plugged = false)
        assertFalse(shouldRun())
        battery(20, plugged = true)
        assertTrue(shouldRun())
        battery(80, plugged = false)
        assertTrue(shouldRun())
        set(Constants.PREF_POWER_SOURCE to Constants.PowerSource.CHARGER)
        assertFalse(shouldRun())
    }

    @Test
    fun batterySaverStopsIt() {
        network(ConnectivityManager.TYPE_WIFI)
        set(Constants.PREF_RUN_ON_METERED_WIFI to true)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        assertFalse(shouldRun())
        set(Constants.PREF_RESPECT_BATTERY_SAVING to false)
        assertTrue(shouldRun())
    }

    @Test
    fun noJobOfTheRestOfEscaleIsCancelled() {
        val jobs = context.getSystemService(android.app.job.JobScheduler::class.java)
        val component = android.content.ComponentName(context, "androidx.work.impl.background.systemjob.SystemJobService")
        jobs.schedule(android.app.job.JobInfo.Builder(4711, component).setMinimumLatency(1000).build())
        shouldRun()
        assertEquals(listOf(4711), jobs.allPendingJobs.map { it.id })
    }
}
