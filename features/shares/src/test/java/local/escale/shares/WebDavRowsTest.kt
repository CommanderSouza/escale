// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.shares

import android.provider.DocumentsContract.Document
import de.mm20.launcher2.webdav.DavEntry
import de.mm20.launcher2.webdav.Multistatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebDavRowsTest {
    private val account = "https://cloud.example.org/remote.php/dav/files/alice/"
    private val typeOf: (String) -> String = { if (it.endsWith(".odt")) "application/vnd.oasis.opendocument.text" else "application/octet-stream" }

    @Test
    fun listing() {
        val entries = Multistatus.parse(
            """
            <d:multistatus xmlns:d="DAV:">
             <d:response><d:href>/remote.php/dav/files/alice/</d:href>
              <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
             <d:response><d:href>/remote.php/dav/files/alice/Docs/</d:href>
              <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
             <d:response><d:href>/remote.php/dav/files/alice/Docs/Relat%C3%B3rio.odt</d:href>
              <d:propstat><d:prop><d:resourcetype/><d:getcontentlength>42</d:getcontentlength>
               <d:getcontenttype>application/octet-stream</d:getcontenttype>
               <d:getlastmodified>Tue, 01 Dec 2026 10:00:00 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
             <d:response><d:href>/remote.php/dav/files/alice/Docs/Sub%20folder/</d:href>
              <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype><d:getcontentlength>9</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
             <d:response><d:href>/elsewhere/x.txt</d:href>
              <d:propstat><d:prop><d:resourcetype/></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
            </d:multistatus>
            """.trimIndent().byteInputStream()
        )
        val children = WebDavRows.children(account, entries.map { it.copy(href = "https://cloud.example.org" + it.href) })
        // The folder itself and what is outside the account are left out.
        assertEquals(listOf("Docs", "Docs/Relatório.odt", "Docs/Sub folder"), children.map { it.first })

        val file = WebDavRows.row(children[1].first, children[1].second, "cloud.example.org", typeOf)
        assertEquals("webdav/Docs/Relatório.odt", file.id)
        assertEquals("Relatório.odt", file.name)
        assertEquals("application/vnd.oasis.opendocument.text", file.type)
        assertEquals(42L, file.size)
        assertEquals(1796119200000L, file.modified)
        assertEquals(
            Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_COPY or Document.FLAG_SUPPORTS_DELETE or
                Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_MOVE or Document.FLAG_SUPPORTS_REMOVE,
            file.flags,
        )

        val folder = WebDavRows.row(children[2].first, children[2].second, "cloud.example.org", typeOf)
        assertEquals(Document.MIME_TYPE_DIR, folder.type)
        assertNull(folder.size)
        assertEquals(Document.FLAG_DIR_SUPPORTS_CREATE, folder.flags and Document.FLAG_DIR_SUPPORTS_CREATE)
        assertEquals(0, folder.flags and Document.FLAG_SUPPORTS_WRITE)
    }

    @Test
    fun top() {
        val row = WebDavRows.row("", DavEntry(account, "alice", true, null, null, null, null), "cloud.example.org", typeOf)
        assertEquals("webdav/", row.id)
        assertEquals("cloud.example.org", row.name)
        // The top folder cannot be deleted, renamed or moved.
        assertEquals(Document.FLAG_DIR_SUPPORTS_CREATE, row.flags)
        assertEquals(DocumentPath("webdav", ""), DocumentPath.parse(row.id))
    }

    @Test
    fun unnamable() {
        // A backslash cannot be in a document id of this provider.
        val entry = DavEntry("https://cloud.example.org/remote.php/dav/files/alice/a%5Cb.txt", "a\\b.txt", false, 1, null, null, null)
        assertEquals(emptyList<Any>(), WebDavRows.children(account, listOf(entry)))
    }
}
