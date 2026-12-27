// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.notes

import de.mm20.launcher2.widgets.NotesWidgetConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class NoteSessionTest {
    /** Files by address; one that is not there cannot be read. */
    private val disk = ConcurrentHashMap<String, String>()
    @Volatile private var readOnly = false
    @Volatile private var writes = 0
    private var kept: NotesWidgetConfig? = null

    private fun file(uri: String) = object : NoteFile {
        override fun read() = disk[uri]
        override fun write(text: String) {
            if (readOnly) throw IOException()
            writes++
            disk[uri] = text
        }
    }

    private fun session(test: suspend CoroutineScope.(NoteSession) -> Unit) = runBlocking {
        test(NoteSession(this, Dispatchers.Default, ::file, { kept = it }, pause = 20))
    }

    /** Until everything started has ended. */
    private suspend fun CoroutineScope.settle() {
        while (true) (coroutineContext.job.children.firstOrNull() ?: return).join()
    }

    private val NoteSession.now get() = state.value

    @Test
    fun `linking an empty widget shows the note and leaves its file alone`() = session { note ->
        disk["a.md"] = "# Plans\n\n- [ ] one\n"
        note.load(NotesWidgetConfig())
        note.link("a.md")
        settle()
        assertEquals("# Plans\n\n- [ ] one\n", note.now.text)
        assertNull(note.now.conflict)
        assertEquals("# Plans\n\n- [ ] one\n", disk["a.md"])
        assertEquals(0, writes)
        assertEquals(NotesWidgetConfig("# Plans\n\n- [ ] one\n", "a.md", true), kept)
    }

    @Test
    fun `linking a widget with a text asks, and both can be kept`() = session { note ->
        disk["a.md"] = "vault"
        note.load(NotesWidgetConfig("widget"))
        note.link("a.md")
        settle()
        assertEquals("vault", note.now.conflict)
        assertEquals("widget", note.now.text)
        assertEquals("vault", disk["a.md"])

        note.resolve(LinkedFileConflictStrategy.KeepBoth)
        settle()
        assertEquals("vault\n\nwidget", disk["a.md"])
        assertEquals("vault\n\nwidget", note.now.text)
        assertNull(note.now.conflict)
        assertTrue(kept!!.lastSyncSuccessful)
    }

    @Test
    fun `the note's version can be kept without a write`() = session { note ->
        disk["a.md"] = "vault"
        note.load(NotesWidgetConfig("widget", "a.md", false))
        settle()
        note.resolve(LinkedFileConflictStrategy.KeepFile)
        settle()
        assertEquals("vault", note.now.text)
        assertEquals(0, writes)
        assertEquals(NotesWidgetConfig("vault", "a.md", true), kept)
    }

    @Test
    fun `keeping the widget's version asks again when the file has changed meanwhile`() = session { note ->
        disk["a.md"] = "vault"
        note.load(NotesWidgetConfig("widget", "a.md", false))
        settle()
        disk["a.md"] = "vault, newer"
        note.resolve(LinkedFileConflictStrategy.KeepLocal)
        settle()
        assertEquals("vault, newer", disk["a.md"])
        assertEquals("vault, newer", note.now.conflict)
        note.resolve(LinkedFileConflictStrategy.KeepLocal)
        settle()
        assertEquals("widget", disk["a.md"])
        assertNull(note.now.conflict)
    }

    @Test
    fun `typing is saved after a pause, once`() = session { note ->
        disk["a.md"] = "one"
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        note.edit("one t")
        note.edit("one tw")
        note.edit("one two")
        assertEquals("one", disk["a.md"])
        settle()
        assertEquals("one two", disk["a.md"])
        assertEquals(1, writes)
        assertEquals(NotesWidgetConfig("one two", "a.md", true), kept)
    }

    @Test
    fun `one edit after another is saved, also while the first is being written`() = session { note ->
        disk["a.md"] = "0"
        note.load(NotesWidgetConfig("0", "a.md", true))
        settle()
        for (i in 1..40) {
            note.edit("text $i")
            delay((i % 5) * 7L)
        }
        settle()
        assertEquals("text 40", disk["a.md"])
        assertNull(note.now.conflict)
        assertNull(note.now.problem)
        assertEquals(NotesWidgetConfig("text 40", "a.md", true), kept)
    }

    @Test
    fun `a touch without a change writes nothing`() = session { note ->
        disk["a.md"] = "one"
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        note.edit("one")
        note.flush()
        settle()
        assertEquals(0, writes)
    }

    @Test
    fun `an edit in Carnet arrives, and typing then builds on it`() = session { note ->
        disk["a.md"] = "one"
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        disk["a.md"] = "one from Carnet"
        note.reload()
        settle()
        assertEquals("one from Carnet", note.now.text)
        note.edit("one from Carnet, and here")
        settle()
        assertEquals("one from Carnet, and here", disk["a.md"])
        assertEquals(1, writes)
    }

    @Test
    fun `an edit here does not go over one made in Carnet`() = session { note ->
        disk["a.md"] = "one"
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        disk["a.md"] = "one from Carnet"
        note.edit("one from here")
        settle()
        assertEquals("one from Carnet", disk["a.md"])
        assertEquals("one from Carnet", note.now.conflict)
        assertEquals("one from here", note.now.text)
        assertEquals("one from here", kept!!.storedText)
    }

    @Test
    fun `coming back does not take away what is being typed`() = session { note ->
        disk["a.md"] = "one"
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        note.edit("one two")
        note.reload()
        settle()
        assertEquals("one two", note.now.text)
        assertEquals("one two", disk["a.md"])
    }

    @Test
    fun `an emptied file does not take the widget's text with it`() = session { note ->
        disk["a.md"] = ""
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        assertEquals("", note.now.conflict)
        assertEquals("one", note.now.text)
        assertEquals(0, writes)
    }

    @Test
    fun `a missing file is not written, and typing is kept until it is back`() = session { note ->
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        assertEquals(NoteSession.Problem.Read, note.now.problem)
        note.edit("one two")
        settle()
        assertEquals(NoteSession.Problem.Write, note.now.problem)
        assertNull(disk["a.md"])
        assertEquals(NotesWidgetConfig("one two", "a.md", false), kept)

        disk["a.md"] = "one"
        note.reload()
        settle()
        assertEquals("one two", disk["a.md"])
        assertNull(note.now.problem)
        assertTrue(kept!!.lastSyncSuccessful)
    }

    @Test
    fun `an edit that could not be written survives a restart`() {
        session { note ->
            disk["a.md"] = "one"
            readOnly = true
            note.load(NotesWidgetConfig("one", "a.md", true))
            note.edit("one two")
            settle()
        }
        readOnly = false
        session { note ->
            note.load(kept!!)
            settle()
            assertEquals("one", note.now.conflict)
            assertEquals("one two", note.now.text)
            assertEquals("one", disk["a.md"])
        }
    }

    @Test
    fun `linking to another note leaves the first as it is`() = session { note ->
        disk["a.md"] = "first"
        disk["b.md"] = "second"
        note.load(NotesWidgetConfig("first", "a.md", true))
        settle()
        note.edit("first, edited")
        note.link("b.md")
        settle()
        assertEquals("first, edited", disk["a.md"])
        assertEquals("second", disk["b.md"])
        assertEquals("second", note.now.text)
        assertNull(note.now.conflict)
        assertEquals(1, writes)
    }

    @Test
    fun `the only copy of a lost note is not dropped by linking to another`() = session { note ->
        disk["b.md"] = "second"
        note.load(NotesWidgetConfig("lost", "a.md", true))
        settle()
        note.link("b.md")
        settle()
        assertEquals("lost", note.now.text)
        assertEquals("second", note.now.conflict)
        assertEquals("second", disk["b.md"])
    }

    @Test
    fun `unlinking keeps the text here and the file there`() = session { note ->
        disk["a.md"] = "one"
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        note.edit("one two")
        note.unlink()
        settle()
        assertEquals("one two", disk["a.md"])
        assertEquals(NotesWidgetConfig("one two", null, false), kept)
        note.edit("only here")
        settle()
        assertEquals("one two", disk["a.md"])
    }

    @Test
    fun `dismissing the note and bringing it back never empties the file`() = session { note ->
        disk["a.md"] = "one"
        val before = NotesWidgetConfig("one", "a.md", true)
        note.load(before)
        settle()
        note.replace(NotesWidgetConfig())
        settle()
        assertEquals("", note.now.text)
        assertEquals("one", disk["a.md"])
        note.replace(before)
        settle()
        assertEquals("one", note.now.text)
        assertEquals("one", disk["a.md"])
        assertEquals(0, writes)
    }

    @Test
    fun `clearing the text empties the file, as that is an edit`() = session { note ->
        disk["a.md"] = "one"
        note.load(NotesWidgetConfig("one", "a.md", true))
        settle()
        note.edit("")
        settle()
        assertEquals("", disk["a.md"])
        note.reload()
        settle()
        assertEquals("", note.now.text)
        assertNull(note.now.conflict)
    }
}
