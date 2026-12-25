// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.notes

import de.mm20.launcher2.ui.launcher.widgets.notes.NoteSync.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class NoteSyncTest {
    private class Fake(var text: String?, var breaksAfter: Int? = null) : NoteFile {
        var writes = 0

        override fun read() = text

        override fun write(text: String) {
            writes++
            val end = breaksAfter
            this.text = if (end == null) text else text.take(end)
            if (end != null) throw IOException()
        }
    }

    // ---- Linking and opening ----

    @Test
    fun `an empty widget takes the text of the note it is linked to`() {
        val file = Fake("# Groceries\n- milk\n")
        assertEquals(Result.Same("# Groceries\n- milk\n"), NoteSync.open("", false, file))
        assertEquals(0, file.writes)
    }

    @Test
    fun `a widget with a text of its own asks and leaves the note alone`() {
        val file = Fake("from the vault")
        assertEquals(Result.Conflict("from the vault"), NoteSync.open("from the widget", false, file))
        assertEquals("from the vault", file.text)
        assertEquals(0, file.writes)
    }

    @Test
    fun `opening never writes`() {
        for (text in listOf(null, "", "a", "b")) for (stored in listOf("", "a")) for (synced in listOf(true, false)) {
            val file = Fake(text)
            NoteSync.open(stored, synced, file)
            assertEquals(text, file.text)
            assertEquals(0, file.writes)
        }
    }

    @Test
    fun `an edit made in Carnet shows up`() {
        assertEquals(Result.Same("newer"), NoteSync.open("older", true, Fake("newer")))
    }

    @Test
    fun `a file found empty does not empty the widget`() {
        assertEquals(Result.Conflict(""), NoteSync.open("text", true, Fake("")))
        assertEquals(Result.Conflict("\n"), NoteSync.open("text", false, Fake("\n")))
    }

    @Test
    fun `an unreadable file changes nothing`() {
        assertEquals(Result.Failed, NoteSync.open("text", true, Fake(null)))
        assertEquals(Result.Failed, NoteSync.open("", false, Fake(null)))
    }

    // ---- Saving ----

    @Test
    fun `an edit is saved`() {
        val file = Fake("one")
        assertEquals(Result.Same("one two"), NoteSync.save("one", "one two", file))
        assertEquals("one two", file.text)
    }

    @Test
    fun `an edit can empty the note`() {
        val file = Fake("one")
        assertEquals(Result.Same(""), NoteSync.save("one", "", file))
        assertEquals("", file.text)
    }

    @Test
    fun `an edit is not saved over a newer one from elsewhere`() {
        val file = Fake("one, changed in Carnet")
        assertEquals(Result.Conflict("one, changed in Carnet"), NoteSync.save("one", "one two", file))
        assertEquals("one, changed in Carnet", file.text)
        assertEquals(0, file.writes)
    }

    @Test
    fun `nothing is saved over a file that was never read`() {
        val file = Fake("precious")
        assertEquals(Result.Conflict("precious"), NoteSync.save(null, "", file))
        assertEquals(Result.Conflict("precious"), NoteSync.save(null, "typed", file))
        assertEquals("precious", file.text)
    }

    @Test
    fun `nothing is written to a file that cannot be read`() {
        val file = Fake(null)
        assertEquals(Result.Failed, NoteSync.save("one", "two", file))
        assertEquals(0, file.writes)
    }

    @Test
    fun `the same text is not written again`() {
        val file = Fake("one")
        assertEquals(Result.Same("one"), NoteSync.save(null, "one", file))
        assertEquals(0, file.writes)
    }

    @Test
    fun `a write that breaks off is noticed and the widget's text is offered again`() {
        val file = Fake("one", breaksAfter = 2)
        assertEquals(Result.Failed, NoteSync.save("one", "one two", file))
        assertEquals("on", file.text)
        // Next time the widget still holds the whole text, marked as not in the file yet.
        assertEquals(Result.Conflict("on"), NoteSync.open("one two", false, file))
    }

    // ---- Texts ----

    @Test
    fun `both texts are kept, the file's first`() {
        assertEquals("file\n\nnote", NoteSync.both("file\n", "note"))
        assertEquals("note", NoteSync.both(" \n", "note"))
        assertEquals("file\n", NoteSync.both("file\n", ""))
    }

    @Test
    fun `only text is read`() {
        assertEquals("olá ✓", NoteSync.decode("olá ✓".toByteArray()))
        assertEquals("", NoteSync.decode(ByteArray(0)))
        assertNull("Latin-1", NoteSync.decode("olá".toByteArray(Charsets.ISO_8859_1)))
        assertNull("a picture", NoteSync.decode(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47)))
        assertNull("too long", NoteSync.decode(ByteArray(NoteSync.MAX_BYTES + 1) { 'a'.code.toByte() }))
    }

    @Test
    fun `the title is the file name without its ending`() {
        assertEquals("Ideas v1.2", NoteSync.title("Ideas v1.2.md"))
        assertEquals("todo.txt", NoteSync.title("todo.txt"))
    }
}
