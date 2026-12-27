package de.mm20.launcher2.ui.scan

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.LargeMessage
import de.mm20.launcher2.ui.component.preferences.Preference
import local.escale.scan.Code
import local.escale.scan.Scanned

@Composable
internal fun HistoryPage(
    entries: List<Scanned>,
    onBack: () -> Unit,
    onOpen: (Scanned) -> Unit,
    onRemove: (Scanned) -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.scan_clear)) },
        text = { Text(stringResource(R.string.scan_clear_confirm)) },
        confirmButton = {
            TextButton({ asking = false; onClear() }) { Text(stringResource(R.string.menu_delete)) }
        },
        dismissButton = { TextButton({ asking = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
    ListPage(
        title = R.string.scan_history,
        onBack = onBack,
        empty = R.string.scan_history_empty.takeIf { entries.isEmpty() },
        actions = {
            if (entries.isNotEmpty()) IconButton({ asking = true }) {
                Icon(painterResource(R.drawable.delete_24px), stringResource(R.string.scan_clear))
            }
        },
    ) { modifier ->
        GroupedList(modifier) {
            items(entries, key = { it.code.format + it.code.text }) { entry ->
                CodeRow(
                    entry.code,
                    DateUtils.getRelativeDateTimeString(context, entry.time, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString(),
                    onRemove = { onRemove(entry) },
                    modifier = Modifier.animateItem(),
                ) { onOpen(entry) }
            }
        }
    }
}

@Composable
internal fun PickPage(page: Page.Pick, onBack: () -> Unit, onPick: (Code) -> Unit) {
    ListPage(R.string.scan_from_image, onBack, page.problem) { modifier ->
        GroupedList(modifier) { items(page.codes) { code -> CodeRow(code, code.formatName) { onPick(code) } } }
    }
}

@Composable
private fun ListPage(
    title: Int,
    onBack: () -> Unit,
    empty: Int?,
    actions: @Composable () -> Unit = {},
    list: @Composable (Modifier) -> Unit,
) {
    Bar(stringResource(title), onBack, actions) { padding ->
        if (empty == null) list(Modifier.fillMaxSize().padding(padding))
        else Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), Alignment.Center) {
            LargeMessage(icon = R.drawable.qr_code_scanner_24px, text = stringResource(empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Rows close together in one card, as a group of preferences. */
@Composable
private fun GroupedList(modifier: Modifier, rows: LazyListScope.() -> Unit) = LazyColumn(
    modifier.padding(horizontal = 12.dp).clip(MaterialTheme.shapes.medium),
    contentPadding = PaddingValues(bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
    content = rows,
)

@Composable
private fun CodeRow(code: Code, detail: String, modifier: Modifier = Modifier, onRemove: (() -> Unit)? = null, onClick: () -> Unit) {
    val (kind, icon) = code.content.kind()
    Box(modifier) {
        Preference(
            title = { Text(code.content.title().replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            summary = { Text(detail) },
            icon = { Icon(painterResource(icon), stringResource(kind), tint = MaterialTheme.colorScheme.primary) },
            onClick = onClick,
            controls = onRemove?.let {
                { IconButton(it) { Icon(painterResource(R.drawable.close_24px), stringResource(R.string.menu_delete)) } }
            },
        )
    }
}
