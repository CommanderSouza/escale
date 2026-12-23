// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.webdav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MultistatusTest {
    private fun parse(xml: String) = Multistatus.parse(xml.trimIndent().byteInputStream())

    @Test
    fun nextcloud() {
        val entries = parse(
            """
            <?xml version="1.0"?>
            <d:multistatus xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns" xmlns:oc="http://owncloud.org/ns" xmlns:nc="http://nextcloud.org/ns">
             <d:response>
              <d:href>/remote.php/dav/files/alice/Documents/</d:href>
              <d:propstat>
               <d:prop><d:resourcetype><d:collection/></d:resourcetype><oc:fileid>12</oc:fileid><oc:size>2048</oc:size></d:prop>
               <d:status>HTTP/1.1 200 OK</d:status>
              </d:propstat>
              <d:propstat>
               <d:prop><d:getcontenttype/><d:getcontentlength/></d:prop>
               <d:status>HTTP/1.1 404 Not Found</d:status>
              </d:propstat>
             </d:response>
             <d:response>
              <d:href>/remote.php/dav/files/alice/Documents/Relat%C3%B3rio%20final+v2.pdf</d:href>
              <d:propstat>
               <d:prop>
                <d:displayname>Relatório final+v2.pdf</d:displayname>
                <d:getcontenttype>application/pdf</d:getcontenttype>
                <d:resourcetype/>
                <d:getcontentlength>5120</d:getcontentlength>
                <d:getlastmodified>Tue, 01 Dec 2026 10:00:00 GMT</d:getlastmodified>
                <oc:fileid>34</oc:fileid>
               </d:prop>
               <d:status>HTTP/1.1 200 OK</d:status>
              </d:propstat>
             </d:response>
            </d:multistatus>
            """
        )
        assertEquals(2, entries.size)
        val folder = entries[0]
        assertTrue(folder.isDirectory)
        assertEquals("Documents", folder.name)
        assertEquals(2048L, folder.size)
        assertNull(folder.contentType)
        assertEquals("12", folder.fileId)
        val file = entries[1]
        assertFalse(file.isDirectory)
        assertEquals("Relatório final+v2.pdf", file.name)
        assertEquals("application/pdf", file.contentType)
        assertEquals(5120L, file.size)
        assertEquals(1796119200000L, file.modified)
    }

    @Test
    fun apache() {
        val entries = parse(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:" xmlns:ns0="DAV:">
            <D:response xmlns:lp1="DAV:" xmlns:lp2="http://apache.org/dav/props/">
            <D:href>/dav/photos/</D:href>
            <D:propstat><D:prop><lp1:resourcetype><D:collection/></lp1:resourcetype></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
            </D:response>
            <D:response xmlns:lp1="DAV:">
            <D:href>/dav/photos/beach%202024.jpg</D:href>
            <D:propstat><D:prop>
            <lp1:resourcetype/>
            <lp1:getcontentlength>99</lp1:getcontentlength>
            <D:getcontenttype>image/jpeg; charset=binary</D:getcontenttype>
            </D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
            </D:response>
            </D:multistatus>
            """
        )
        assertEquals(listOf("photos", "beach 2024.jpg"), entries.map { it.name })
        assertTrue(entries[0].isDirectory)
        assertEquals("image/jpeg", entries[1].contentType)
        assertEquals(99L, entries[1].size)
    }

    @Test
    fun defaultNamespace() {
        val entries = parse(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <multistatus xmlns="DAV:">
              <response>
                <href>https://files.example.org/share/notes.txt</href>
                <propstat>
                  <prop><displayname>notes.txt</displayname><resourcetype></resourcetype><getcontentlength>7</getcontentlength></prop>
                  <status>HTTP/1.1 200 OK</status>
                </propstat>
              </response>
            </multistatus>
            """
        )
        assertEquals(1, entries.size)
        assertEquals("https://files.example.org/share/notes.txt", entries[0].href)
        assertEquals("notes.txt", entries[0].name)
        assertFalse(entries[0].isDirectory)
    }

    @Test
    fun otherNamespaceIsNotDav() {
        // A "d:" prefix bound to something else must not count.
        val entries = parse(
            """
            <d:multistatus xmlns:d="DAV:" xmlns:x="urn:other">
              <d:response><d:href>/a/</d:href><d:propstat><d:prop><d:resourcetype><x:collection/></d:resourcetype></d:prop></d:propstat></d:response>
            </d:multistatus>
            """
        )
        assertFalse(entries[0].isDirectory)
    }

    @Test(expected = NotMultistatusException::class)
    fun htmlIsNotMultistatus() {
        parse("<html><body>Method not allowed</body></html>")
    }

    @Test(expected = NotMultistatusException::class)
    fun garbageIsNotMultistatus() {
        parse("not xml at all")
    }

    @Test
    fun searchFallback() {
        for (status in listOf(400, 403, 404, 405, 422, 501)) {
            assertTrue("$status", WebDavApi.searchUnsupported(status, multistatus = false))
        }
        // A 200 page that is not a multistatus, as from a server that treats SEARCH like GET.
        assertTrue(WebDavApi.searchUnsupported(200, multistatus = false))
        assertFalse(WebDavApi.searchUnsupported(207, multistatus = true))
        // Login refused, server trouble: not a reason to give up on SEARCH.
        for (status in listOf(401, 500, 502, 503)) {
            assertFalse("$status", WebDavApi.searchUnsupported(status, multistatus = false))
        }
    }

    @Test
    fun arbiters() {
        assertEquals(
            listOf("https://c.example/remote.php/dav/", "https://c.example/remote.php/dav/files/alice/"),
            WebDavApi.searchArbiters("https://c.example/remote.php/dav/files/alice/"),
        )
        assertEquals(listOf("http://nas:3923/share/"), WebDavApi.searchArbiters("http://nas:3923/share/"))
    }

    @Test
    fun searchBodyEscapes() {
        val body = WebDavApi.searchBody("https://c.example/dav/", "a<b>&c%_", 10)
        assertTrue(body.contains("<d:literal>%a&lt;b&gt;&amp;c%</d:literal>"))
        assertTrue(body.contains("<d:href>https://c.example/dav/</d:href>"))
        assertTrue(body.contains("<d:nresults>10</d:nresults>"))
    }

    @Test
    fun paths() {
        assertEquals("/dav/a b", DavPath.comparable("https://h.example/dav/a%20b/"))
        assertEquals("/dav/a b", DavPath.comparable("/dav/a%20b"))
        assertEquals("https://h.example:8443/x/y", DavPath.resolve("https://H.example:8443/dav/", "/x/y"))
        assertEquals("https://h.example/dav/sub/", DavPath.resolve("https://h.example/dav/", "sub/"))
        assertEquals("1+1 100%", DavPath.decode("1+1%20100%"))
        assertEquals("https://h.example/dav/", WebDavApi.normalizeUrl(" https://h.example/dav "))
        assertNull(WebDavApi.normalizeUrl("ftp://h.example/"))
        assertNull(WebDavApi.normalizeUrl("https:///x"))
    }

    @Test
    fun indexMatching() {
        fun entry(name: String) = DavEntry("https://h/$name", name, false, 1, null, null, null)
        val index = WebDavIndex(
            listOf("Relatório Anual 2024.pdf", "relatorio.txt", "Fotos", "Old_relatorio_backup.zip", "Notes.md").map(::entry)
        )
        assertEquals(
            listOf("relatorio.txt", "Relatório Anual 2024.pdf", "Old_relatorio_backup.zip"),
            index.search("RELATORIO", 10).map { it.name },
        )
        assertEquals(listOf("Relatório Anual 2024.pdf"), index.search("anual relat", 10).map { it.name })
        assertEquals(listOf("Old_relatorio_backup.zip"), index.search("relatorio backup", 10).map { it.name })
        assertEquals(1, index.search("relat", 1).size)
        assertTrue(index.search("   ", 10).isEmpty())
        assertTrue(index.search("missing", 10).isEmpty())
    }

    @Test
    fun indexFile() {
        val dir = Files.createTempDirectory("webdav-index").toFile()
        try {
            val file = File(dir, "index.tsv")
            val entries = listOf(
                DavEntry("https://h/a%09b/", "a\tb", true, null, null, null, null),
                DavEntry("https://h/c.txt", "c.txt", false, 12, "text/plain", 1000, null),
            )
            WebDavIndex(entries).write(file)
            val read = WebDavIndex.read(file)!!.entries
            assertEquals(2, read.size)
            assertEquals("a b", read[0].name)
            assertTrue(read[0].isDirectory)
            assertNull(read[0].size)
            assertEquals(entries[1], read[1])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun destinations() {
        val base = "https://cloud.example.org/remote.php/dav/files/alice/"
        assertEquals(base, DavPath.child(base, ""))
        assertEquals("${base}Docs/Relat%C3%B3rio%20final.odt", DavPath.child(base, "Docs/Relatório final.odt"))
        assertEquals("${base}a%2Bb%20%26%20c%3F/", DavPath.child(base, "a+b & c?", folder = true))
        assertEquals("Docs/Relatório final.odt", DavPath.relative(base, "/remote.php/dav/files/alice/Docs/Relat%C3%B3rio%20final.odt"))
        assertEquals("", DavPath.relative(base, base))
        assertNull(DavPath.relative(base, "https://cloud.example.org/remote.php/dav/files/alicex/a"))
        assertEquals(
            mapOf("Destination" to "${base}New%20name.txt", "Overwrite" to "F"),
            WebDavApi.transferHeaders(DavPath.child(base, "New name.txt")),
        )
    }

    // The XML declaration has to come first, or Nextcloud answers 400 (Escale 0.18.0)
    @Test
    fun bodiesAreWellFormed() {
        for (body in listOf(WebDavApi.PROPFIND, WebDavApi.searchBody("/remote.php/dav/files/u/", "a & b", 10))) {
            assertTrue(body.startsWith("<?xml"))
            javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder().parse(body.byteInputStream())
        }
    }
}
