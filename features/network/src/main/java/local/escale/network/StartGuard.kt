// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import java.io.File
import java.io.IOException

/**
 * Counts starts that ended early. Android starts a VPN again when its process dies; one that dies
 * each time would cut the phone off again and again, so after a few times it is better left off.
 */
internal class StartGuard(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private fun read(): List<Long> = try {
        file.readLines().mapNotNull { it.toLongOrNull() }
    } catch (_: IOException) {
        emptyList()
    }

    private fun write(starts: List<Long>) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(starts.joinToString("\n"))
        } catch (_: IOException) {
            // Then this start does not count.
        }
    }

    /** Notes a start. False when the last ones all broke down within [WINDOW]. */
    fun starting(): Boolean {
        val time = now()
        val recent = read().filter { it in time - WINDOW..time }
        if (recent.size >= LIMIT) {
            write(emptyList()) // The user may try again.
            return false
        }
        write(recent + time)
        return true
    }

    /** It has run for a while, or was turned off on purpose. */
    fun settled() = write(emptyList())

    companion object {
        const val LIMIT = 3
        const val WINDOW = 3 * 60_000L
    }
}
