package local.escale.light

import android.app.NotificationManager
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Keeps the notifications that light up, from what Escale's notification listener tells. Main thread only. */
class LightNotifications internal constructor(private val context: Context, private val repository: LightRepository) {
    private val scope: CoroutineScope = MainScope()
    private val colours = ColourResolver(context)
    private var listener: NotificationListenerService? = null
    private var watching: Job? = null

    internal val tracker = PendingTracker()

    /** Counts up whenever the light may look different. */
    private val _changes = MutableStateFlow(0)
    internal val changes: StateFlow<Int> = _changes.asStateFlow()

    fun connected(service: NotificationListenerService) {
        listener = service
        watching?.cancel()
        // Notifications already showing light up or go dark as soon as the choice changes
        watching = scope.launch(Dispatchers.Main.immediate) {
            repository.config.distinctUntilChanged { a, b -> a.sameChoice(b) }.collect { rebuild() }
        }
    }

    fun disconnected() {
        watching?.cancel()
        listener = null
    }

    fun posted(sbn: StatusBarNotification, ranking: RankingMap?) {
        val info = info(sbn, ranking)
        // Most traffic (progress bars, media, silent reposts) leaves the light as it is: don't wake the overlay
        if (if (info != null) tracker.posted(info) else tracker.removed(sbn.key)) changed()
    }

    fun removed(key: String) {
        if (tracker.removed(key)) changed()
    }

    internal fun seen() {
        tracker.markSeen(System.currentTimeMillis())
        changed()
    }

    fun rebuild(ranking: RankingMap? = listener?.currentRanking) {
        // Throws when Android has unbound the listener; the next connection rebuilds anyway
        val active = try { listener?.activeNotifications } catch (e: SecurityException) { null } ?: return
        if (tracker.reset(active.mapNotNull { info(it, ranking) })) changed()
    }

    private fun changed() {
        _changes.value++
    }

    private fun info(sbn: StatusBarNotification, rankingMap: RankingMap?): NotifInfo? {
        val config = repository.config.value
        if (!config.enabled) return null
        val notification = sbn.notification
        val ranking = Ranking()
        val ranked = rankingMap?.getRanking(sbn.key, ranking) == true
        val test = sbn.packageName == context.packageName && notification.channelId == TEST_CHANNEL_ID
        val lights = qualifies(
            flags = notification.flags,
            importance = if (ranked) ranking.importance else NotificationManager.IMPORTANCE_DEFAULT,
            suspended = ranked && ranking.isSuspended,
            dndBlocked = ranked && !ranking.matchesInterruptionFilter(),
            respectDnd = config.respectDnd,
            test = test,
        )
        if (!lights || !test && !passesFilter(sbn.packageName, config)) return null
        return NotifInfo(sbn.key, sbn.postTime, notification.`when`, colours.colourFor(sbn))
    }
}
