// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.LargeMessage
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.settings.syncthing.MenuItem
import de.mm20.launcher2.ui.settings.syncthing.MoreMenu
import de.mm20.launcher2.ui.settings.syncthing.Sym
import de.mm20.launcher2.ui.settings.syncthing.rowShape
import kotlinx.serialization.Serializable
import local.escale.automations.Automations
import local.escale.automations.core.Outcome
import local.escale.automations.core.Run
import org.koin.compose.koinInject

/** What happened, to all of them or to one. */
@Serializable
data class AutomationLogRoute(val id: String? = null) : NavKey

@Composable
fun AutomationLogScreen(id: String?) {
    val automations: Automations = koinInject()
    val runs by automations.runs.collectAsStateWithLifecycle()
    LogPage(runs.filter { id == null || it.automation == id }, onClear = automations::clearLog.takeIf { id == null })
}

@Composable
internal fun LogPage(runs: List<Run>, onClear: (() -> Unit)?) {
    val context = LocalContext.current
    var open by remember { mutableStateOf<Run?>(runs.firstOrNull()) }
    PreferenceScreen(
        title = { Text(stringResource(R.string.auto_log)) }, helpUrl = HELP, verticalArrangement = Arrangement.spacedBy(2.dp),
        topBarActions = { if (onClear != null && runs.isNotEmpty()) MoreMenu { close -> MenuItem(stringResource(R.string.auto_log_clear), R.drawable.delete_24px) { close(); onClear() } } },
    ) {
        if (runs.isEmpty()) item {
            LargeMessage(Modifier.fillMaxWidth().padding(vertical = 64.dp), R.drawable.history_24px, stringResource(R.string.auto_log_empty), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(runs) { index, run ->
            val isOpen = open == run
            Box(Modifier.clip(rowShape(index, runs.size))) {
                Preference(
                    title = { Text(if (run.end) stringResource(R.string.auto_log_end, run.name) else run.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    summary = {
                        Column {
                            Text(DateUtils.formatDateTime(context, run.start, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL) + " · " + stringResource(run.outcome.label))
                            if (isOpen) for (line in run.lines) Text(line.text, color = if (line.ok || run.outcome == Outcome.Skipped) Color.Unspecified else MaterialTheme.colorScheme.error)
                        }
                    },
                    icon = {
                        Sym(
                            when (run.outcome) {
                                Outcome.Done -> R.drawable.check_24px
                                Outcome.Failed -> R.drawable.error_24px
                                Outcome.Skipped -> R.drawable.remove_24px
                                Outcome.Stopped -> R.drawable.close_24px
                            },
                            tint = if (run.outcome == Outcome.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    },
                    onClick = { open = if (isOpen) null else run },
                )
            }
        }
    }
}

private val Outcome.label
    get() = when (this) {
        Outcome.Done -> R.string.auto_outcome_done
        Outcome.Failed -> R.string.auto_outcome_failed
        Outcome.Skipped -> R.string.auto_outcome_skipped
        Outcome.Stopped -> R.string.auto_outcome_stopped
    }
