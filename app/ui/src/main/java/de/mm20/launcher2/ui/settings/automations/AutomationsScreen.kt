// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.PreferenceWithSwitch
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.network.ago
import de.mm20.launcher2.ui.settings.syncthing.ContentButton
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import de.mm20.launcher2.ui.settings.syncthing.Sym
import kotlinx.serialization.Serializable
import local.escale.automations.Automations
import local.escale.automations.ConditionKind
import local.escale.automations.Example
import local.escale.automations.Need
import local.escale.automations.Words
import local.escale.automations.core.Automation
import local.escale.automations.core.Outcome
import local.escale.automations.core.Run
import local.escale.automations.needs
import local.escale.automations.needsWatching
import org.koin.compose.koinInject

@Serializable
data object AutomationsRoute : NavKey

@Serializable
data object ExamplesRoute : NavKey

internal const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/automations.md"

@Composable
fun AutomationsScreen() {
    val context = LocalContext.current
    val automations: Automations = koinInject()
    val words: Words = koinInject()
    val backStack = LocalBackStack.current
    val saved by automations.saved.collectAsStateWithLifecycle()
    val runs by automations.runs.collectAsStateWithLifecycle()
    val running by automations.running.collectAsStateWithLifecycle()
    val active by automations.active.collectAsStateWithLifecycle()
    // A new one that was left without anything in it.
    LaunchedEffect(Unit) { automations.saved.value?.automations?.filter { it.isBlank }?.forEach { automations.delete(it.id) } }
    val all = saved?.automations?.filterNot { it.isBlank } ?: return
    AutomationsPage(
        all, runs, running, active, words,
        banners = { NeedBanners(all.filter { it.enabled }.flatMap { it.needs() }.toSet() + if (all.any { it.needsWatching() }) setOf(Need.Battery) else emptySet()) },
        onOpen = { backStack.add(AutomationRoute(it.id)) }, onRun = { if (it.id in running) automations.stop(it.id) else automations.run(it.id) }, onEnabled = { automation, on -> automations.setEnabled(automation.id, on) },
        onNew = {
            val new = Automation(Automations.newId(), enabled = true)
            automations.save(new)
            backStack.add(AutomationRoute(new.id))
        },
        onExample = { backStack.add(AutomationRoute(it.make(context).also(automations::save).id)) },
        onExamples = { backStack.add(ExamplesRoute) }, onVariables = { backStack.add(VariablesRoute) }, onLog = { backStack.add(AutomationLogRoute()) },
    )
}

internal val Automation.isBlank get() = name.isBlank() && conditions.isEmpty() && steps.isEmpty() && endSteps.isEmpty()

@Composable
internal fun AutomationsPage(
    all: List<Automation>, runs: List<Run>, running: Set<String>, active: Set<String>, words: Words, banners: @Composable () -> Unit,
    onOpen: (Automation) -> Unit, onRun: (Automation) -> Unit, onEnabled: (Automation, Boolean) -> Unit, onNew: () -> Unit, onExample: (Example) -> Unit, onExamples: () -> Unit, onVariables: () -> Unit, onLog: () -> Unit,
) = PreferenceScreen(title = stringResource(R.string.auto_name), helpUrl = HELP) {
    if (all.isNotEmpty()) item {
        banners()
        PreferenceCategory {
            for (automation in all) {
                if (automation.conditions.isEmpty()) {
                    ByHand(automation, runs.firstOrNull { it.automation == automation.id }, automation.id in running, words, { onRun(automation) }) { onOpen(automation) }
                    continue
                }
                val last = runs.firstOrNull { it.automation == automation.id && it.outcome != Outcome.Skipped }
                PreferenceWithSwitch(
                    title = words.title(automation),
                    summary = words.conditions(automation) + "\n" + state(automation, last, automation.id in running, automation.id in active),
                    icon = if (last?.outcome == Outcome.Failed) R.drawable.error_24px else ConditionKind.of(automation.conditions.first())?.icon ?: R.drawable.error_24px,
                    switchValue = automation.enabled, onSwitchChanged = { onEnabled(automation, it) }, onClick = { onOpen(automation) },
                )
            }
        }
    }
    item { ContentButton(stringResource(R.string.auto_new), R.drawable.add_24px, Modifier.fillMaxWidth(), main = true, onClick = onNew) }
    if (all.isEmpty()) examples(onExample)
    item {
        PreferenceCategory {
            if (all.isNotEmpty()) Preference(title = stringResource(R.string.auto_examples), icon = R.drawable.auto_awesome_24dp, onClick = onExamples)
            Preference(title = stringResource(R.string.auto_variables), icon = R.drawable.data_object_24px, onClick = onVariables)
            Preference(title = stringResource(R.string.auto_log), icon = R.drawable.history_24px, onClick = onLog)
        }
    }
}

/** One that waits for nothing has no switch, but a button. */
@Composable
private fun ByHand(automation: Automation, last: Run?, isRunning: Boolean, words: Words, onRun: () -> Unit, onOpen: () -> Unit) = Preference(
    title = words.title(automation), summary = words.conditions(automation) + "\n" + state(automation, last, isRunning, false),
    icon = if (last?.outcome == Outcome.Failed) R.drawable.error_24px else R.drawable.bolt_24px, onClick = onOpen,
    controls = {
        FilledTonalIconButton(onRun, enabled = isRunning || automation.steps.isNotEmpty(), shape = MaterialTheme.shapes.medium) {
            Sym(if (isRunning) R.drawable.close_24px else R.drawable.play_arrow_24px, stringResource(if (isRunning) R.string.auto_halt else R.string.auto_run))
        }
    },
)

@Composable
private fun state(automation: Automation, last: Run?, isRunning: Boolean, isActive: Boolean): String = when {
    isRunning -> stringResource(R.string.auto_is_running)
    automation.steps.isEmpty() && automation.endSteps.isEmpty() -> stringResource(R.string.auto_nothing)
    last?.outcome == Outcome.Failed -> last.reason
    isActive -> stringResource(R.string.auto_is_active)
    last != null -> stringResource(R.string.auto_last, ago(last.start))
    else -> stringResource(R.string.auto_never)
}

private fun LazyListScope.examples(onExample: (Example) -> Unit) = item {
    val context = LocalContext.current
    PreferenceCategory(stringResource(R.string.auto_examples)) {
        for (example in Example.entries) Preference(
            title = stringResource(example.label), summary = stringResource(example.text),
            icon = remember { ConditionKind.of(example.make(context).conditions.first())!!.icon }, onClick = { onExample(example) },
        )
    }
    Box(Modifier.padding(top = 8.dp)) { Explanation(stringResource(R.string.auto_examples_hint)) }
}

@Composable
fun ExamplesScreen() {
    val context = LocalContext.current
    val automations: Automations = koinInject()
    val backStack = LocalBackStack.current
    PreferenceScreen(title = stringResource(R.string.auto_examples), helpUrl = HELP) {
        examples {
            val new = it.make(context)
            automations.save(new)
            // Back leads to the list, where it is by then.
            backStack.removeLastOrNull()
            backStack.add(AutomationRoute(new.id))
        }
    }
}
