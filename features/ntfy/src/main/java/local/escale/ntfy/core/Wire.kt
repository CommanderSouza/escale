// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** How ntfy's servers talk (https://docs.ntfy.sh/subscribe/api/). */
object Wire {
    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** One line of the stream, or null when it is none. */
    fun event(line: String): Message? = try {
        json.decodeFromString<Message>(line).let { it.copy(priority = it.priority.coerceIn(Message.MIN, Message.MAX)) }
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** The path to listen to all [topics] of a server, or to [poll] them, from [since] on. */
    fun path(topics: List<Topic>, since: Cursor?, poll: Boolean = false): String {
        val query = listOfNotNull("poll=1".takeIf { poll }, since?.let { "since=${it.time}" })
        return topics.joinToString(",") { it.name } + "/json" + if (query.isEmpty()) "" else query.joinToString("&", "?")
    }

    /** How long to wait after so many failures in a row, in ms. */
    fun pause(failures: Int): Long = (5_000L shl failures.coerceIn(0, 7)).coerceAtMost(10 * 60_000L)
}

/** The emojis that stand for some tags. [list] has one a line, with its names after it. */
class Emojis(list: String) {
    private val byName = buildMap {
        for (line in list.lineSequence()) {
            val words = line.split(' ')
            for (name in words.drop(1)) put(name, words[0])
        }
    }

    /** The emojis among [tags], and the tags that are none. */
    fun split(tags: List<String>): Pair<String, List<String>> {
        val (known, rest) = tags.partition { it in byName }
        return known.joinToString("") { byName.getValue(it) } to rest
    }
}
