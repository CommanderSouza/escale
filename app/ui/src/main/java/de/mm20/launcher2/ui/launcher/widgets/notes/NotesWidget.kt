package de.mm20.launcher2.ui.launcher.widgets.notes

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.Banner
import de.mm20.launcher2.ui.component.DismissableBottomSheet
import de.mm20.launcher2.ui.component.Tooltip
import de.mm20.launcher2.ui.component.markdown.MarkdownEditor
import de.mm20.launcher2.ui.component.markdown.MarkdownText
import de.mm20.launcher2.ui.locals.LocalSnackbarHostState
import de.mm20.launcher2.widgets.NotesWidget
import de.mm20.launcher2.widgets.NotesWidgetConfig
import de.mm20.launcher2.widgets.Widget
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.launch

/** Longer notes are cut here until they are opened up or edited. */
private val CollapsedHeight = 280.dp

@Composable
fun NotesWidget(
    widget: NotesWidget,
    onWidgetAdd: (widget: Widget, offset: Int) -> Unit,
) {
    val context = LocalContext.current
    val snackbarHostState = LocalSnackbarHostState.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showConflictResolveSheet by remember { mutableStateOf(false) }
    var readWriteErrorSheetText by remember { mutableStateOf<String?>(null) }

    val viewModel: NotesWidgetVM =
        viewModel(key = "notes-widget-${widget.id}", factory = NotesWidgetVM.Factory)

    val isLastWidget by viewModel.isLastNoteWidget.collectAsState(null)

    LaunchedEffect(widget) {
        viewModel.updateWidget(widget)
    }
    LifecycleResumeEffect(Unit) {
        viewModel.onResume()
        onPauseOrDispose { viewModel.onPause() }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
        onResult = {
            if (it != null) viewModel.exportNote(it)
        }
    )
    val notePicker = rememberNotePicker {
        if (!viewModel.linkFile(it)) Toast.makeText(context, R.string.note_widget_link_failed, Toast.LENGTH_LONG).show()
    }

    val state by viewModel.state.collectAsState()
    val text by viewModel.noteText
    val linked = state.config.linkedFile != null

    Column {
        NoteHeader(
            title = viewModel.title.value ?: stringResource(R.string.widget_name_notes),
            linked = linked,
            onLink = { notePicker.launch(NoteFileTypes) },
        ) { close ->
            val items = buildList {
                add(NoteAction(R.string.notes_widget_action_new, R.drawable.add_24px) {
                    onWidgetAdd(NotesWidget(id = UUID.randomUUID()), 1)
                })
                if (text.text.isNotBlank()) {
                    add(NoteAction(R.string.menu_share, R.drawable.share_24px) {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.text)
                        context.startActivity(Intent.createChooser(send, null))
                    })
                    add(NoteAction(R.string.notes_widget_action_save, R.drawable.file_save_24px) {
                        exportLauncher.launch(getDefaultNoteFileName(context))
                    })
                }
                add(NoteAction(if (linked) R.string.note_widget_action_relink_file else R.string.note_widget_link_file, R.drawable.link_24px) {
                    notePicker.launch(NoteFileTypes)
                })
                if (linked) add(NoteAction(R.string.note_widget_action_unlink_file, R.drawable.link_off_24px) {
                    viewModel.unlinkFile()
                })
                add(NoteAction(R.string.notes_widget_action_dismiss, R.drawable.delete_24px) {
                    val wasLast = isLastWidget != false
                    val dismissed = state.config.copy(storedText = text.text)

                    if (wasLast) viewModel.replaceNote(NotesWidgetConfig())
                    else viewModel.dismissWidget(widget)

                    lifecycleOwner.lifecycleScope.launch {
                        val result = snackbarHostState.showSnackbar(
                            message = context.getString(R.string.notes_widget_dismissed),
                            actionLabel = context.getString(R.string.action_undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            if (wasLast) viewModel.replaceNote(dismissed)
                            else onWidgetAdd(widget.copy(config = dismissed), 0)
                        }
                    }
                })
            }
            items.forEachIndexed { i, item ->
                DropdownMenuItem(
                    shape = when (i) {
                        0 -> MenuDefaults.leadingItemShape
                        items.lastIndex -> MenuDefaults.trailingItemShape
                        else -> MenuDefaults.middleItemShape
                    },
                    text = { Text(stringResource(item.label)) },
                    leadingIcon = { Icon(painterResource(item.icon), null) },
                    onClick = {
                        close()
                        item.run()
                    },
                )
            }
        }

        if (state.conflict != null) {
            Banner(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                text = stringResource(R.string.note_widget_conflict),
                icon = R.drawable.error_24px,
                primaryAction = {
                    Button(shape = MaterialTheme.shapes.medium, onClick = { showConflictResolveSheet = true }) {
                        Text(stringResource(R.string.note_widget_conflict_action_resolve))
                    }
                },
            )
        } else {
            NoteBody(text, viewModel::setText)
            when (state.problem) {
                NoteSession.Problem.Write -> NoteProblem(R.string.note_widget_file_write_error) {
                    readWriteErrorSheetText = context.getString(R.string.note_widget_file_write_error_description)
                }
                NoteSession.Problem.Read -> NoteProblem(R.string.note_widget_file_read_error) {
                    readWriteErrorSheetText = context.getString(R.string.note_widget_file_read_error_description)
                }
                null -> {}
            }
        }
    }

    NoteWidgetConflictResolveSheet(
        expanded = showConflictResolveSheet && state.conflict != null,
        localContent = state.text,
        fileContent = state.conflict.orEmpty(),
        onResolve = {
            viewModel.resolveConflict(it)
            showConflictResolveSheet = false
        },
        onDismissRequest = {
            showConflictResolveSheet = false
        }
    )

    NoteReadWriteErrorSheet(
        message = readWriteErrorSheetText,
        onDismiss = { readWriteErrorSheetText = null },
        onRelink = { notePicker.launch(NoteFileTypes) },
        onUnlink = { viewModel.unlinkFile() }
    )
}

private class NoteAction(@param:StringRes val label: Int, @param:DrawableRes val icon: Int, val run: () -> Unit)

/** The title of the note, a button to link one, and the menu. */
@Composable
internal fun NoteHeader(
    title: String,
    linked: Boolean,
    onLink: () -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (linked) R.drawable.notes_24px else R.drawable.sticky_note_2_24px),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            title,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!linked) Tooltip(tooltipText = stringResource(R.string.note_widget_link_file)) {
            IconButton(onClick = onLink) {
                Icon(painterResource(R.drawable.link_24px), stringResource(R.string.note_widget_link_file))
            }
        }
        Box {
            Tooltip(tooltipText = stringResource(R.string.action_more_actions)) {
                IconButton(onClick = { showMenu = true }) {
                    Icon(painterResource(R.drawable.more_vert_24px), stringResource(R.string.action_more_actions))
                }
            }
            DropdownMenuPopup(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuGroup(
                    shapes = MenuDefaults.groupShapes(),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    menu { showMenu = false }
                }
            }
        }
    }
}

/** The text, shown as Markdown; a tap edits it. A long one is cut, with a button to open it up. */
@Composable
internal fun NoteBody(text: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var isLong by remember { mutableStateOf(false) }
    val limit = with(LocalDensity.current) { CollapsedHeight.roundToPx() }
    val cut = !focused && !expanded
    Column(Modifier.animateContentSize()) {
        Box(if (cut) Modifier.heightIn(max = CollapsedHeight).clipToBounds() else Modifier) {
            MarkdownEditor(
                value = text,
                onValueChange = onChange,
                focus = focused,
                onFocusChange = { focused = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(align = Alignment.Top, unbounded = cut)
                    .onSizeChanged { isLong = it.height > limit }
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                placeholder = {
                    Text(
                        stringResource(R.string.notes_widget_placeholder),
                    )
                }
            )
        }
        if (isLong && !focused) TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
            shape = MaterialTheme.shapes.small,
        ) {
            Icon(
                painterResource(if (expanded) R.drawable.keyboard_arrow_up_24px else R.drawable.keyboard_arrow_down_24px),
                contentDescription = null,
                modifier = Modifier.padding(end = ButtonDefaults.IconSpacing).size(ButtonDefaults.IconSize),
            )
            Text(stringResource(if (expanded) R.string.note_widget_show_less else R.string.note_widget_show_more))
        }
    }
}

@Composable
private fun NoteProblem(@StringRes text: Int, onClick: () -> Unit) {
    TextButton(
        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        shape = MaterialTheme.shapes.small,
        onClick = onClick,
    ) {
        Icon(
            modifier = Modifier
                .padding(end = ButtonDefaults.IconSpacing)
                .size(ButtonDefaults.IconSize),
            painter = painterResource(R.drawable.error_20px),
            contentDescription = null,
        )
        Text(stringResource(text))
    }
}

@Composable
fun NoteWidgetConflictResolveSheet(
    expanded: Boolean,
    localContent: String,
    fileContent: String,
    onResolve: (LinkedFileConflictStrategy) -> Unit,
    onDismissRequest: () -> Unit,
) {
    DismissableBottomSheet(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
    ) {
        var selectedStrategy by remember { mutableStateOf<LinkedFileConflictStrategy?>(null) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .navigationBarsPadding(),
        ) {

            Text(
                stringResource(R.string.note_widget_conflict_description),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.note_widget_conflict_local_version),
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                style = MaterialTheme.typography.titleSmall
            )
            SelectableNoteContent(
                content = localContent,
                selected = selectedStrategy == LinkedFileConflictStrategy.KeepLocal,
                onSelect = { selectedStrategy = LinkedFileConflictStrategy.KeepLocal },
            )
            Text(
                stringResource(R.string.note_widget_conflict_file_version),
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                style = MaterialTheme.typography.titleSmall
            )
            SelectableNoteContent(
                content = fileContent,
                selected = selectedStrategy == LinkedFileConflictStrategy.KeepFile,
                onSelect = { selectedStrategy = LinkedFileConflictStrategy.KeepFile },
            )
            Column(
                modifier = Modifier.padding(top = 8.dp),
            ) {
                OutlinedButton(
                    onClick = { onResolve(LinkedFileConflictStrategy.Unlink) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                ) {
                    Icon(
                        painterResource(R.drawable.link_off_24px),
                        null,
                        modifier = Modifier
                            .padding(end = ButtonDefaults.IconSpacing)
                            .size(ButtonDefaults.IconSize)
                    )
                    Text(stringResource(R.string.note_widget_action_unlink_file))
                }
                FilledTonalButton(
                    onClick = { onResolve(LinkedFileConflictStrategy.KeepBoth) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        painterResource(R.drawable.add_24px),
                        null,
                        modifier = Modifier
                            .padding(end = ButtonDefaults.IconSpacing)
                            .size(ButtonDefaults.IconSize)
                    )
                    Text(stringResource(R.string.note_widget_conflict_keep_both))
                }
                Button(
                    onClick = { onResolve(selectedStrategy ?: return@Button) },
                    enabled = selectedStrategy != null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        painterResource(R.drawable.check_circle_20px),
                        null,
                        modifier = Modifier
                            .padding(end = ButtonDefaults.IconSpacing)
                            .size(ButtonDefaults.IconSize)
                    )
                    Text(stringResource(R.string.note_widget_conflict_keep_selected))
                }
            }
        }
    }
}

@Composable
fun SelectableNoteContent(
    content: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val color =
        if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
    Surface(
        modifier = modifier
            .fillMaxWidth(),
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        ),
        color = color,
        shape = MaterialTheme.shapes.small,
    ) {
        Box(
            modifier = Modifier
                .combinedClickable(
                    onClick = onSelect,
                    onLongClick = { expanded = !expanded },
                )
                .animateContentSize() then if (expanded) Modifier.heightIn(min = 100.dp) else Modifier.height(
                100.dp
            ),
        ) {
            MarkdownText(
                modifier = Modifier
                    .wrapContentHeight(align = Alignment.Top, unbounded = true)
                    .padding(16.dp),
                text = content, onTextChange = {}
            )
            IconButton(
                modifier = Modifier.align(Alignment.TopEnd),
                onClick = onSelect
            ) {
                Icon(
                    painterResource(if (selected) R.drawable.check_circle_24px_filled else R.drawable.circle_24px),
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    contentDescription = null
                )
            }
            IconButton(
                modifier = Modifier.align(Alignment.BottomEnd),
                onClick = { expanded = !expanded }
            ) {
                Icon(
                    painterResource(if (expanded) R.drawable.keyboard_arrow_up_24px else R.drawable.keyboard_arrow_down_24px),
                    contentDescription = null
                )
            }
        }
    }
}

@Composable
fun NoteReadWriteErrorSheet(
    message: String?,
    onDismiss: () -> Unit,
    onRelink: () -> Unit,
    onUnlink: () -> Unit,
) {
    DismissableBottomSheet(
        state = message,
        expanded = { it != null },
        onDismissRequest = onDismiss,
    ) { message ->
        message ?: return@DismissableBottomSheet

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .navigationBarsPadding()
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(bottom = 16.dp)
                    .padding(horizontal = 24.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onRelink()
                        onDismiss()
                    }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.link_24px), null)
                Text(
                    stringResource(R.string.note_widget_action_relink_file),
                    modifier = Modifier.padding(start = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onUnlink()
                        onDismiss()
                    }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.link_off_24px), null)
                Text(
                    stringResource(R.string.note_widget_action_unlink_file),
                    modifier = Modifier.padding(start = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

fun getDefaultNoteFileName(context: Context): String {
    return context.getString(
        R.string.notes_widget_export_filename,
        ZonedDateTime.now().format(
            DateTimeFormatter.ISO_INSTANT
        )
    ) + ".md"
}
