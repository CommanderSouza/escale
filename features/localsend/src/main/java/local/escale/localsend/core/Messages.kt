package local.escale.localsend.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * LocalSend protocol v2, https://github.com/localsend/protocol. A device is known by the SHA-256 of
 * its certificate, which it proves in the TLS handshake on both ends of every connection.
 */

const val DEFAULT_PORT = 53317
const val PROTOCOL_VERSION = "2.1"
internal const val API = "/api/localsend/v2"

internal val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/** A device's description of itself: the body of `register`, and the answer to it. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class DeviceInfo(
    val alias: String,
    @EncodeDefault val version: String = PROTOCOL_VERSION,
    val deviceModel: String? = null,
    val deviceType: String? = null,
    @EncodeDefault val fingerprint: String = "",
    @EncodeDefault val port: Int = DEFAULT_PORT,
    @EncodeDefault val protocol: String = "https",
    @EncodeDefault val download: Boolean = false,
    /** Only in multicast messages: whether the others should answer. */
    val announce: Boolean? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class FileInfo(
    val id: String,
    val fileName: String,
    val size: Long,
    @EncodeDefault val fileType: String = "application/octet-stream",
    val sha256: String? = null,
    /** The text itself, when this is a message rather than a file. */
    val preview: String? = null,
    val metadata: Metadata? = null,
) {
    @Serializable
    data class Metadata(val modified: String? = null, val accessed: String? = null)
}

@Serializable
internal data class PrepareRequest(val info: DeviceInfo, val files: Map<String, FileInfo>)

@Serializable
internal data class PrepareResponse(val sessionId: String, val files: Map<String, String>)

@Serializable
internal data class ErrorResponse(val message: String = "")

/** A device that can be reached. [fingerprint] was proven by its certificate. */
data class Peer(val fingerprint: String, val alias: String, val deviceType: String?, val deviceModel: String?, val host: String, val port: Int)

/**
 * The folders and the name to save a received file under. The sender chooses the name, so nothing in
 * it may lead out of the download folder, hide the file or break the file system.
 */
fun safePath(fileName: String): Pair<List<String>, String> {
    val parts = fileName.split('/', '\\').map { part ->
        part.filter { it >= ' ' && it != '\u007f' && it !in ":*?\"<>|" && it !in '\u202a'..'\u202e' && it !in '\u2066'..'\u2069' }
            .trim().trimStart('.').trimEnd('.', ' ').let(::shorten)
    }.filter { it.isNotEmpty() }
    return parts.dropLast(1).take(16) to (parts.lastOrNull() ?: "file")
}

/** At most 200 bytes of UTF-8, keeping the extension: file systems stop at 255. */
private fun shorten(name: String): String {
    if (name.toByteArray().size <= 200) return name
    val extension = name.substringAfterLast('.', "").takeIf { it.length in 1..16 }?.let { ".$it" } ?: ""
    var stem = name.removeSuffix(extension)
    while ((stem + extension).toByteArray().size > 200) stem = stem.dropLast(if (stem.last().isLowSurrogate()) 2 else 1)
    return stem + extension
}

/** One line of a text another device chose, short enough to show. */
fun oneLine(text: String, limit: Int = 60): String =
    text.map { if (it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069') ' ' else it }
        .joinToString("").trim().let { if (it.length > limit) it.take(limit) + "…" else it }
