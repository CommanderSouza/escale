// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.ntfy.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI
import java.net.URISyntaxException

/** A topic on a server, which anyone who knows its name can read and write unless the server wants a login. */
@Serializable
data class Topic(
    /** The server's address, without a slash at the end. */
    val server: String,
    val name: String,
    val label: String = "",
    /** Messages are kept, but not announced. */
    val muted: Boolean = false,
    /** Messages below this priority are not announced either. */
    val least: Int = Message.MIN,
    /** A small picture for it, as a PNG in Base64: here, so that a backup has it. */
    val icon: String = "",
) {
    val id get() = "$server/$name"
    val title get() = label.ifEmpty { name }

    fun announces(message: Message) = !muted && message.priority >= least

    companion object {
        const val PUBLIC_SERVER = "https://ntfy.sh"
        private val names = Regex("[-_A-Za-z0-9]{1,64}")

        /**
         * The topic called [name] on [server], or null when that cannot be one. [name] may also be a topic's whole
         * address, as it is shared, and then says which server.
         */
        fun parse(server: String, name: String): Topic? {
            val typed = name.trim().trimEnd('/')
            if ('/' in typed) return parse(typed.substringBeforeLast('/'), typed.substringAfterLast('/'))
            if (!names.matches(typed)) return null
            return server(server)?.let { Topic(it, typed) }
        }

        private fun server(typed: String): String? {
            val address = typed.trim().ifEmpty { PUBLIC_SERVER }.let { if ("://" in it) it else "https://$it" }.trimEnd('/')
            val uri = try {
                URI(address)
            } catch (_: URISyntaxException) {
                return null
            }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "https" && scheme != "http" || uri.host == null || uri.query != null || uri.fragment != null || uri.userInfo != null) return null
            return "$scheme://${uri.host.lowercase()}${if (uri.port < 0) "" else ":${uri.port}"}${uri.path.orEmpty()}"
        }
    }
}

/** How to log in to a server: with a name and password, or with an access token when [user] is empty. */
@Serializable
data class Login(
    val user: String = "",
    /** The password or token, encrypted. */
    val secret: String,
)

@Serializable
data class Settings(
    val enabled: Boolean = false,
    /** Messages arrive at once, over a connection that stays open. Otherwise Escale asks every now and then. */
    val instant: Boolean = true,
    val topics: List<Topic> = emptyList(),
    /** By the server's address. */
    val logins: Map<String, Login> = emptyMap(),
) {
    val active get() = enabled && topics.isNotEmpty()

    fun with(topic: Topic) = copy(topics = (topics.filter { it.id != topic.id } + topic).sortedBy { it.title.lowercase() })

    /** Without a topic, and without the login of a server that has none left. */
    fun without(topic: Topic): Settings {
        val left = topics.filter { it.id != topic.id }
        return copy(topics = left, logins = logins.filterKeys { server -> left.any { it.server == server } })
    }
}

/** What a server sends, and what is kept of it. */
@Serializable
data class Message(
    val id: String,
    /** In seconds. */
    val time: Long,
    val event: String = MESSAGE,
    val topic: String = "",
    /** The same for all versions of a message that is updated; otherwise its [id], or nothing. */
    @SerialName("sequence_id") val sequence: String? = null,
    val message: String = "",
    val title: String = "",
    val tags: List<String> = emptyList(),
    val priority: Int = 3,
    val click: String? = null,
    /** The address of a picture that says who it is from. */
    val icon: String? = null,
    val actions: List<Action> = emptyList(),
    val attachment: Attachment? = null,
    @SerialName("content_type") val contentType: String? = null,
    /** Added here: where it came from. */
    val server: String = "",
    /** Added here: whether the user has seen it. */
    val read: Boolean = false,
) {
    val topicId get() = "$server/$topic"
    val thread get() = sequence ?: id
    val isMarkdown get() = contentType == "text/markdown"

    @Serializable
    data class Attachment(val name: String = "", val url: String = "")

    companion object {
        const val OPEN = "open"
        const val MESSAGE = "message"
        const val DELETE = "message_delete"
        const val CLEAR = "message_clear"

        const val MIN = 1
        const val MAX = 5
    }
}

/** A button of a message. Which fields count depends on the kind of [action]. */
@Serializable
data class Action(
    val action: String,
    val label: String,
    val url: String = "",
    val method: String = "POST",
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
    val value: String = "",
    val clear: Boolean = false,
) {
    /** Buttons that send a broadcast to other apps are left out: with the launcher's rights they could do too much. */
    val works get() = when (action) {
        VIEW -> isSafeLink(url)
        HTTP -> isWebLink(url)
        COPY -> value.isNotEmpty()
        else -> false
    }

    companion object {
        const val VIEW = "view"
        const val HTTP = "http"
        const val COPY = "copy"
    }
}

fun isWebLink(link: String) = link.startsWith("https://", ignoreCase = true) || link.startsWith("http://", ignoreCase = true)

/** Whether a link from a message may be opened. Some would reach into this phone with the launcher's rights. */
fun isSafeLink(link: String): Boolean {
    val scheme = link.substringBefore(':', "").lowercase()
    return scheme.matches(Regex("[a-z][a-z0-9+.-]*")) && scheme !in setOf("javascript", "file", "content", "intent", "android-app", "data")
}
