package local.escale.localsend

import android.app.DownloadManager
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.util.Patterns
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import local.escale.localsend.core.Offer
import local.escale.localsend.core.Peer
import local.escale.localsend.core.SendResult
import local.escale.localsend.core.oneLine
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import local.escale.theme.ThemePublisher

/** Everything LocalSend shows: the service, the question about an offer, progress and results. */
internal class Notifications(private val context: Context, private val themes: ThemePublisher) {
    private val manager = NotificationManagerCompat.from(context)
    private val ids = AtomicInteger(FIRST)
    private val sessions = ConcurrentHashMap<String, Int>()
    private val shown = ConcurrentHashMap<Int, Long>()

    fun nextId() = ids.getAndIncrement()
    private fun idOf(offer: Offer) = sessions.getOrPut(offer.sessionId) { nextId() }

    private fun channels() = manager.createNotificationChannelsCompat(listOf(
        channel(SERVICE, NotificationManagerCompat.IMPORTANCE_MIN, R.string.localsend_channel_service),
        channel(QUESTIONS, NotificationManagerCompat.IMPORTANCE_HIGH, R.string.localsend_channel_questions),
        channel(TRANSFERS, NotificationManagerCompat.IMPORTANCE_LOW, R.string.localsend_channel_transfers),
    ))

    private fun channel(id: String, importance: Int, name: Int) =
        NotificationChannelCompat.Builder(id, importance).setName(context.getString(name)).setShowBadge(id != SERVICE).build()

    private fun build(channel: String, title: String, text: String?): NotificationCompat.Builder {
        channels()
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.devices_24px)
            .setColor(themes.accent)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
    }

    private fun show(id: Int, notification: NotificationCompat.Builder) {
        try {
            manager.notify(id, notification.build())
        } catch (_: SecurityException) {
            // Notifications are not allowed; files can still be sent.
        }
    }

    fun service(name: String, error: String?): Notification =
        build(SERVICE, context.getString(R.string.localsend_name), error ?: context.getString(R.string.localsend_ready, name)).setOngoing(true).build()

    // ---- Receiving ----

    fun ask(offer: Offer) {
        val id = idOf(offer)
        val size = Formatter.formatShortFileSize(context, offer.files.sumOf { it.size })
        val names = offer.files.take(5).joinToString("\n") { oneLine(it.fileName) } + if (offer.files.size > 5) "\n…" else ""
        val text = context.resources.getQuantityString(R.plurals.localsend_files, offer.files.size, offer.files.size, size)
        show(id, build(QUESTIONS, context.getString(R.string.localsend_asks, offer.sender.alias), text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n$names"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setDeleteIntent(answer(id, AnswerReceiver.DECLINE, offer.sessionId))
            .addAction(0, context.getString(R.string.localsend_decline), answer(id, AnswerReceiver.DECLINE, offer.sessionId))
            .addAction(0, context.getString(R.string.localsend_accept), answer(id, AnswerReceiver.ACCEPT, offer.sessionId)))
    }

    fun answered(sessionId: String) {
        sessions[sessionId]?.let(manager::cancel)
    }

    fun receiving(offer: Offer, done: Long, total: Long) {
        val id = idOf(offer)
        if (!due(id, done == total)) return
        show(id, progress(context.getString(R.string.localsend_receiving, offer.sender.alias), done, total)
            .addAction(0, context.getString(android.R.string.cancel), answer(id, AnswerReceiver.STOP_RECEIVING, offer.sessionId)))
    }

    fun received(offer: Offer, saved: List<LocalSend.Saved>) {
        val id = idOf(offer)
        sessions -= offer.sessionId
        shown -= id
        if (saved.isEmpty()) {
            show(id, build(TRANSFERS, context.getString(R.string.localsend_nothing_received, offer.sender.alias), null))
            return
        }
        val one = saved.singleOrNull()
        val open = if (one != null) Intent(Intent.ACTION_VIEW)
            .setDataAndType(one.uri, context.contentResolver.getType(one.uri) ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        else Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
        val missing = offer.files.size - saved.size
        val title = context.getString(R.string.localsend_received, offer.sender.alias)
        val text = one?.let { oneLine(it.file.fileName.substringAfterLast('/')) }
            ?: context.resources.getQuantityString(R.plurals.localsend_files, saved.size, saved.size, Formatter.formatShortFileSize(context, saved.sumOf { it.file.size }))
        show(id, build(TRANSFERS, title, if (missing == 0) text else context.getString(R.string.localsend_incomplete, text, missing)).setContentIntent(activity(id, open)))
    }

    fun message(sender: Peer, text: String) {
        val id = nextId()
        val shownText = text.take(4000)
        val link = text.trim().takeIf { Patterns.WEB_URL.matcher(it).matches() && (it.startsWith("https://") || it.startsWith("http://")) }
        show(id, build(QUESTIONS, sender.alias, shownText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(shownText))
            .setContentIntent(link?.let { activity(id, Intent(Intent.ACTION_VIEW, it.toUri())) })
            .addAction(0, context.getString(android.R.string.copy), answer(id, AnswerReceiver.COPY, text.take(100_000))))
    }

    // ---- Sending ----

    fun waiting(id: Int, peer: Peer) = show(id, build(TRANSFERS, context.getString(R.string.localsend_waiting, peer.alias), null)
        .setOngoing(true).setProgress(0, 0, true)
        .addAction(0, context.getString(android.R.string.cancel), answer(id, AnswerReceiver.STOP_SENDING, "")))

    fun sending(id: Int, peer: Peer, files: Int, sent: Long, total: Long) {
        if (!due(id, false)) return
        show(id, progress(context.getString(R.string.localsend_sending, peer.alias), sent, total)
            .addAction(0, context.getString(android.R.string.cancel), answer(id, AnswerReceiver.STOP_SENDING, "")))
    }

    fun sent(id: Int, peer: Peer, files: Int, result: SendResult) {
        shown -= id
        if (result == SendResult.Cancelled) return manager.cancel(id)
        val text = when (result) {
            SendResult.Sent -> R.string.localsend_sent
            SendResult.Declined -> R.string.localsend_declined
            SendResult.Busy -> R.string.localsend_busy
            SendResult.PinNeeded -> R.string.localsend_pin
            SendResult.Unreachable -> R.string.localsend_unreachable
            else -> R.string.localsend_failed
        }
        show(id, build(TRANSFERS, context.getString(text, peer.alias), null))
    }

    private fun progress(title: String, done: Long, total: Long) =
        build(TRANSFERS, title, "${Formatter.formatShortFileSize(context, done)} / ${Formatter.formatShortFileSize(context, total)}")
            .setOngoing(true).setProgress(1000, if (total > 0) (done * 1000 / total).toInt() else 0, false)

    /** Twice a second is enough, and more would make the system drop some. */
    private fun due(id: Int, last: Boolean): Boolean {
        val now = System.nanoTime() / 1_000_000
        if (!last && now - (shown[id] ?: -1000) < 500) return false
        shown[id] = now
        return true
    }

    private fun answer(id: Int, action: String, value: String): PendingIntent = PendingIntent.getBroadcast(
        context, id,
        Intent(context, AnswerReceiver::class.java).setAction(action).putExtra("id", id).putExtra("value", value),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun activity(id: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, id, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    companion object {
        const val SERVICE_ID = 53317
        private const val FIRST = 53400
        private const val SERVICE = "localsend_service"
        private const val QUESTIONS = "localsend_questions"
        private const val TRANSFERS = "localsend_transfers"
    }
}
