// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/** The configurations in a file, with their names: a .conf file, or the .zip that the official app exports with one for each tunnel. */
object TunnelFile {
    private const val LONGEST = 256 * 1024
    private const val MOST = 100

    /** @param name the file's, null when nobody knows. Throws [IOException] when it cannot be read. */
    fun read(name: String?, file: InputStream): List<Pair<String?, String>> {
        val source = file.buffered()
        source.mark(4)
        val zip = source.read() == 'P'.code && source.read() == 'K'.code
        source.reset()
        if (!zip) return listOf(name?.let(::title) to text(source))
        return ZipInputStream(source).use { entries ->
            generateSequence { entries.nextEntry }.take(MOST)
                .filter { !it.isDirectory && it.name.endsWith(".conf", ignoreCase = true) }
                .map { title(it.name) to text(entries) }.toList()
        }
    }

    private fun title(name: String) = name.substringAfterLast('/').substringBeforeLast('.').ifBlank { null }

    private fun text(source: InputStream): String {
        val bytes = ByteArray(LONGEST)
        var size = 0
        while (size < LONGEST) {
            val count = source.read(bytes, size, LONGEST - size)
            if (count < 0) break
            size += count
        }
        return String(bytes, 0, size)
    }
}
