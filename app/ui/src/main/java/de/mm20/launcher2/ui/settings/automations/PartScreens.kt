// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.network.SearchField
import de.mm20.launcher2.ui.settings.syncthing.ContentButton
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import de.mm20.launcher2.ui.settings.syncthing.MenuItem
import de.mm20.launcher2.ui.settings.syncthing.MoreMenu
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import local.escale.automations.Automations
import local.escale.automations.COMPARE_LABELS
import local.escale.automations.ConditionKind
import local.escale.automations.Field
import local.escale.automations.Group
import local.escale.automations.Need
import local.escale.automations.StepKind
import local.escale.automations.Words
import local.escale.automations.core.Automation
import local.escale.automations.core.Check
import local.escale.automations.core.Condition
import local.escale.automations.core.Step
import local.escale.automations.isIncomplete
import org.koin.compose.koinInject

/** Picks what kind of condition or step to add. */
@Serializable
data class AddPartRoute(val id: String, val part: Part) : NavKey

/** One condition or step, by its place. */
@Serializable
data class PartRoute(val id: String, val part: Part, val index: Int) : NavKey

// ---------------------------------------------------------------- a new one

private class Choice(val group: Group, @StringRes val label: Int, @DrawableRes val icon: Int, val add: (Automation) -> Automation, val hasPage: Boolean)

private fun choices(part: Part): List<Choice> = if (part == Part.When) ConditionKind.entries.map { kind ->
    Choice(kind.group, kind.label, kind.icon, { it.copy(conditions = it.conditions + kind.make()) }, kind.fields.isNotEmpty())
} else StepKind.entries.map { kind ->
    Choice(kind.group, kind.label, kind.icon, { if (part == Part.Do) it.copy(steps = it.steps + kind.make()) else it.copy(endSteps = it.endSteps + kind.make()) }, kind.fields.isNotEmpty())
}

@Composable
fun AddPartScreen(id: String, part: Part) {
    val automations: Automations = koinInject()
    val backStack = LocalBackStack.current
    val saved by automations.saved.collectAsStateWithLifecycle()
    val automation = saved?.get(id) ?: return
    HoldBack(automations, id)
    ChoicePage(part) { choice ->
        val new = choice.add(automation)
        automations.save(new)
        backStack.removeLastOrNull()
        if (choice.hasPage) backStack.add(PartRoute(id, part, new.size(part) - 1))
    }
}

private fun Automation.size(part: Part) = when (part) {
    Part.When -> conditions
    Part.Do -> steps
    Part.End -> endSteps
}.size

@Composable
internal fun ChoicePreview(part: Part) = ChoicePage(part) {}

@Composable
private fun ChoicePage(part: Part, onChoose: (Choice) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val all = remember(part) { choices(part) }
    val context = LocalContext.current
    val shown = all.filter { search.isBlank() || context.getString(it.label).contains(search.trim(), ignoreCase = true) || context.getString(it.group.label).contains(search.trim(), ignoreCase = true) }
    PreferenceScreen(title = stringResource(if (part == Part.When) R.string.auto_add_condition else R.string.auto_add_step), helpUrl = HELP) {
        item { SearchField(search, stringResource(R.string.auto_search)) { search = it } }
        if (shown.isEmpty()) item { Explanation(stringResource(R.string.auto_search_empty)) }
        for ((group, some) in shown.groupBy { it.group }) item(key = group) {
            PreferenceCategory(stringResource(group.label)) {
                for (choice in some) Preference(title = stringResource(choice.label), icon = choice.icon, onClick = { onChoose(choice) })
            }
        }
    }
}

// ---------------------------------------------------------------- one of them

@Composable
fun PartScreen(route: PartRoute) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val automations: Automations = koinInject()
    val words: Words = koinInject()
    val backStack = LocalBackStack.current
    val saved by automations.saved.collectAsStateWithLifecycle()
    val automation = saved?.get(route.id) ?: return
    HoldBack(automations, route.id)
    // Moving it changes its place, but not the page.
    var index by rememberSaveable { mutableStateOf(route.index) }
    if (route.part == Part.When) {
        val condition = automation.conditions.getOrNull(index) ?: return
        ConditionPage(
            condition, words, automation, { NeedBanners(ConditionKind.of(condition)?.needs(condition).orEmpty()) },
            onChange = { automations.save(automation.copy(conditions = automation.conditions.with(index, it))) },
        ) {
            automations.save(automation.copy(conditions = automation.conditions - condition))
            backStack.removeLastOrNull()
        }
        return
    }
    val steps = if (route.part == Part.Do) automation.steps else automation.endSteps
    val step = steps.getOrNull(index) ?: return
    val change = { new: List<Step> -> automations.save(if (route.part == Part.Do) automation.copy(steps = new) else automation.copy(endSteps = new)) }
    CompositionLocalProvider(LocalVariables provides saved?.variables.orEmpty().keys) { StepPage(
        step, words, automation, first = index == 0, last = index == steps.lastIndex, banners = { NeedBanners(StepKind.of(step)?.needs(step).orEmpty()) },
        onChange = { change(steps.with(index, it)) },
        onMove = { by ->
            change(steps.with(index, steps[index + by]).with(index + by, step))
            index += by
        },
        onDuplicate = { change(steps.take(index + 1) + step + steps.drop(index + 1)) },
        onRemove = {
            change(steps.filterIndexed { at, _ -> at != index })
            backStack.removeLastOrNull()
        },
        onTry = {
            scope.launch {
                val problem = automations.attempt(automation, step)
                android.widget.Toast.makeText(context, problem ?: context.getString(R.string.auto_try_done), android.widget.Toast.LENGTH_LONG).show()
            }
        },
    ) }
}

private fun <T> List<T>.with(index: Int, value: T) = mapIndexed { at, old -> if (at == index) value else old }

@Composable
internal fun ConditionPage(condition: Condition, words: Words, automation: Automation, banners: @Composable () -> Unit, onChange: (Condition) -> Unit, onRemove: () -> Unit) {
    val kind = ConditionKind.of(condition)
    PreferenceScreen(
        title = { Text(stringResource(kind?.label ?: R.string.auto_unknown), maxLines = 1, overflow = TextOverflow.Ellipsis) }, helpUrl = HELP,
        topBarActions = { MoreMenu { close -> MenuItem(stringResource(R.string.auto_remove), R.drawable.delete_24px) { close(); onRemove() } } },
    ) {
        item {
            banners()
            if (kind != null) PreferenceCategory {
                for (field in kind.fields) {
                    if (field.key == "value" && condition["how"] in listOf("Empty", "NotEmpty")) continue
                    FieldInput(field, condition.values, words, automation) { onChange(condition.copy(values = condition.values + it)) }
                }
            }
        }
        if (!condition.isMoment) item {
            PreferenceCategory { SwitchPreference(title = stringResource(R.string.auto_not_switch), summary = stringResource(R.string.auto_not_switch_hint), value = condition.not, onValueChanged = { onChange(condition.copy(not = it)) }) }
        }
        kind?.help?.let { item { Explanation(stringResource(it)) } }
    }
}

@Composable
internal fun StepPage(
    step: Step, words: Words, automation: Automation, first: Boolean, last: Boolean, banners: @Composable () -> Unit,
    onChange: (Step) -> Unit, onMove: (Int) -> Unit, onDuplicate: () -> Unit, onRemove: () -> Unit, onTry: () -> Unit,
) {
    val kind = StepKind.of(step)
    PreferenceScreen(
        title = { Text(stringResource(kind?.label ?: R.string.auto_unknown), maxLines = 1, overflow = TextOverflow.Ellipsis) }, helpUrl = HELP,
        topBarActions = {
            MoreMenu { close ->
                MenuItem(stringResource(R.string.auto_move_up), R.drawable.arrow_upward_24px, !first) { close(); onMove(-1) }
                MenuItem(stringResource(R.string.auto_move_down), R.drawable.arrow_downward_24px, !last) { close(); onMove(1) }
                MenuItem(stringResource(R.string.auto_duplicate), R.drawable.content_copy_24px) { close(); onDuplicate() }
                MenuItem(stringResource(R.string.auto_remove), R.drawable.delete_24px) { close(); onRemove() }
            }
        },
    ) {
        item {
            banners()
            if (kind != null) PreferenceCategory {
                for (field in kind.fields) {
                    // What another choice makes pointless.
                    if (kind == StepKind.Web && field.key == "body" && step["method"].let { it.isEmpty() || it == "GET" }) continue
                    if (kind == StepKind.Brightness && field.key == "level" && step["auto"] == "true") continue
                    FieldInput(field, step.values, words, automation) { onChange(step.copy(values = step.values + it)) }
                }
            }
        }
        kind?.help?.let { item { Explanation(stringResource(it)) } }
        if (kind != null) item { ContentButton(stringResource(R.string.auto_try), R.drawable.play_arrow_24px, Modifier.fillMaxWidth(), enabled = !step.isIncomplete(), onClick = onTry) }
        item {
            val only = step.only
            PreferenceCategory {
                SwitchPreference(title = stringResource(R.string.auto_only), summary = stringResource(R.string.auto_only_hint), value = only != null, onValueChanged = { onChange(step.copy(only = if (it) Check() else null)) })
                if (only != null) {
                    TextInput(stringResource(R.string.auto_only_left), only.left, automation, filled = true) { onChange(step.copy(only = only.copy(left = it))) }
                    ListPreference(
                        title = stringResource(R.string.auto_compare), items = COMPARE_LABELS.map { (how, label) -> stringResource(label) to how }, value = only.how,
                        onValueChanged = { onChange(step.copy(only = only.copy(how = it))) },
                    )
                    if (only.how.needsRight) TextInput(stringResource(R.string.auto_only_right), only.right, automation, filled = true) { onChange(step.copy(only = only.copy(right = it))) }
                }
                SwitchPreference(title = stringResource(R.string.auto_go_on), value = step.goOn, onValueChanged = { onChange(step.copy(goOn = it)) })
            }
        }
    }
}
