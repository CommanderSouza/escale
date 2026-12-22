package local.escale.shares

import kotlinx.serialization.Serializable

/** A folder shared by a computer on the network. */
@Serializable
data class Share(
    val id: String,
    val name: String,
    val address: Address,
    /** Empty for a guest. May start with a domain, as in `DOMAIN\user`. */
    val user: String = "",
    /** Encrypted by [Secrets]. */
    val password: String? = null,
    val readOnly: Boolean = false,
)

/** @param folder where to start inside the share, without slashes around it */
@Serializable
data class Address(val host: String, val share: String, val folder: String = "", val port: Int = PORT) {
    override fun toString() = "smb://" + (if (':' in host) "[$host]" else host) + (if (port == PORT) "" else ":$port") + "/$share" + if (folder.isEmpty()) "" else "/$folder"

    companion object {
        const val PORT = 445

        /** Reads `smb://host/share/folder`, `\\host\share` or `host/share`. Null when a part is missing. */
        fun parse(typed: String): Address? {
            val text = typed.trim().replace('\\', '/').let { if (it.startsWith("smb://", ignoreCase = true)) it.substring(6) else it }
            if ("://" in text) return null
            val parts = text.split('/').filter { it.isNotEmpty() }
            if (parts.size < 2 || parts.any { it == "." || it == ".." }) return null
            val server = Regex("""\[([0-9a-fA-F:]+)]|([^:\s\[\]@]+)""").matchAt(parts[0], 0) ?: return null
            val rest = parts[0].substring(server.value.length)
            val port = if (rest.isEmpty()) PORT else rest.removePrefix(":").toIntOrNull()?.takeIf { rest.startsWith(":") && it in 1..65535 } ?: return null
            return Address(server.groupValues[1].ifEmpty { server.groupValues[2] }, parts[1], parts.drop(2).joinToString("/"), port)
        }
    }
}

enum class Problem { Address, Network, Login, NotFound, Other }

class ProblemException(val problem: Problem, cause: Throwable? = null) : java.io.IOException(cause?.message, cause)

/** Where a file is: a share, and the path in it, without slashes around it. Written as `share/path`. */
internal data class DocumentPath(val share: String, val path: String) {
    val name get() = path.substringAfterLast('/')
    val parent get() = DocumentPath(share, path.substringBeforeLast('/', ""))
    fun child(name: String) = DocumentPath(share, if (path.isEmpty()) name else "$path/$name")
    fun contains(other: DocumentPath) = share == other.share && (path.isEmpty() || other.path == path || other.path.startsWith("$path/"))
    override fun toString() = "$share/$path"

    companion object {
        fun parse(id: String): DocumentPath? {
            val share = id.substringBefore('/', "")
            val path = id.substringAfter('/')
            if (share.isEmpty() || (path.isNotEmpty() && path.split('/').any { it.isEmpty() || it == "." || it == ".." || '\\' in it })) return null
            return DocumentPath(share, path)
        }

        /** A name that Windows and Samba accept. */
        fun cleanName(name: String) = name.map { if (it in "\\/:*?\"<>|" || it < ' ') '_' else it }.joinToString("").trim().trimEnd('.').ifEmpty { "_" }

        /** `name (1).txt` and so on, for the first that is free. */
        fun freeName(name: String, folder: Boolean, taken: (String) -> Boolean): String {
            val dot = if (folder) -1 else name.lastIndexOf('.')
            val (base, end) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
            return generateSequence(0) { it + 1 }.map { if (it == 0) name else "$base ($it)$end" }.first { !taken(it) }
        }
    }
}

fun Problem.text(context: android.content.Context): String = context.getString(
    when (this) {
        Problem.Address -> R.string.shares_problem_address
        Problem.Network -> R.string.shares_problem_network
        Problem.Login -> R.string.shares_problem_login
        Problem.NotFound -> R.string.shares_problem_not_found
        Problem.Other -> R.string.shares_problem_other
    }
)
