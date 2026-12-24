// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/**
 * Relais is the app this module comes from. Both have the same device identity after an import,
 * and two engines with one identity must never run together, so Syncthing stays stopped here
 * for as long as Relais is installed.
 */
object RelaisGuard {
    private val PACKAGES = listOf("local.relais.android", "local.relais.android.debug")

    /** The installed Relais, null when there is none. */
    fun installed(context: Context): String? = PACKAGES.firstOrNull { name ->
        try {
            context.packageManager.getPackageInfo(name, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    @JvmStatic
    fun isInstalled(context: Context): Boolean = installed(context) != null

    /** Android's page for Relais, where it can be uninstalled. */
    fun page(context: Context): Intent? = installed(context)?.let {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", it, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
