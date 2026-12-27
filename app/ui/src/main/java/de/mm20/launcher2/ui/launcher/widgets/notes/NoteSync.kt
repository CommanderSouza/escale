// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.notes

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/** The text file a note is linked to. */
interface NoteFile {
    /** Null when it cannot be read or is not text. */
    fun read(): String?

    /** Replaces the whole content; throws when it cannot. */
    fun write(text: String)
}

/**
 * Keeps a note and the file it is linked to alike, without ever losing what is in either. The rule: the file is
 * written only to save an edit, and only while it still holds what the edit was made on. Anything else is a
 * [Result.Conflict], and the user decides.
 */
object NoteSync {
    sealed interface Result {
        /** The note and the file both hold [text]. */
        data class Same(val text: String) : Result

        /** The file holds [text] and the note something else that would be lost. Nothing was written. */
        data class Conflict(val text: String) : Result

        /** The file could not be read or written. */
        data object Failed : Result
    }

    /** Larger files are not notes, and a widget's text has to fit a row of the database. */
    const val MAX_BYTES = 512 * 1024

    /**
     * Reads [file] for a note that holds [stored]. [synced] says that this is what the file held last, so a newer
     * text in the file replaces it. An emptied file does not: it may be in the middle of being written.
     */
    fun open(stored: String, synced: Boolean, file: NoteFile): Result {
        val text = file.read() ?: return Result.Failed
        return when {
            text == stored || stored.isBlank() -> Result.Same(text)
            synced && text.isNotBlank() -> Result.Same(text)
            else -> Result.Conflict(text)
        }
    }

    /** Writes [text] to [file] if that still holds [base], what it held when the edit began; null when not known. */
    fun save(base: String?, text: String, file: NoteFile): Result {
        val now = file.read() ?: return Result.Failed
        if (now == text) return Result.Same(text)
        if (now != base) return Result.Conflict(now)
        return try {
            file.write(text)
            if (file.read() == text) Result.Same(text) else Result.Failed
        } catch (_: Exception) { // content providers throw all sorts
            Result.Failed
        }
    }

    /** The file's text with the note's own after it. */
    fun both(file: String, note: String): String = when {
        file.isBlank() -> note
        note.isBlank() -> file
        else -> file.trimEnd() + "\n\n" + note
    }

    /** [bytes] as text, or null when they are none: written back, whatever was unreadable would be lost. */
    fun decode(bytes: ByteArray): String? = if (bytes.size > MAX_BYTES) null else try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    /** A note's title is its file name, as in Carnet. */
    fun title(fileName: String): String = fileName.removeSuffix(".md")
}
