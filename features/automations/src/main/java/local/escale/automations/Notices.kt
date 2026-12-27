// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationChannelGroupCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** What automations show, and the notification that Android wants while Escale stays awake for them. */
internal class Notices(private val context: Context, private val accent: () -> Int) {
    private val manager = NotificationManagerCompat.from(context)

    private fun builder(channel: String): NotificationCompat.Builder {
        manager.createNotificationChannelGroup(NotificationChannelGroupCompat.Builder(GROUP).setName(context.getString(R.string.auto_name)).build())
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(SERVICE, NotificationManagerCompat.IMPORTANCE_MIN).setName(context.getString(R.string.auto_channel_service)).setGroup(GROUP).setShowBadge(false).build(),
                NotificationChannelCompat.Builder(NOTICES, NotificationManagerCompat.IMPORTANCE_DEFAULT).setName(context.getString(R.string.auto_channel_notices)).setGroup(GROUP).setVibrationEnabled(true).build(),
            )
        )
        return NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.bolt_24px).setColor(accent())
    }

    fun service(text: String): Notification = builder(SERVICE).setContentTitle(context.getString(R.string.auto_name)).setContentText(text)
        .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(null)).build()

    fun showService(text: String) = notify(null, SERVICE_ID, service(text))

    /** One for each automation: a newer one takes the place of the last. */
    fun show(automation: String, title: String, text: String) =
        notify(automation, NOTICE_ID, builder(NOTICES).setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open(automation)).build())

    @Suppress("MissingPermission")
    private fun notify(tag: String?, id: Int, notification: Notification) {
        if (manager.areNotificationsEnabled()) manager.notify(tag, id, notification)
    }

    private fun open(automation: String?): PendingIntent = PendingIntent.getActivity(
        context, automation.hashCode(), AutomationsScreens.intent(context, automation), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val GROUP = "automations"
        private const val SERVICE = "automations-service"
        private const val NOTICES = "automations"
        const val SERVICE_ID = 0xA070
        private const val NOTICE_ID = 0xA071
    }
}

object AutomationsScreens {
    /** Must match SettingsActivity's extras. */
    private const val EXTRA_ROUTE = "de.mm20.launcher2.settings.ROUTE"
    private const val EXTRA_KEY = "key"
    const val ROUTE = "settings/integrations/automations"
    const val ROUTE_ONE = "settings/integrations/automations/one"

    /** The page of all automations, or of one. */
    fun intent(context: Context, automation: String? = null): Intent =
        Intent().setClassName(context.packageName, "de.mm20.launcher2.ui.settings.SettingsActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ROUTE, if (automation == null) ROUTE else ROUTE_ONE)
            .apply { if (automation != null) putExtra(EXTRA_KEY, automation) }
}
