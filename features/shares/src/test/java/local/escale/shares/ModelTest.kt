package local.escale.shares

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    @Test
    fun addresses() {
        assertEquals(Address("192.168.1.10", "Public"), Address.parse("\\\\192.168.1.10\\Public"))
        assertEquals(Address("nas.lan", "Media", "Films/Old"), Address.parse(" smb://nas.lan/Media/Films/Old/ "))
        assertEquals(Address("nas", "Media", port = 1445), Address.parse("nas:1445/Media"))
        assertEquals(Address("fe80::1", "x"), Address.parse("smb://[fe80::1]/x"))
        for (wrong in listOf("", "nas", "http://nas/x", "nas:abc/x", "nas/../x", "nas:/x")) assertNull(wrong, Address.parse(wrong))
        for (text in listOf("smb://nas/Media/Films", "smb://[fe80::1]:1445/x")) assertEquals(text, Address.parse(text).toString())
    }

    @Test
    fun paths() {
        val folder = DocumentPath.parse("id/a/b")!!
        assertEquals("id/a/b/c.txt", folder.child("c.txt").toString())
        assertEquals("id/a", folder.parent.toString())
        assertEquals("id/", folder.parent.parent.toString())
        assertTrue(DocumentPath.parse("id/")!!.contains(folder))
        assertTrue(folder.contains(folder.child("c")))
        assertFalse(folder.contains(DocumentPath.parse("id/a/bc")!!))
        assertFalse(folder.contains(DocumentPath.parse("other/a/b/c")!!))
        for (wrong in listOf("", "id", "/a", "id/../a", "id/a//b", "id/a\\..\\b")) assertNull(wrong, DocumentPath.parse(wrong))
    }

    @Test
    fun names() {
        assertEquals("a_b_.txt", DocumentPath.cleanName(" a/b?.txt. "))
        assertEquals("_", DocumentPath.cleanName(".."))
        val taken = setOf("a.txt", "a (1).txt", "b.d")
        assertEquals("a (2).txt", DocumentPath.freeName("a.txt", false) { it in taken })
        assertEquals("b.d (1)", DocumentPath.freeName("b.d", true) { it in taken })
        assertEquals(".hidden", DocumentPath.freeName(".hidden", false) { it in taken })
    }
}
