package local.escale.light

import android.app.Notification
import android.app.NotificationManager

const val TEST_CHANNEL_ID = "light_test"

private const val EXCLUDED_FLAGS = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR or
    Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY

/**
 * Whether a notification should light up: dismissable, audible importance, app not suspended, and not muted by
 * Do Not Disturb when [respectDnd]. The [test] always lights, so it proves the setup.
 */
fun qualifies(flags: Int, importance: Int, suspended: Boolean, dndBlocked: Boolean, respectDnd: Boolean, test: Boolean): Boolean {
    if (flags and EXCLUDED_FLAGS != 0) return false
    if (importance < NotificationManager.IMPORTANCE_DEFAULT) return false
    if (suspended) return false
    return test || !dndBlocked || !respectDnd
}

fun passesFilter(pkg: String, cfg: LightConfig): Boolean = when (cfg.filterMode) {
    FilterMode.ALL -> true
    FilterMode.ONLY -> pkg in cfg.apps
    FilterMode.EXCEPT -> pkg !in cfg.apps
}
