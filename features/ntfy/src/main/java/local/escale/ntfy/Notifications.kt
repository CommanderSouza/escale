// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationChannelGroupCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import local.escale.ntfy.core.Action
import local.escale.ntfy.core.Emojis
import local.escale.ntfy.core.Message
import local.escale.ntfy.core.Topic
import local.escale.ntfy.core.isSafeLink
import java.io.ByteArrayOutputStream

/** Shows messages, each priority in a channel of its own, so that Android's settings decide how loud each one is. */
class Notifications internal constructor(private val context: Context, private val accent: () -> Int) {
    private val manager = NotificationManagerCompat.from(context)

    /** The emojis behind some tags. */
    val emojis by lazy { Emojis(context.resources.openRawResource(R.raw.emojis).use { it.readBytes().decodeToString() }) }

    private fun channels() {
        manager.createNotificationChannelGroup(NotificationChannelGroupCompat.Builder(GROUP).setName(context.getString(R.string.ntfy_name)).build())
        fun channel(id: String, importance: Int, name: Int, badge: Boolean = true) =
            NotificationChannelCompat.Builder(id, importance).setName(context.getString(name)).setGroup(GROUP).setShowBadge(badge).setVibrationEnabled(importance >= NotificationManagerCompat.IMPORTANCE_DEFAULT).build()
        manager.createNotificationChannelsCompat(listOf(
            channel(SERVICE, NotificationManagerCompat.IMPORTANCE_MIN, R.string.ntfy_channel_service, badge = false),
            channel(of(5), NotificationManagerCompat.IMPORTANCE_HIGH, R.string.ntfy_priority_max),
            channel(of(4), NotificationManagerCompat.IMPORTANCE_HIGH, R.string.ntfy_priority_high),
            channel(of(3), NotificationManagerCompat.IMPORTANCE_DEFAULT, R.string.ntfy_priority_default),
            channel(of(2), NotificationManagerCompat.IMPORTANCE_LOW, R.string.ntfy_priority_low),
            channel(of(1), NotificationManagerCompat.IMPORTANCE_MIN, R.string.ntfy_priority_min),
        ))
    }

    private fun of(priority: Int) = "ntfy-$priority"

    private fun builder(channel: String): NotificationCompat.Builder {
        channels()
        return NotificationCompat.Builder(context, channel).setSmallIcon(de.mm20.launcher2.base.R.drawable.notifications_24px).setColor(accent())
    }

    /** The one Android wants while the connections are kept open. */
    internal fun service(text: String): Notification = builder(SERVICE).setContentTitle(context.getString(R.string.ntfy_name)).setContentText(text)
        .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(NtfyScreens.intent(context))).build()

    internal fun showService(text: String) = notify(null, SERVICE_ID, service(text))

    internal fun show(message: Message, topic: Topic) = notify(tag(message), MESSAGE_ID, build(message, topic).build())

    /** Shows [icon] on the notification of [message], unless that is gone by now. */
    internal fun addIcon(message: Message, topic: Topic, icon: Bitmap) {
        val tag = tag(message)
        val shown = manager.activeNotifications.find { it.tag == tag && it.id == MESSAGE_ID } ?: return
        // Or it is about a newer version of the message.
        if (shown.notification.`when` != message.time * 1000) return
        notify(tag, MESSAGE_ID, build(message, topic).setLargeIcon(icon).setOnlyAlertOnce(true).build())
    }

    /** With the topic's own icon, until the message brings one. */
    private fun build(message: Message, topic: Topic): NotificationCompat.Builder {
        val (emoji, tags) = emojis.split(message.tags)
        // Without a title the emojis go to the text, as in ntfy's own app.
        val title = if (message.title.isEmpty()) topic.title else listOf(emoji, message.title).filter { it.isNotEmpty() }.joinToString(" ")
        val text = (if (message.title.isEmpty() && emoji.isNotEmpty()) "$emoji " else "") + message.message
        val page = NtfyScreens.intent(context, topic)
        val builder = builder(of(message.priority))
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText((listOfNotNull(topic.title.takeIf { message.title.isNotEmpty() }) + tags).joinToString(", ").ifEmpty { null })
            .setWhen(message.time * 1000).setShowWhen(true)
            .setLargeIcon(topic.picture())
            .setAutoCancel(true)
            .setContentIntent(open(message.click?.takeIf(::isSafeLink)?.let(::view) ?: page))
        message.actions.forEachIndexed { i, action -> if (action.works) builder.addAction(button(message, i, action)) }
        message.attachment?.url?.takeIf { isSafeLink(it) && message.actions.count { action -> action.works } < 3 }?.let {
            builder.addAction(0, message.attachment.name.ifEmpty { context.getString(R.string.ntfy_attachment) }, open(view(it)))
        }
        return builder
    }

    private fun button(message: Message, i: Int, action: Action): NotificationCompat.Action {
        if (action.action == Action.VIEW) return NotificationCompat.Action.Builder(0, action.label, open(view(action.url))).build()
        val intent = Intent(context, ActionReceiver::class.java)
            .setData(Uri.fromParts("ntfy", "${message.server}#${message.id}#$i", null)) // tells the buttons apart
            .putExtra(ActionReceiver.SERVER, message.server).putExtra(ActionReceiver.ID, message.id).putExtra(ActionReceiver.INDEX, i)
        val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Whoever finds the phone locked should not open the garage with it.
        return NotificationCompat.Action.Builder(0, action.label, pending).setAuthenticationRequired(true).build()
    }

    internal fun cancel(message: Message) = manager.cancel(tag(message), MESSAGE_ID)

    /** An update takes the place of the message. */
    private fun tag(message: Message) = "${message.topicId}#${message.thread}"

    private fun view(link: String) = Intent(Intent.ACTION_VIEW, Uri.parse(link).normalizeScheme()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun open(intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, intent.filterHashCode() * 31 + (intent.getStringExtra(NtfyScreens.EXTRA_KEY)?.hashCode() ?: 0), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notify(tag: String?, id: Int, notification: Notification) {
        try {
            manager.notify(tag, id, notification)
        } catch (_: SecurityException) {
            // Notifications are not allowed; the messages are on their page all the same.
        }
    }

    internal companion object {
        const val GROUP = "ntfy"
        const val SERVICE = "ntfy"
        const val SERVICE_ID = 0x5a40
        const val MESSAGE_ID = 0x5a41
    }
}

private const val ICON_SIZE = 144

/** What to keep of a picture as a topic's icon: its middle, small. Null when it is no picture. */
fun topicIcon(bytes: ByteArray): String? {
    val whole = decodeIcon(bytes) ?: return null
    val side = minOf(whole.width, whole.height)
    val middle = Bitmap.createBitmap(whole, (whole.width - side) / 2, (whole.height - side) / 2, side, side)
    val small = if (side > ICON_SIZE) Bitmap.createScaledBitmap(middle, ICON_SIZE, ICON_SIZE, true) else middle
    return Base64.encodeToString(ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), Base64.NO_WRAP)
}

/** The icon the user gave it. */
fun Topic.picture(): Bitmap? = if (icon.isEmpty()) null else try {
    decodeIcon(Base64.decode(icon, Base64.DEFAULT))
} catch (_: IllegalArgumentException) { // from a damaged backup
    null
}

/** A picture no bigger than a notification needs, or null when it is none. */
internal fun decodeIcon(bytes: ByteArray): Bitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    if (size.outWidth <= 0 || size.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (maxOf(size.outWidth, size.outHeight) / inSampleSize > 512) inSampleSize *= 2
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** Where the notifications lead: Escale's settings, which live in another module. */
object NtfyScreens {
    /** Must match SettingsActivity's extras. */
    const val EXTRA_ROUTE = "de.mm20.launcher2.settings.ROUTE"
    const val EXTRA_KEY = "key"
    const val ROUTE = "settings/integrations/ntfy"
    const val ROUTE_TOPIC = "settings/integrations/ntfy/topic"

    /** The page of all topics, or of one. */
    fun intent(context: Context, topic: Topic? = null): Intent =
        Intent().setClassName(context.packageName, "de.mm20.launcher2.ui.settings.SettingsActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ROUTE, if (topic == null) ROUTE else ROUTE_TOPIC)
            .apply { if (topic != null) putExtra(EXTRA_KEY, topic.id) }
}
