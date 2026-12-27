// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TunnelFileTest {
    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, text) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }.toByteArray()

    @Test
    fun oneConfiguration() = assertEquals(listOf("home" to Samples.SPLIT), TunnelFile.read("home.conf", Samples.SPLIT.byteInputStream()))

    /** As the official app exports them, whatever the file is called. */
    @Test
    fun allOfAnExport() {
        val file = zip("home.conf" to Samples.SPLIT, "notes.txt" to "no", "vpn/work.conf" to Samples.FULL)
        assertEquals(listOf("home" to Samples.SPLIT, "work" to Samples.FULL), TunnelFile.read("wireguard-export.zip", file.inputStream()))
    }

    @Test
    fun nothingToRead() {
        assertEquals(emptyList<Any>(), TunnelFile.read("a.zip", zip("a.txt" to "x").inputStream()))
        assertEquals(listOf(null to ""), TunnelFile.read(null, "".byteInputStream()))
    }
}
