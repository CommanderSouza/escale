// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.notes

import de.mm20.launcher2.widgets.NotesWidgetConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One note being shown and edited, and the file it is linked to, if any ([NoteSync] has the rules). To be used from
 * one thread, that of [scope]; files are read and written on [io]. Changes to the widget go to [keep].
 */
class NoteSession(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val file: (uri: String) -> NoteFile,
    private val keep: (NotesWidgetConfig) -> Unit,
    private val pause: Long = 1000,
) {
    enum class Problem { Read, Write }

    data class State(
        val config: NotesWidgetConfig = NotesWidgetConfig(),
        /** The note as edited; the config follows after a pause in typing. */
        val text: String = config.storedText,
        /** The text of the file, when the user has to choose between it and [text]. */
        val conflict: String? = null,
        val problem: Problem? = null,
    ) {
        internal val unsaved get() = text != config.storedText
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** What the file held when it was last read or written; null when not known. */
    private var fileText: String? = null
    private val files = Mutex()
    private var pending: Job? = null

    /** Shows the note of a widget. */
    fun load(config: NotesWidgetConfig) {
        pending?.cancel()
        fileText = config.storedText.takeIf { config.lastSyncSuccessful }
        _state.value = State(config)
        reload()
    }

    /** Takes over what changed in the file, such as after an edit in Carnet or a sync. */
    fun reload() {
        val uri = state.value.config.linkedFile ?: return
        scope.launch {
            files.withLock {
                val before = state.value
                // An edit on its way to the file looks at the file itself.
                if (before.config.linkedFile != uri || before.unsaved) return@withLock
                val stored = before.config.storedText
                val base = fileText
                val result = withContext(io) {
                    // An edit that could not be written yet, while it is known what it was made on
                    if (!before.config.lastSyncSuccessful && base != null) NoteSync.save(base, stored, file(uri))
                    else NoteSync.open(stored, before.config.lastSyncSuccessful, file(uri))
                }
                val now = state.value
                if (now.config != before.config || now.text != before.text) return@withLock
                when (result) {
                    is NoteSync.Result.Same -> {
                        fileText = result.text
                        put(State(now.config.copy(storedText = result.text, lastSyncSuccessful = true)))
                    }
                    is NoteSync.Result.Conflict -> put(now.copy(conflict = result.text, problem = null))
                    NoteSync.Result.Failed -> put(now.copy(problem = now.problem ?: Problem.Read))
                }
            }
        }
    }

    fun edit(text: String) {
        if (text == state.value.text) return
        _state.value = state.value.copy(text = text)
        pending?.cancel()
        pending = scope.launch {
            delay(pause)
            store()
        }
    }

    /** Saves at once what was typed. */
    fun flush() = whenSaved {}

    /** Links the note to another file, whose text is kept. [then], the file linked before is no longer needed. */
    fun link(uri: String, then: () -> Unit = {}) = whenSaved {
        val config = state.value.config
        // The text of the file linked before is dropped here only while it is still there.
        val safe = config.linkedFile?.let { old -> withContext(io) { file(old).read() } } == config.storedText
        replaceNow(NotesWidgetConfig(storedText = if (safe) "" else config.storedText, linkedFile = uri))
        then()
    }

    /** The note keeps the text; the file stays as it is. */
    fun unlink(then: () -> Unit = {}) = whenSaved {
        replaceNow(state.value.config.copy(storedText = state.value.text, linkedFile = null, lastSyncSuccessful = false))
        then()
    }

    /** Puts another note in the widget's place. */
    fun replace(config: NotesWidgetConfig) = whenSaved { replaceNow(config) }

    private fun replaceNow(config: NotesWidgetConfig) {
        keep(config)
        load(config)
    }

    /** Runs [then] after what was typed has been saved. */
    fun whenSaved(then: suspend () -> Unit) {
        pending?.cancel()
        scope.launch {
            store()
            then()
        }
    }

    fun resolve(choice: LinkedFileConflictStrategy) {
        val now = state.value
        val inFile = now.conflict ?: return
        when (choice) {
            LinkedFileConflictStrategy.KeepLocal -> overwrite(inFile, now.text)
            LinkedFileConflictStrategy.KeepBoth -> overwrite(inFile, NoteSync.both(inFile, now.text))
            LinkedFileConflictStrategy.KeepFile -> {
                fileText = inFile
                put(State(now.config.copy(storedText = inFile, lastSyncSuccessful = true)))
            }
            LinkedFileConflictStrategy.Unlink -> unlink()
        }
    }

    /** Writes [text] over [inFile], the text the user saw and decided about; a newer one is asked about again. */
    private fun overwrite(inFile: String, text: String) {
        pending?.cancel()
        fileText = inFile
        _state.value = state.value.copy(text = text, conflict = null)
        put(state.value.copy(config = state.value.config.copy(storedText = text, lastSyncSuccessful = false)))
        reload()
    }

    /** Not to be broken off: afterwards it must be known what the file holds. */
    private suspend fun store() = withContext(NonCancellable) {
        files.withLock {
            val before = state.value
            if (!before.unsaved) return@withLock
            val text = before.text
            val uri = before.config.linkedFile
            // Kept here first, so that nothing is lost if writing the file breaks off.
            put(before.copy(config = before.config.copy(storedText = text, lastSyncSuccessful = false)))
            if (uri == null || before.conflict != null) return@withLock
            val base = fileText
            val result = withContext(io) { NoteSync.save(base, text, file(uri)) }
            val now = state.value
            if (now.config.linkedFile != uri) return@withLock
            when (result) {
                is NoteSync.Result.Same -> {
                    fileText = text
                    put(now.copy(config = now.config.copy(lastSyncSuccessful = now.config.storedText == text), problem = null))
                }
                is NoteSync.Result.Conflict -> put(now.copy(conflict = result.text, problem = null))
                NoteSync.Result.Failed -> put(now.copy(problem = Problem.Write))
            }
        }
    }

    private fun put(state: State) {
        val changed = state.config != _state.value.config
        _state.value = state
        if (changed) keep(state.config)
    }
}

enum class LinkedFileConflictStrategy {
    KeepLocal,
    KeepFile,
    KeepBoth,
    Unlink,
}
