// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.appmanager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.LargeMessage
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.network.AppIcon
import de.mm20.launcher2.ui.settings.network.SearchField
import de.mm20.launcher2.ui.settings.network.ViewButton
import de.mm20.launcher2.ui.settings.shizuku.ShizukuBanner
import de.mm20.launcher2.ui.settings.syncthing.rowShape
import kotlinx.serialization.Serializable
import local.escale.network.AppRule
import local.escale.network.Network
import local.escale.shizuku.Background
import local.escale.shizuku.Keep
import local.escale.shizuku.PhoneApp
import local.escale.shizuku.PhoneApps
import local.escale.shizuku.ShizukuAccess
import local.escale.shizuku.ShizukuState
import org.koin.compose.koinInject

@Serializable
data object AppManagerRoute : NavKey

internal const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/app-manager.md"

@Composable
fun AppManagerScreen() {
    val backStack = LocalBackStack.current
    val apps: PhoneApps = koinInject()
    val shizuku: ShizukuAccess = koinInject()
    val network: Network = koinInject()
    val state by shizuku.state.collectAsStateWithLifecycle()
    val config by network.config.collectAsStateWithLifecycle()
    var all by remember { mutableStateOf<List<PhoneApp>?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    // An app's own page may have changed it, and so may Android's settings.
    LifecycleResumeEffect(Unit) {
        shizuku.refresh()
        tick++
        onPauseOrDispose {}
    }
    LaunchedEffect(tick) { all = apps.all() }
    AppList(all, config.apps, state) { backStack.add(ManagedAppRoute(it.name)) }
}

/** Every app is in one of them. */
internal enum class AppView(val label: Int) {
    Own(R.string.appman_own), System(R.string.appman_system), Off(R.string.appman_off);

    fun has(app: PhoneApp) = this == when {
        app.isOff -> Off
        app.system -> System
        else -> Own
    }
}

@Composable
internal fun AppList(all: List<PhoneApp>?, rules: Map<String, AppRule>, state: ShizukuState, start: AppView = AppView.Own, onOpen: (PhoneApp) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var view by rememberSaveable { mutableStateOf(start) }
    val shown = remember(all, search, view) {
        val text = search.trim()
        all.orEmpty().filter {
            if (text.isEmpty()) view.has(it) else it.label.contains(text, ignoreCase = true) || it.name.contains(text, ignoreCase = true)
        }
    }
    PreferenceScreen(title = { Text(stringResource(R.string.appman_name)) }, helpUrl = HELP, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (state != ShizukuState.Ready) item(key = "shizuku") {
            Box(Modifier.padding(bottom = 10.dp)) { ShizukuBanner(state, stringResource(R.string.appman_without_shizuku)) }
        }
        item(key = "search") { Box(Modifier.padding(bottom = 10.dp)) { SearchField(search, stringResource(R.string.appman_search)) { search = it } } }
        // A search looks everywhere.
        if (search.isBlank()) item(key = "view") {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (one in AppView.entries) ViewButton(stringResource(one.label), view == one, first = one.ordinal == 0, last = one == AppView.entries.last()) { view = one }
            }
        }
        if (all == null) item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if (shown.isEmpty()) item(key = "none") {
            LargeMessage(
                Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 96.dp), if (search.isBlank()) R.drawable.ac_unit_24px else R.drawable.search_24px,
                stringResource(if (search.isBlank()) R.string.appman_off_empty else R.string.appman_empty), MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(shown, key = { _, app -> app.name }) { index, app ->
            Box(Modifier.clip(rowShape(index, shown.size))) {
                val states = app.states(rules[app.name])
                Preference(
                    title = { Text(app.label) },
                    // Several parts of the phone go by the same name.
                    summary = if (states.isEmpty() && !app.system) null else {
                        {
                            Text(
                                if (states.isEmpty()) app.name else states.joinToString(" · "),
                                color = if (states.isEmpty() || app.isOff) Color.Unspecified else MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    icon = { AppIcon(app.name) },
                    onClick = { onOpen(app) },
                )
            }
        }
    }
}

/** What is held back, in a few words. Nothing for an app that is as Android would have it. */
@Composable
private fun PhoneApp.states(rule: AppRule?): List<String> = buildList {
    if (!installed) add(stringResource(R.string.appman_state_removed))
    if (frozen) add(stringResource(if (keep == Keep.Elsewhere) R.string.appman_state_off else R.string.appman_state_frozen))
    if (isOff) return@buildList
    if (background == Background.Never) add(stringResource(R.string.appman_state_background))
    if (rule == AppRule.Blocked) add(stringResource(R.string.appman_state_network))
    if (rule == AppRule.WifiOnly) add(stringResource(R.string.appman_state_wifi))
}
