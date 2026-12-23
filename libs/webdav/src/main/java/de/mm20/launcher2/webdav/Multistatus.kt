// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.webdav

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

/** One file or folder in a server's answer. [href] is as the server wrote it, usually a path. */
data class DavEntry(
    val href: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long?,
    val contentType: String?,
    val modified: Long?,
    val fileId: String?,
)

/** The answer was not a WebDAV multistatus, as when a server does not know the method. */
class NotMultistatusException(message: String) : Exception(message)

/**
 * Reads a 207 Multi-Status answer. Elements are matched by namespace, not by prefix: Nextcloud
 * writes `d:`, Apache `D:`, and others use the default namespace.
 */
object Multistatus {
    const val DAV = "DAV:"
    const val OC = "http://owncloud.org/ns"

    fun parse(input: InputStream): List<DavEntry> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            // Not every parser knows these; Android's does not fetch outside entities anyway.
            for ((feature, on) in listOf(
                "http://apache.org/xml/features/disallow-doctype-decl" to true,
                "http://xml.org/sax/features/external-general-entities" to false,
            )) {
                try {
                    setFeature(feature, on)
                } catch (_: Exception) {
                }
            }
        }
        val root = try {
            factory.newDocumentBuilder().parse(input).documentElement
        } catch (e: Exception) {
            throw NotMultistatusException("Not XML: ${e.message}")
        }
        if (root == null || root.namespaceURI != DAV || root.localName != "multistatus") {
            throw NotMultistatusException("Root is ${root?.namespaceURI} ${root?.localName}")
        }
        return root.children(DAV, "response").mapNotNull { entry(it) }.toList()
    }

    private fun entry(response: Element): DavEntry? {
        val href = response.children(DAV, "href").firstOrNull()?.textContent?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        // Only the properties the server found: the others come in a propstat with 404.
        val props = response.children(DAV, "propstat")
            .filter { propstat ->
                val status = propstat.children(DAV, "status").firstOrNull()?.textContent
                status == null || status.contains(" 2")
            }
            .flatMap { it.children(DAV, "prop") }
            .toList()

        fun prop(ns: String, name: String) = props.firstNotNullOfOrNull { it.children(ns, name).firstOrNull() }
        fun text(ns: String, name: String) = prop(ns, name)?.textContent?.trim()?.takeIf { it.isNotEmpty() }

        val isDirectory = prop(DAV, "resourcetype")?.children(DAV, "collection")?.any() == true
        return DavEntry(
            href = href,
            name = text(DAV, "displayname") ?: DavPath.lastSegment(href),
            isDirectory = isDirectory,
            size = text(DAV, "getcontentlength")?.toLongOrNull() ?: text(OC, "size")?.toLongOrNull(),
            contentType = text(DAV, "getcontenttype")?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() },
            modified = text(DAV, "getlastmodified")?.let { parseDate(it) },
            fileId = text(OC, "fileid"),
        )
    }

    private fun parseDate(text: String): Long? = try {
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("GMT") }
            .parse(text)?.time
    } catch (_: Exception) {
        null
    }

    private fun Node.children(ns: String, name: String): Sequence<Element> {
        val nodes = childNodes
        return (0 until nodes.length).asSequence()
            .mapNotNull { nodes.item(it) as? Element }
            .filter { it.namespaceURI == ns && it.localName == name }
    }
}

/** Paths and addresses, without Android's classes so that tests run on the computer. */
object DavPath {
    /** The last part of a path, decoded, without the slash of a folder. */
    fun lastSegment(href: String): String =
        decode(href.substringBefore('?').trimEnd('/').substringAfterLast('/'))

    /** Decodes %XX as UTF-8. Unlike URLDecoder, it keeps a plus sign. */
    fun decode(text: String): String {
        if ('%' !in text) return text
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val byte = if (c == '%' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (byte != null) {
                out.write(byte)
                i += 3
            } else {
                out.write(c.toString().toByteArray())
                i++
            }
        }
        return out.toString("UTF-8")
    }

    /** The decoded path of an href or a whole address, without the last slash, to compare two of them. */
    fun comparable(hrefOrUrl: String): String {
        val path = if ("://" in hrefOrUrl) {
            val rest = hrefOrUrl.substringAfter("://")
            if ('/' in rest) "/" + rest.substringAfter('/') else "/"
        } else hrefOrUrl
        return decode(path.substringBefore('?')).trimEnd('/')
    }

    /** [href] as a whole address, with the scheme and host of [base]. */
    fun resolve(base: String, href: String): String {
        if ("://" in href) return href
        return if (href.startsWith('/')) origin(base) + href
        else base.substringBefore('?').substringBeforeLast('/') + "/" + href
    }

    /** The address of [path] (decoded, parts split by slashes) inside the folder [base], which ends with a slash. */
    fun child(base: String, path: String, folder: Boolean = false): String {
        if (path.isEmpty()) return base
        return base + path.split('/').joinToString("/") { encodeSegment(it) } + if (folder) "/" else ""
    }

    /** The decoded path of [hrefOrUrl] inside the folder [base], without slashes around it; null when it is not inside. */
    fun relative(base: String, hrefOrUrl: String): String? {
        val root = comparable(base)
        val path = comparable(hrefOrUrl)
        if (path == root) return ""
        if (!path.startsWith("$root/")) return null
        return path.substring(root.length + 1)
    }

    /** Percent-encodes everything but letters, digits and `-._~`, as UTF-8. */
    fun encodeSegment(segment: String): String = buildString {
        for (byte in segment.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt() and 0xff
            if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c.toChar() in "-._~") append(c.toChar())
            else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
    }

    /** Scheme, host and port, such as `https://cloud.example.org:8443`. */
    fun origin(url: String): String {
        val scheme = url.substringBefore("://")
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?')
        return "$scheme://$host".lowercase(Locale.ROOT)
    }
}
