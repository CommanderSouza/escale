// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.nutomic.syncthingandroid.SyncthingApp
import com.nutomic.syncthingandroid.receiver.BootReceiver
import com.nutomic.syncthingandroid.service.SyncthingService
import com.nutomic.syncthingandroid.util.PermissionUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The switch: nothing of Syncthing exists while it is off. */
object SyncthingControl {
    private const val TAG = "SyncthingControl"
    internal const val PREF_ENABLED = "escale_enabled"

    /** The activity behind "Save to Syncthing", in the module with the screens. */
    private const val SHARE_ACTIVITY = "de.mm20.launcher2.ui.sync.SyncthingShareActivity"

    private val counter = MutableStateFlow(0)

    /** A new value whenever something about Syncthing changed. */
    val changes: StateFlow<Int> = counter.asStateFlow()

    @JvmStatic
    fun changed() = counter.update { it + 1 }

    fun isEnabled(context: Context): Boolean = SyncthingApp.preferences(context).getBoolean(PREF_ENABLED, false)

    /**
     * Starts the service, which follows the run conditions. False when Syncthing is off, when
     * Relais is still installed, or when Android does not allow a start now.
     */
    @JvmStatic
    fun startService(context: Context): Boolean {
        if (!isEnabled(context) || RelaisGuard.isInstalled(context)) return false
        if (!PermissionUtil.haveStoragePermission(context)) {
            SyncthingApp.notifications(context).showStoragePermissionRevokedNotification()
            return false
        }
        return try {
            context.startForegroundService(Intent(context, SyncthingService::class.java))
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Android did not let Syncthing start", e)
            false
        }
    }

    internal fun setEnabled(context: Context, enabled: Boolean) {
        SyncthingApp.preferences(context).edit().putBoolean(PREF_ENABLED, enabled).commit()
        val boot = ComponentName(context, BootReceiver::class.java)
        for (component in listOf(boot, ComponentName(context.packageName, SHARE_ACTIVITY))) try {
            context.packageManager.setComponentEnabledSetting(
                component,
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "No component $component", e) // only in a module's own tests
        }
        changed()
    }
}
