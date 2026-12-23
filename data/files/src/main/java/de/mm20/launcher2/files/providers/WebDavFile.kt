// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.files.providers

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.core.net.toUri
import de.mm20.launcher2.files.R
import de.mm20.launcher2.files.WebDavFileSerializer
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.search.File
import de.mm20.launcher2.search.SearchableSerializer
import de.mm20.launcher2.search.file.FileMetadata
import de.mm20.launcher2.webdav.WebDav
import org.koin.java.KoinJavaComponent

/** A file or folder in the WebDAV account. [url] is its whole address. */
internal data class WebDavFile(
    val url: String,
    override val label: String,
    override val path: String?,
    override val mimeType: String,
    override val size: Long,
    override val isDirectory: Boolean,
    override val labelOverride: String? = null,
) : File {

    override fun overrideLabel(label: String): WebDavFile = copy(labelOverride = label)

    override val domain: String = Domain

    override val key: String = "$domain://$url"

    override val owner: String? = null

    override val providerIconRes = R.drawable.ic_badge_webdav

    override val metaData: FileMetadata = FileMetadata()

    override fun launch(context: Context, options: Bundle?): Boolean {
        // Through the shares provider, when the folder shows in Files: an app then saves its
        // changes straight back to the server.
        val path = KoinJavaComponent.get<WebDav>(WebDav::class.java).documentPath(url)
        if (path != null) {
            val uri = DocumentsContract.buildDocumentUri("${context.packageName}.shares", "${WebDav.DOCUMENT_ROOT}/$path")
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, if (isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else mimeType)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            if (context.tryStartActivity(view, options)) return true
        }
        // Otherwise a folder opens in the browser, which asks for the login itself, and a file
        // is downloaded by Escale and opened from its cache.
        val intent = if (isDirectory) Intent(Intent.ACTION_VIEW, url.toUri())
        else Intent(WebDav.ACTION_OPEN).setPackage(context.packageName)
            .putExtra(WebDav.EXTRA_URL, url)
            .putExtra(WebDav.EXTRA_NAME, label)
            .putExtra(WebDav.EXTRA_TYPE, mimeType)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        return context.tryStartActivity(intent, options)
    }

    override fun getSerializer(): SearchableSerializer = WebDavFileSerializer()

    companion object {
        const val Domain = "webdav"
    }
}
