// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shizuku

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build

/** Permissions of an app that Android asks for in one question, such as those for the contacts. */
data class AppPermission(
    /** Android's group, or the permission itself when it is in none. */
    val group: String,
    val label: String,
    val names: List<String>,
    val granted: Boolean,
    /** Also while the app is not on the screen. */
    val always: Boolean = false,
) {
    /** What to grant when it is given back. Android wants "all the time" to be a decision of its own. */
    internal val basic get() = names.filterNot { it in ALWAYS }.ifEmpty { names }
}

private const val PREFIX = "android.permission."
private const val GROUP = "android.permission-group."

private val ALWAYS = setOf(PREFIX + "ACCESS_BACKGROUND_LOCATION", PREFIX + "BODY_SENSORS_BACKGROUND", PREFIX + "health.READ_HEALTH_DATA_IN_BACKGROUND")

/** Since Android 10 a permission does not tell its group any more. */
private val GROUPS = mapOf(
    "CALENDAR" to "READ_CALENDAR WRITE_CALENDAR",
    "CALL_LOG" to "READ_CALL_LOG WRITE_CALL_LOG PROCESS_OUTGOING_CALLS",
    "CAMERA" to "CAMERA",
    "CONTACTS" to "READ_CONTACTS WRITE_CONTACTS GET_ACCOUNTS",
    "LOCATION" to "ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION",
    "MICROPHONE" to "RECORD_AUDIO",
    "ACTIVITY_RECOGNITION" to "ACTIVITY_RECOGNITION",
    "PHONE" to "READ_PHONE_STATE READ_PHONE_NUMBERS CALL_PHONE USE_SIP ANSWER_PHONE_CALLS ACCEPT_HANDOVER",
    "SENSORS" to "BODY_SENSORS BODY_SENSORS_BACKGROUND",
    "SMS" to "SEND_SMS RECEIVE_SMS READ_SMS RECEIVE_WAP_PUSH RECEIVE_MMS",
    "STORAGE" to "READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE",
    "READ_MEDIA_VISUAL" to "READ_MEDIA_IMAGES READ_MEDIA_VIDEO READ_MEDIA_VISUAL_USER_SELECTED ACCESS_MEDIA_LOCATION",
    "READ_MEDIA_AURAL" to "READ_MEDIA_AUDIO",
    "NEARBY_DEVICES" to "BLUETOOTH_SCAN BLUETOOTH_CONNECT BLUETOOTH_ADVERTISE UWB_RANGING NEARBY_WIFI_DEVICES RANGING ACCESS_LOCAL_NETWORK",
    "NOTIFICATIONS" to "POST_NOTIFICATIONS",
).flatMap { (group, names) -> names.split(' ').map { PREFIX + it to GROUP + group } }.toMap()

internal fun groupOf(permission: String) = GROUPS[permission] ?: if (permission.startsWith(PREFIX + "health.")) GROUP + "HEALTH" else permission

/** What Android asks the user about, of all that an app wants. */
internal fun PackageManager.permissionsOf(app: PackageInfo): List<AppPermission> {
    val wanted = app.requestedPermissions.orEmpty().toList().zip(app.requestedPermissionsFlags?.toList().orEmpty())
    val files = GROUP + "STORAGE"
    return wanted.mapNotNull { (name, flags) ->
        val info = try {
            getPermissionInfo(name, 0)
        } catch (_: PackageManager.NameNotFoundException) { // of another Android, or of an app that is not there
            return@mapNotNull null
        }
        if (info.isAsked()) info to (flags and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0) else null
    }.groupBy { (info, _) -> groupOf(info.name) }
        // Android 13 split it up, and it means nothing any more to an app made for that.
        .filterKeys { it != files || Build.VERSION.SDK_INT < 33 || app.applicationInfo!!.targetSdkVersion < 33 }
        .map { (group, all) ->
            AppPermission(
                group, labelOf(group) ?: all.first().first.loadLabel(this).toString(), all.map { it.first.name },
                granted = all.any { it.second }, always = all.any { it.second && it.first.name in ALWAYS },
            )
        }.sortedBy { it.label.lowercase() }
}

private fun PermissionInfo.isAsked() =
    (if (Build.VERSION.SDK_INT >= 28) protection else @Suppress("DEPRECATION") (protectionLevel and PermissionInfo.PROTECTION_MASK_BASE)) == PermissionInfo.PROTECTION_DANGEROUS

private fun PackageManager.labelOf(group: String): String? = try {
    if (group.startsWith(GROUP)) getPermissionGroupInfo(group, 0).loadLabel(this).toString().replaceFirstChar { it.uppercase() } else null
} catch (_: PackageManager.NameNotFoundException) {
    null
}
