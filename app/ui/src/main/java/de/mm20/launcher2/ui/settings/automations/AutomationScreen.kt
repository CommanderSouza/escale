// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.MainSwitchPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import de.mm20.launcher2.ui.settings.syncthing.ContentButton
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import de.mm20.launcher2.ui.settings.syncthing.Field
import de.mm20.launcher2.ui.settings.syncthing.MenuItem
import de.mm20.launcher2.ui.settings.syncthing.MoreMenu
import de.mm20.launcher2.ui.settings.syncthing.Sym
import kotlinx.serialization.Serializable
import local.escale.automations.Automations
import local.escale.automations.ConditionKind
import local.escale.automations.RunActivity
import local.escale.automations.StepKind
import local.escale.automations.Words
import local.escale.automations.core.Again
import local.escale.automations.core.Automation
import local.escale.automations.core.Step
import local.escale.automations.isIncomplete
import local.escale.automations.needs
import org.koin.compose.koinInject

@Serializable
data class AutomationRoute(val id: String) : NavKey

/** The lists that an automation is made of. */
enum class Part { When, Do, End }

/** Nothing starts or ends because of what is half entered, while one of an automation's pages is open. */
@Composable
internal fun HoldBack(automations: Automations, id: String) = LifecycleStartEffect(id) {
    val release = automations.hold(id)
    onStopOrDispose { release() }
}

@Composable
fun AutomationScreen(id: String) {
    val context = LocalContext.current
    val automations: Automations = koinInject()
    val words: Words = koinInject()
    val backStack = LocalBackStack.current
    val saved by automations.saved.collectAsStateWithLifecycle()
    val running by automations.running.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf(false) }
    val automation = saved?.get(id) ?: return
    HoldBack(automations, id)
    AutomationPage(
        automation, id in running, words, banners = { NeedBanners(automation.needs()) }, onChange = automations::save,
        onOpen = { part, index -> backStack.add(PartRoute(id, part, index)) }, onAdd = { backStack.add(AddPartRoute(id, it)) },
        onRun = { if (id in running) automations.stop(id) else automations.run(id) }, onLog = { backStack.add(AutomationLogRoute(id)) },
        onPin = { RunActivity.pin(context, automation) },
        onDuplicate = {
            val copy = automation.copy(id = Automations.newId(), name = context.getString(R.string.auto_copy_of, words.title(automation)), enabled = false)
            automations.save(copy)
            backStack.removeLastOrNull()
            backStack.add(AutomationRoute(copy.id))
        },
        onDelete = { deleting = true },
    )
    if (deleting) Confirm(stringResource(R.string.auto_delete), stringResource(R.string.auto_delete_confirm, words.title(automation)), { deleting = false }) {
        backStack.removeLastOrNull()
        automations.delete(id)
    }
}

@Composable
internal fun AutomationPage(
    automation: Automation, isRunning: Boolean, words: Words, banners: @Composable () -> Unit, onChange: (Automation) -> Unit, onOpen: (Part, Int) -> Unit, onAdd: (Part) -> Unit,
    onRun: () -> Unit, onLog: () -> Unit, onPin: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit,
) = PreferenceScreen(
    title = { Text(words.title(automation), maxLines = 1, overflow = TextOverflow.Ellipsis) }, helpUrl = HELP,
    topBarActions = {
        MoreMenu { close ->
            MenuItem(stringResource(R.string.auto_pin), R.drawable.home_24px, automation.steps.isNotEmpty()) { close(); onPin() }
            MenuItem(stringResource(R.string.auto_log), R.drawable.history_24px) { close(); onLog() }
            MenuItem(stringResource(R.string.auto_duplicate), R.drawable.content_copy_24px) { close(); onDuplicate() }
            MenuItem(stringResource(R.string.auto_delete), R.drawable.delete_24px) { close(); onDelete() }
        }
    },
) {
    // Without a condition there is nothing to turn on.
    if (automation.conditions.isNotEmpty()) item { MainSwitchPreference(stringResource(R.string.auto_enabled), automation.enabled, { onChange(automation.copy(enabled = it)) }) }
    item {
        banners()
        // Kept here too, or the cursor would jump while the change goes round.
        var name by remember(automation.id) { mutableStateOf(automation.name) }
        PreferenceCategory {
            Field(stringResource(R.string.auto_edit_name), name, {
                name = it.take(60)
                onChange(automation.copy(name = name))
            })
        }
    }
    item {
        PreferenceCategory(stringResource(R.string.auto_when)) {
            automation.conditions.forEachIndexed { index, condition ->
                PartRow(words.title(condition), words.summary(condition), ConditionKind.of(condition)?.icon, condition.isIncomplete()) { onOpen(Part.When, index) }
            }
            Preference(title = stringResource(R.string.auto_add_condition), icon = R.drawable.add_24px, onClick = { onAdd(Part.When) })
        }
        val moments = automation.conditions.count { it.isMoment }
        val hint = when {
            automation.conditions.isEmpty() -> R.string.auto_when_none
            moments > 1 || moments == 1 && automation.conditions.size > 1 -> R.string.auto_when_moments
            moments == 1 -> R.string.auto_when_moment
            automation.conditions.size > 1 -> R.string.auto_when_all
            else -> null
        }
        if (hint != null) Hint(hint)
    }
    item { Steps(R.string.auto_do, automation.steps, words, { onOpen(Part.Do, it) }) { onAdd(Part.Do) } }
    if (automation.lasts) item {
        Steps(R.string.auto_end, automation.endSteps, words, { onOpen(Part.End, it) }) { onAdd(Part.End) }
        if (automation.endSteps.isEmpty()) Hint(R.string.auto_end_hint)
    }
    item {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ContentButton(
                stringResource(if (isRunning) R.string.auto_halt else R.string.auto_run), if (isRunning) R.drawable.close_24px else R.drawable.play_arrow_24px,
                Modifier.weight(1f), enabled = isRunning || automation.steps.isNotEmpty(), onClick = onRun,
            )
        }
    }
    if (automation.steps.isNotEmpty()) item {
        PreferenceCategory(stringResource(R.string.auto_options)) {
            ListPreference(
                title = stringResource(R.string.auto_again), value = automation.again, onValueChanged = { onChange(automation.copy(again = it)) },
                items = listOf(
                    stringResource(R.string.auto_again_skip) to Again.Skip, stringResource(R.string.auto_again_restart) to Again.Restart, stringResource(R.string.auto_again_queue) to Again.Queue,
                ),
            )
            if (automation.conditions.isNotEmpty()) ListPreference(
                title = stringResource(R.string.auto_pause), value = automation.pause, onValueChanged = { onChange(automation.copy(pause = it)) },
                items = (PAUSES + automation.pause).distinct().sorted().map { (if (it == 0) stringResource(R.string.auto_pause_none) else stringResource(R.string.auto_minutes, it)) to it },
            )
        }
    }
}

private val PAUSES = listOf(0, 1, 5, 15, 30, 60, 180, 720)

@Composable
internal fun Hint(@StringRes text: Int) = Box(Modifier.padding(top = 8.dp)) { Explanation(stringResource(text)) }

@Composable
private fun Steps(@StringRes title: Int, steps: List<Step>, words: Words, onOpen: (Int) -> Unit, onAdd: () -> Unit) = PreferenceCategory(stringResource(title)) {
    steps.forEachIndexed { index, step -> PartRow(words.title(step), words.summary(step), StepKind.of(step)?.icon, step.isIncomplete()) { onOpen(index) } }
    Preference(title = stringResource(R.string.auto_add_step), icon = R.drawable.add_24px, onClick = onAdd)
}

@Composable
private fun PartRow(title: String, summary: String, icon: Int?, incomplete: Boolean, onClick: () -> Unit) = Preference(
    title = { Text(title) },
    summary = summary.takeIf { it.isNotEmpty() }?.let { { Text(it, color = if (incomplete) MaterialTheme.colorScheme.error else Color.Unspecified, maxLines = 3, overflow = TextOverflow.Ellipsis) } },
    icon = { Sym(icon ?: R.drawable.error_24px, tint = MaterialTheme.colorScheme.primary) }, onClick = onClick,
)
