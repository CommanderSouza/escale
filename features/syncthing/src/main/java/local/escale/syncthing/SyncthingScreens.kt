// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a device or folder offered by another device brings to its edit screen. */
@Serializable
data class SyncthingOffer(
    val notification: Int = 0,
    val device: String,
    val deviceName: String = "",
    val folder: String = "",
    val folderLabel: String = "",
    val newFolder: Boolean = true,
    val receiveEncrypted: Boolean = false,
    val remoteEncrypted: Boolean = false,
) {
    fun encode() = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): SyncthingOffer? = text?.let { runCatching { Json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/** Where the notifications lead: Escale's settings, which live in another module. */
object SyncthingScreens {
    /** Must match SettingsActivity's extras. */
    const val EXTRA_ROUTE = "de.mm20.launcher2.settings.ROUTE"
    const val EXTRA_KEY = "key"
    const val ROUTE = "settings/integrations/syncthing"
    const val ROUTE_LOG = "settings/integrations/syncthing/log"
    const val ROUTE_CHANGES = "settings/integrations/syncthing/changes"
    const val ROUTE_DEVICE = "settings/integrations/syncthing/device"
    const val ROUTE_FOLDER = "settings/integrations/syncthing/folder"

    fun intent(context: Context, route: String = ROUTE, key: String? = null): Intent =
        Intent().setClassName(context.packageName, "de.mm20.launcher2.ui.settings.SettingsActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ROUTE, route)
            .apply { if (key != null) putExtra(EXTRA_KEY, key) }

    private fun pending(context: Context, request: Int, intent: Intent) =
        PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    @JvmStatic
    fun main(context: Context): PendingIntent = pending(context, 0x5b00, intent(context))

    @JvmStatic
    fun log(context: Context): PendingIntent = pending(context, 0x5b01, intent(context, ROUTE_LOG))

    @JvmStatic
    fun device(context: Context, notification: Int, device: String, name: String?): PendingIntent =
        pending(context, notification, intent(context, ROUTE_DEVICE, SyncthingOffer(notification, device, name.orEmpty()).encode()))

    @JvmStatic
    fun folder(
        context: Context, notification: Int, device: String, folder: String, label: String?,
        isNew: Boolean, receiveEncrypted: Boolean, remoteEncrypted: Boolean,
    ): PendingIntent = pending(context, notification, intent(context, ROUTE_FOLDER, SyncthingOffer(
        notification, device, "", folder, label.orEmpty(), isNew, receiveEncrypted, remoteEncrypted).encode()))
}
