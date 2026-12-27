package de.mm20.launcher2.notifications

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow


class NotificationRepository {
    private val scope = CoroutineScope(Job() + Dispatchers.Default)

    private val _notifications: MutableStateFlow<List<Notification>> = MutableStateFlow(
        emptyList()
    )

    val notifications: Flow<List<Notification>> = _notifications

    private val _posted = MutableSharedFlow<Notification>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Each notification as it arrives or changes, but not those that were there before Escale looked. */
    val posted: SharedFlow<Notification> = _posted

    internal fun setNotifications(notifications: List<Notification>) {
        _notifications.value = notifications
    }

    internal fun getNotifications(): List<Notification> = _notifications.value

    internal fun onNotificationPosted(notification: Notification) {
        _notifications.value = _notifications.value.filter { !isEqual(it, notification) } + notification
        _posted.tryEmit(notification)
    }

    internal fun onNotificationRemoved(key: String) {
        _notifications.value = _notifications.value.filter { it.key != key }
    }

    private fun isEqual(
        notification1: Notification,
        notification2: Notification
    ): Boolean {
        return notification1.key == notification2.key
    }

    fun cancelNotification(notification: Notification) {
        NotificationService.getInstance()?.cancelNotification(notification.key)
    }

}