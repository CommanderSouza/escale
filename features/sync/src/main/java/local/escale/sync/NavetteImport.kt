// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.sync

import local.escale.integrations.NavettePairs

/** What importing Navette's pairs gives: the pairs to add, those left out and why, and Navette's server when it is another. */
data class ImportPlan(val added: List<SyncPair>, val skipped: List<Skipped>, val otherServer: String?) {
    data class Skipped(val name: String, val reason: Reason)

    enum class Reason {
        /** Escale already syncs that folder on the phone. */
        AlreadyHere,

        /** The folder on the server is not inside Escale's WebDAV folder. */
        OutsideAccount,
    }
}

/**
 * Turns Navette's pairs into Escale's. Navette's remote folders are relative to its own account
 * address; Escale's are relative to its WebDAV folder ([accountUrl]), which may be the same, a
 * folder below it, or another server. Pairs come in paused, so that they do not sync while
 * Navette still does, and keep their names unless one is taken.
 */
fun planImport(navette: NavettePairs, accountUrl: String, accountUser: String, existing: List<SyncPair>): ImportPlan {
    val base = canonicalUrl(accountUrl)
    val otherServer = (server(canonicalUrl(navette.url)) != server(base) || navette.user != accountUser)
        .takeIf { it }?.let { "${navette.user} · ${navette.url.substringAfter("://").substringBefore('/')}" }
    val added = mutableListOf<SyncPair>()
    val skipped = mutableListOf<ImportPlan.Skipped>()
    val names = existing.map { it.name }.toMutableSet()
    val locals = existing.map { it.local.trimEnd('/') }.toMutableSet()
    for (pair in navette.pairs) {
        val full = canonicalUrl(urlFor(navette.url, pair.remote))
        val remote = when {
            navette.user != accountUser -> null // another login sees other files
            full == base -> ""
            full.startsWith("$base/") -> full.removePrefix("$base/")
            else -> null
        }
        when {
            pair.local.trimEnd('/') in locals -> skipped += ImportPlan.Skipped(pair.name, ImportPlan.Reason.AlreadyHere)
            remote == null -> skipped += ImportPlan.Skipped(pair.name, ImportPlan.Reason.OutsideAccount)
            else -> {
                val name = freeName(pair.name, names)
                names += name
                locals += pair.local.trimEnd('/')
                added += SyncPair(name, pair.local, remote, pair.interval.coerceAtLeast(30), pair.hidden, pair.ignore, paused = true)
            }
        }
    }
    return ImportPlan(added, skipped, otherServer)
}

private fun freeName(name: String, taken: Set<String>): String {
    if (name !in taken) return name
    var n = 1
    while (true) {
        val candidate = if (n == 1) "$name (Navette)" else "$name (Navette $n)"
        if (candidate !in taken) return candidate
        n++
    }
}

/** scheme://host[:port], from a [canonicalUrl]. */
private fun server(url: String) = url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore('/')

/** An address in one spelling: scheme and host in lower case, no default port, the path decoded, no trailing slash. */
internal fun canonicalUrl(url: String): String {
    val trimmed = url.trim()
    val scheme = trimmed.substringBefore("://", "https").lowercase()
    val rest = trimmed.substringAfter("://")
    var host = rest.substringBefore('/').lowercase()
    if (scheme == "https") host = host.removeSuffix(":443") else if (scheme == "http") host = host.removeSuffix(":80")
    val path = rest.substringAfter('/', "").split('/').filter { it.isNotEmpty() }.joinToString("/") { decode(it) }
    return if (path.isEmpty()) "$scheme://$host" else "$scheme://$host/$path"
}

/** Percent-decoding of a path segment; a '+' stays a '+'. */
private fun decode(text: String): String {
    if ('%' !in text) return text
    val out = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '%' && i + 3 <= text.length) {
            val hex = text.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) {
                out.write(hex)
                i += 3
                continue
            }
        }
        val next = text.indexOf('%', i + 1).let { if (it < 0) text.length else it }
        out.write(text.substring(i, next).toByteArray())
        i = next
    }
    return out.toString("UTF-8")
}
