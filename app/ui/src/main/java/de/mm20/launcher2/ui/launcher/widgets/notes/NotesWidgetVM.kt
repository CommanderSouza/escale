package de.mm20.launcher2.ui.launcher.widgets.notes

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.mm20.launcher2.services.widgets.WidgetsService
import de.mm20.launcher2.widgets.NotesWidget
import de.mm20.launcher2.widgets.NotesWidgetConfig
import de.mm20.launcher2.widgets.Widget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/** A note widget. [NoteSession] keeps it and the file it is linked to alike. */
class NotesWidgetVM(
    private val context: Context,
    private val widgetsService: WidgetsService,
) : ViewModel() {
    private var widget: NotesWidget? = null

    /** The file the widget was linked to when it last came from the database. */
    private var knownFile: String? = null

    private val session = NoteSession(viewModelScope, Dispatchers.IO, { file(it) }, keep = ::keep)
    val state: StateFlow<NoteSession.State> = session.state

    /** The note as edited, with its cursor. */
    val noteText = mutableStateOf(TextFieldValue())

    /** The title of the linked note, or null without one. */
    val title = mutableStateOf<String?>(null)

    val isLastNoteWidget = widgetsService.countWidgets(NotesWidget.Type).map {
        it == 1
    }.shareIn(viewModelScope, SharingStarted.WhileSubscribed(), 1)

    init {
        viewModelScope.launch {
            state.collect {
                if (it.text != noteText.value.text) {
                    val end = minOf(noteText.value.selection.end, it.text.length)
                    noteText.value = TextFieldValue(it.text, TextRange(end))
                }
            }
        }
        viewModelScope.launch {
            state.map { it.config.linkedFile }.distinctUntilChanged().collectLatest { uri ->
                title.value = null
                if (uri != null) title.value = withContext(Dispatchers.IO) { file(uri).name() }?.let(NoteSync::title)
            }
        }
    }

    private fun file(uri: String) = DocumentNote(context, uri.toUri())

    private fun keep(config: NotesWidgetConfig) {
        val changed = widget?.copy(config = config) ?: return
        widget = changed
        widgetsService.updateWidget(changed)
    }

    /**
     * Shows [widget] as it comes from the database. What was changed here comes back from there a little later, and
     * is known already; only another widget or a link changed elsewhere is taken over.
     */
    fun updateWidget(widget: NotesWidget) {
        val current = this.widget
        val file = widget.config.linkedFile
        val isNew = widget.id != current?.id || (file != knownFile && file != current.config.linkedFile)
        knownFile = file
        if (!isNew) return
        this.widget = widget
        session.load(widget.config)
    }

    fun onResume() = session.reload()

    fun onPause() = session.flush()

    fun setText(text: TextFieldValue) {
        noteText.value = text
        session.edit(text.text)
    }

    fun exportNote(uri: Uri) {
        val text = noteText.value.text
        viewModelScope.launch(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(text.toByteArray())
            }
        }
    }

    /** False when the file cannot be linked. */
    fun linkFile(uri: Uri): Boolean {
        val file = uri.toString()
        if (!file(file).keepAccess()) return false
        val before = state.value.config.linkedFile
        session.link(file) { if (before != null && before != file) file(before).releaseAccess() }
        return true
    }

    fun unlinkFile() {
        val before = state.value.config.linkedFile ?: return
        session.unlink { file(before).releaseAccess() }
    }

    fun resolveConflict(choice: LinkedFileConflictStrategy) {
        if (choice == LinkedFileConflictStrategy.Unlink) unlinkFile() else session.resolve(choice)
    }

    fun dismissWidget(widget: Widget) = session.whenSaved { widgetsService.removeWidget(widget) }

    /** Puts another note in this widget; what was typed before is saved first. */
    fun replaceNote(config: NotesWidgetConfig) = session.replace(config)

    companion object : KoinComponent {
        val Factory = viewModelFactory {
            initializer {
                NotesWidgetVM(get(), get())
            }
        }
    }
}
