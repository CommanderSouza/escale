package de.mm20.launcher2.ui.launcher.search.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import local.escale.integrations.Integrations
import local.escale.integrations.Note
import org.koin.compose.koinInject

/** Notes found in Carnet. A tap opens the note there. */
fun LazyListScope.NoteResults(notes: List<Note>, reverse: Boolean) {
    itemsIndexed(notes, key = { _, note -> "note-${note.path}" }, contentType = { _, _ -> "note" }) { i, note ->
        ListItemSurface(isFirst = i == 0, isLast = i == notes.lastIndex, reverse = reverse) {
            NoteRow(note, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        }
    }
}

/** A note's name and a line of it; [modifier] applies inside the tappable area. */
@Composable
fun NoteRow(note: Note, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { context.tryStartActivity(integrations.openNote(note)) }
            .then(modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.notes_24px), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(note.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val second = note.excerpt.ifEmpty { note.folder }
            if (second.isNotEmpty()) Text(
                second,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
