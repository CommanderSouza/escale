// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.net.VpnService
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.location.LocationManagerCompat
import de.mm20.launcher2.ktx.checkPermission
import de.mm20.launcher2.notifications.NotificationService
import local.escale.shizuku.IHelper
import local.escale.shizuku.ShizukuAccess

/** Tells what is there, and what leads to the rest. Nothing is asked for before an automation needs it. */
class Needs(private val context: Context, private val shizuku: ShizukuAccess) {
    fun has(need: Need): Boolean = when (need) {
        Need.Notify -> NotificationManagerCompat.from(context).areNotificationsEnabled()
        Need.Listen -> context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
        Need.Location -> context.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        Need.LocationAlways -> Build.VERSION.SDK_INT < 29 || context.checkPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        Need.LocationOn -> LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java))
        Need.Bluetooth -> Build.VERSION.SDK_INT < 31 || context.checkPermission(Manifest.permission.BLUETOOTH_CONNECT)
        Need.Calendar -> context.checkPermission(Manifest.permission.READ_CALENDAR)
        Need.Usage -> usage()
        Need.DoNotDisturb -> context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        Need.Settings -> Settings.System.canWrite(context)
        Need.Files -> if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else context.checkPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        Need.LocalNetwork -> Build.VERSION.SDK_INT < 37 || context.checkPermission(Manifest.permission.ACCESS_LOCAL_NETWORK)
        Need.Nfc -> NfcAdapter.getDefaultAdapter(context)?.isEnabled == true
        Need.Vpn -> VpnService.prepare(context) == null
        Need.Battery -> context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        Need.Shizuku -> {
            shizuku.refresh()
            shizuku.isReady
        }
    }

    private fun usage(): Boolean {
        val operations = context.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION") // for Android 9 and older
        return operations.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** What Android asks the user about in a dialog; empty when it has a page for it. */
    fun permissions(need: Need): List<String> = when (need) {
        Need.Notify -> if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        Need.Location -> listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        // From Android 11 on this leads to a page by itself.
        Need.LocationAlways -> if (Build.VERSION.SDK_INT >= 29) listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else emptyList()
        Need.Bluetooth -> if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()
        Need.Calendar -> listOf(Manifest.permission.READ_CALENDAR)
        Need.Files -> if (Build.VERSION.SDK_INT < 30) listOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE) else emptyList()
        Need.LocalNetwork -> if (Build.VERSION.SDK_INT >= 37) listOf(Manifest.permission.ACCESS_LOCAL_NETWORK) else emptyList()
        else -> emptyList()
    }

    /** Android's pages for it, the closest first: not every phone has them all. */
    fun pages(need: Need): List<Intent> {
        val own = Uri.fromParts("package", context.packageName, null)
        val app = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, own)
        return when (need) {
            Need.Notify -> listOf(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName), app)
            Need.Listen -> listOf(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            Need.LocationOn -> listOf(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            Need.Usage -> listOf(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, own), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            Need.DoNotDisturb -> listOf(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            Need.Settings -> listOf(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, own))
            Need.Files -> if (Build.VERSION.SDK_INT >= 30) listOf(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, own)) else listOf(app)
            Need.Nfc -> listOf(Intent(Settings.ACTION_NFC_SETTINGS))
            Need.Battery -> listOf(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, own), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            Need.Vpn -> listOfNotNull(VpnService.prepare(context))
            else -> listOf(app)
        }
    }

    /** How Shizuku gives it, without a page; null when it cannot. */
    fun give(need: Need): (IHelper.() -> String?)? = when (need) {
        Need.Listen -> { -> listenToNotifications(ComponentName(context, NotificationService::class.java).flattenToString()) }
        Need.Usage -> { -> allow("GET_USAGE_STATS") }
        Need.DoNotDisturb -> { -> allowQuiet() }
        Need.Settings -> { -> allow("WRITE_SETTINGS") }
        Need.Files if (Build.VERSION.SDK_INT >= 30) -> { -> allow("MANAGE_EXTERNAL_STORAGE") }
        Need.Battery -> { -> background(context.packageName, true, true) }
        Need.LocationOn -> { -> turn("location", true) }
        Need.Nfc -> { -> turn("nfc", true) }
        else -> permissions(need).takeIf { it.isNotEmpty() }?.let { all -> { -> all.firstNotNullOfOrNull { grant(it) } } }
    }

    /** Whether Escale may open something while another app is in front: Android lets the home screen in use do that. */
    fun mayOpen(): Boolean = when {
        Build.VERSION.SDK_INT < 29 -> true
        context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME) -> true
        else -> Settings.canDrawOverlays(context)
    }
}
