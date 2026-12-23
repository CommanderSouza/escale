// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.openpgp

import org.bouncycastle.openpgp.api.OpenPGPCertificate
import org.pgpainless.PGPainless
import java.io.IOException
import java.net.HttpURLConnection
import java.net.IDN
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Looks for keys at the mail provider of an address (Web Key Directory) and on keys.openpgp.org. Both learn what is looked for,
 * so this only runs when the user asks.
 */
object KeySearch {
    private const val SERVER = "https://keys.openpgp.org/vks/v1"
    private const val LARGEST = 1 shl 20

    /** Keys that name [address]. Throws an [IOException] only if nothing could be reached. */
    fun byAddress(address: String): List<OpenPGPCertificate> {
        val places = directory(address) + "$SERVER/by-email/${encode(address)}"
        return first(places) { certificate -> certificate.allUserIds.any { address(it.userId).equals(address, true) } }
    }

    /** The key with the ID or fingerprint [id], also if it is that of a part. */
    fun byId(id: String): List<OpenPGPCertificate> =
        first(listOf(SERVER + (if (id.length > 16) "/by-fingerprint/" else "/by-keyid/") + id)) { certificate ->
            certificate.keys.any { it.pgpPublicKey.fingerprint.toHex().let { full -> full == id || full.endsWith(id) || full.startsWith(id) } }
        }

    internal fun directory(address: String): List<String> {
        val local = address.substringBeforeLast('@')
        val domain = runCatching { IDN.toASCII(address.substringAfterLast('@').lowercase()) }.getOrNull()?.takeIf { it.matches(Regex("[a-z0-9.-]+")) } ?: return emptyList()
        val name = zBase32(MessageDigest.getInstance("SHA-1").digest(local.lowercase().toByteArray())) + "?l=" + encode(local)
        return listOf("https://openpgpkey.$domain/.well-known/openpgpkey/$domain/hu/$name", "https://$domain/.well-known/openpgpkey/hu/$name")
    }

    private fun first(places: List<String>, fits: (OpenPGPCertificate) -> Boolean): List<OpenPGPCertificate> {
        var problem: IOException? = null
        var answered = false
        for (place in places) try {
            val found = get(place)?.let { bytes -> runCatching { PGPainless.getInstance().readKey().parseCertificates(bytes) }.getOrNull() }.orEmpty().filter(fits)
            if (found.isNotEmpty()) return found
            answered = true
        } catch (e: IOException) {
            problem = e
        }
        if (!answered && problem != null) throw problem
        return emptyList()
    }

    private fun get(address: String): ByteArray? {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (connection.responseCode != 200) return null
            val bytes = connection.inputStream.use { it.readNBytesCompat(LARGEST + 1) }
            return bytes.takeIf { it.size <= LARGEST }
        } finally {
            connection.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(most: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < most) {
            val read = read(buffer, 0, minOf(buffer.size, most - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** The letters of a Web Key Directory: five bits each. */
    internal fun zBase32(bytes: ByteArray): String = buildString {
        var value = 0
        var bits = 0
        for (byte in bytes) {
            value = (value shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                append("ybndrfg8ejkmcpqxot1uwisza345h769"[(value shr bits) and 31])
            }
        }
        if (bits > 0) append("ybndrfg8ejkmcpqxot1uwisza345h769"[(value shl (5 - bits)) and 31])
    }
}
