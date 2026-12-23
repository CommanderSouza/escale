// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.files.providers

import android.webkit.MimeTypeMap
import de.mm20.launcher2.search.File
import de.mm20.launcher2.webdav.DavPath
import de.mm20.launcher2.webdav.WebDav

internal class WebDavFileProvider(
    private val webDav: WebDav,
) : FileProvider {
    override suspend fun search(query: String, allowNetwork: Boolean): List<File> {
        if (query.length < 3 || !allowNetwork) return emptyList()
        val folder = webDav.account.value?.url?.let { DavPath.comparable(it) }
        return webDav.search(query, 10).map {
            val path = DavPath.comparable(it.href)
            WebDavFile(
                url = it.href,
                label = it.name,
                path = if (folder != null && path.startsWith(folder)) path.removePrefix(folder).ifEmpty { "/" } else path,
                mimeType = mimeType(it.name, it.contentType, it.isDirectory),
                size = it.size ?: 0L,
                isDirectory = it.isDirectory,
            )
        }
    }

    companion object {
        fun mimeType(name: String, contentType: String?, isDirectory: Boolean): String = when {
            isDirectory -> "inode/directory"
            contentType != null && contentType != "application/octet-stream" -> contentType
            else -> MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
        }
    }
}
