/* Adapted from DAVx5 (https://github.com/bitfireAT/davx5-ose), GPL-3.0. Copyright © All Contributors. */
package local.escale.dav

import io.ktor.http.ContentType
import io.ktor.http.Url
import java.util.UUID

internal object DavUtils {

    val MEDIA_TYPE_VCARD = ContentType.Text.VCard

    /** A file name for a new object: its UID, or a random one when the UID has characters that need care in a URL. */
    fun fileNameFromUid(uid: String, suffix: String): String {
        val good = uid.isNotEmpty() && uid.all { it.isLetterOrDigit() || it in ";:@&=+$,-_.!~*'()" }
        return (if (good) uid else UUID.randomUUID().toString()) + "." + suffix
    }

    /** The last, decoded segment of a collection's address, to name it when the server does not. */
    fun collectionName(url: Url): String = url.segments.lastOrNull() ?: "/"

    /** The decoded file name of a member. Its address must not end with a slash. */
    fun extractFileName(url: Url): String {
        val path = url.encodedPath
        require(path.isNotEmpty() && !path.endsWith('/')) { "Not a member URL (path is empty or ends with a slash): $url" }
        return url.segments.last()
    }
}
