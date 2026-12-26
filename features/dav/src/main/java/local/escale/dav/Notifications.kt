package local.escale.dav

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import local.escale.theme.ThemePublisher

/** Tells when an account needs someone. What passes by itself, such as no network, shows only in the settings. */
internal class Notifications(private val context: Context, private val themes: ThemePublisher) {
    private val manager = NotificationManagerCompat.from(context)

    fun show(id: String, name: String, problem: Problem?) {
        if (problem == null) return clear(id)
        if (problem.passing || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW).setName(context.getString(R.string.dav_channel)).build()
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(DavAuthenticatorService.ACTION_SETTINGS).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            id, NOTIFICATION,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(de.mm20.launcher2.base.R.drawable.sync_problem_24px)
                .setColor(themes.accent)
                .setContentTitle(name)
                .setContentText(problem.text(context))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    fun clear(id: String) = manager.cancel(id, NOTIFICATION)

    private companion object {
        const val CHANNEL = "dav"
        const val NOTIFICATION = 5300
    }
}

fun Problem.text(context: Context): String = context.getString(
    when (kind) {
        Problem.Kind.Network -> R.string.dav_problem_network
        Problem.Kind.Login -> R.string.dav_problem_login
        Problem.Kind.Server -> R.string.dav_problem_server
        Problem.Kind.Permission -> R.string.dav_problem_permission
        Problem.Kind.NotFound -> R.string.dav_problem_not_found
        Problem.Kind.NotACalendar -> R.string.dav_problem_not_a_calendar
        Problem.Kind.Storage -> R.string.dav_problem_storage
        Problem.Kind.TasksMissing -> R.string.dav_problem_tasks_missing
        Problem.Kind.TasksLocal -> R.string.dav_problem_tasks_local
        Problem.Kind.TasksTwice -> R.string.dav_problem_tasks_twice
    }
).let { if (detail.isNullOrBlank() || kind == Problem.Kind.Login) it else "$it ($detail)" }
