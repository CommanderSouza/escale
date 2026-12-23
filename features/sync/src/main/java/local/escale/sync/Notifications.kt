// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import local.escale.theme.ThemePublisher

/** What folder sync and "Upload to cloud" show, in Escale's palette. */
internal class Notifications(private val context: Context, private val themes: ThemePublisher) {
    private val manager = NotificationManagerCompat.from(context)

    private fun channels() = manager.createNotificationChannelsCompat(listOf(
        channel(SERVICE, NotificationManagerCompat.IMPORTANCE_MIN, R.string.sync_channel_service),
        channel(PROBLEMS, NotificationManagerCompat.IMPORTANCE_DEFAULT, R.string.sync_channel_problems),
        channel(UPLOADS, NotificationManagerCompat.IMPORTANCE_LOW, R.string.sync_channel_uploads),
    ))

    private fun channel(id: String, importance: Int, name: Int) =
        NotificationChannelCompat.Builder(id, importance).setName(context.getString(name)).setShowBadge(id == PROBLEMS).build()

    fun build(channel: String, title: String, text: String?, pair: String? = null): NotificationCompat.Builder {
        channels()
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(if (channel == UPLOADS) R.drawable.cloud_upload_24px else de.mm20.launcher2.base.R.drawable.sync_24px)
            .setColor(themes.accent)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setContentIntent(settings(pair))
    }

    /** Escale's folder sync settings, or one pair's page. */
    private fun settings(pair: String?): PendingIntent = PendingIntent.getActivity(
        context, pair.hashCode(), FolderSyncScreens.intent(context, pair),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun show(id: Int, notification: Notification, tag: String? = null) {
        try {
            manager.notify(tag, id, notification)
        } catch (_: SecurityException) {
            // Notifications are not allowed; sync goes on.
        }
    }

    fun cancel(id: Int, tag: String? = null) = manager.cancel(tag, id)

    companion object {
        const val SERVICE = "sync"
        const val PROBLEMS = "sync-problems"
        const val UPLOADS = "uploads"
        const val SERVICE_ID = 0x5a1c
        const val PROBLEM_ID = 0x5a1d
        const val UPLOAD_ID = 0x5a1e
        const val UPLOAD_DONE_ID = 0x5a1f
    }
}

/** Where the notifications lead: Escale's settings, which live in another module. */
object FolderSyncScreens {
    /** Must match SettingsActivity's extras. */
    const val EXTRA_ROUTE = "de.mm20.launcher2.settings.ROUTE"
    const val EXTRA_KEY = "key"
    const val ROUTE = "settings/integrations/sync"
    const val ROUTE_PAIR = "settings/integrations/sync/pair"

    const val ROUTE_ACTIVITY = "settings/integrations/sync/activity"

    /** The activity of every folder. */
    fun activity(context: Context): Intent = intent(context).putExtra(EXTRA_ROUTE, ROUTE_ACTIVITY)

    fun intent(context: Context, pair: String? = null): Intent =
        Intent().setClassName(context.packageName, "de.mm20.launcher2.ui.settings.SettingsActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ROUTE, if (pair == null) ROUTE else ROUTE_PAIR)
            .apply { if (pair != null) putExtra(EXTRA_KEY, pair) }
}
