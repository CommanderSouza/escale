// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy.core

import kotlinx.serialization.Serializable

/** How far a server's messages have been received: up to [time], and at that very second those with these [ids]. */
@Serializable
data class Cursor(val time: Long, val ids: Set<String> = emptySet()) {
    fun after(message: Message) = when {
        message.time > time -> Cursor(message.time, setOf(message.id))
        message.time == time -> copy(ids = ids + message.id)
        else -> this
    }
}

/** The messages at hand, the newest first, and how far each server has been read. */
@Serializable
data class Inbox(val messages: List<Message> = emptyList(), val cursors: Map<String, Cursor> = emptyMap()) {
    /** What came of receiving something. */
    data class Received(
        val inbox: Inbox,
        /** To be announced, if the topic wants that. */
        val new: Message? = null,
        /** No longer to be announced. */
        val gone: List<Message> = emptyList(),
    )

    /** Takes in what [server] sent, which may be something sent before: after a break, it is asked for more than is missing. */
    fun receive(server: String, sent: Message): Received {
        val message = sent.copy(server = server, read = false)
        val cursor = cursors[server]
        if (message.event == Message.OPEN) {
            // From here on nothing is missed, also when nothing comes before the first break.
            return Received(if (cursor == null) copy(cursors = cursors + (server to Cursor(message.time))) else this)
        }
        if (message.event !in setOf(Message.MESSAGE, Message.DELETE, Message.CLEAR)) return Received(this)
        if (cursor != null && message.id in cursor.ids || messages.any { it.id == message.id && it.server == server }) return Received(this)

        val moved = copy(cursors = cursors + (server to (cursor?.after(message) ?: Cursor(message.time, setOf(message.id)))))
        fun same(other: Message) = other.topicId == message.topicId && other.thread == message.thread
        return when (message.event) {
            Message.DELETE -> Received(moved.copy(messages = messages.filterNot(::same)), gone = messages.filter(::same))
            Message.CLEAR -> Received(moved.copy(messages = messages.map { if (same(it)) it.copy(read = true) else it }), gone = messages.filter(::same))
            else -> Received(moved.copy(messages = trimmed(listOf(message) + messages.filterNot(::same), message.topicId)), new = message)
        }
    }

    /** Takes in what a topic held before it was subscribed to: nothing new, so nothing to announce. */
    fun fill(server: String, old: List<Message>, now: Long): Inbox {
        val held = old.fold(this) { inbox, message -> inbox.receive(server, message).inbox }
        val known = messages.map { it.id }.toSet()
        return held.copy(
            messages = held.messages.map { if (it.id in known) it else it.copy(read = true) },
            // The other topics of the server may be behind this one.
            cursors = cursors + (server to (cursors[server] ?: Cursor(now, old.map { it.id }.toSet()))),
        )
    }

    fun of(topic: Topic) = messages.filter { it.topicId == topic.id }

    fun read(topic: Topic) = copy(messages = messages.map { if (it.topicId == topic.id) it.copy(read = true) else it })

    fun without(message: Message) = copy(messages = messages.filterNot { it.id == message.id && it.server == message.server })

    fun without(topic: Topic) = copy(messages = messages.filterNot { it.topicId == topic.id })

    /** Without what belongs to servers and topics that are gone. */
    fun only(topics: List<Topic>): Inbox {
        val ids = topics.map { it.id }.toSet()
        val servers = topics.map { it.server }.toSet()
        return Inbox(messages.filter { it.topicId in ids }, cursors.filterKeys { it in servers })
    }

    private fun trimmed(messages: List<Message>, topic: String): List<Message> {
        val sorted = messages.sortedByDescending { it.time }
        val kept = sorted.filter { it.topicId == topic }.take(PER_TOPIC).toSet()
        return sorted.filter { it.topicId != topic || it in kept }
    }

    companion object {
        const val PER_TOPIC = 100
    }
}
