// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.webdav

import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * The names on a server that cannot search, kept in a file. One line per entry, fields split by tabs:
 * href, folder (0 or 1), size, modified, type, name.
 */
class WebDavIndex(val entries: List<DavEntry>) {

    /** The best [limit] entries whose names hold every word of [query], ignoring case and accents. */
    fun search(query: String, limit: Int): List<DavEntry> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val whole = words.joinToString(" ")
        return entries.asSequence()
            .map { it to normalize(it.name) }
            .filter { (_, name) -> words.all { it in name } }
            .sortedWith(compareBy<Pair<DavEntry, String>>({ (_, name) ->
                when {
                    name == whole -> 0
                    name.startsWith(whole) -> 1
                    name.contains(whole) -> 2
                    else -> 3
                }
            }, { (_, name) -> name.length }))
            .take(limit)
            .map { it.first }
            .toList()
    }

    fun write(file: File) {
        val temp = File(file.path + ".new")
        temp.bufferedWriter().use { out ->
            for (e in entries) {
                out.write(
                    listOf(
                        e.href, if (e.isDirectory) "1" else "0", e.size?.toString().orEmpty(),
                        e.modified?.toString().orEmpty(), e.contentType.orEmpty(), e.name,
                    ).joinToString("\t") { clean(it) }
                )
                out.write("\n")
            }
        }
        if (!temp.renameTo(file)) {
            temp.delete()
            throw java.io.IOException("Could not save the index")
        }
    }

    companion object {
        fun read(file: File): WebDavIndex? {
            if (!file.exists()) return null
            return try {
                WebDavIndex(file.bufferedReader().useLines { lines ->
                    lines.mapNotNull { line ->
                        val f = line.split('\t')
                        if (f.size < 6) return@mapNotNull null
                        DavEntry(
                            href = f[0], isDirectory = f[1] == "1", size = f[2].toLongOrNull(),
                            modified = f[3].toLongOrNull(), contentType = f[4].ifEmpty { null },
                            name = f[5], fileId = null,
                        )
                    }.toList()
                })
            } catch (_: java.io.IOException) {
                null
            }
        }

        private fun clean(text: String) = text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

        private val marks = Regex("\\p{M}+")
        private val spaces = Regex("[\\s_.-]+")

        /** Lower case, no accents, and dots, dashes and underscores as spaces: "Relatório_2024" is "relatorio 2024". */
        fun normalize(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "")
                .lowercase(Locale.ROOT).replace(spaces, " ").trim()
    }
}
