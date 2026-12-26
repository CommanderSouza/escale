// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.PreferenceWithSwitch
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.settings.feed.Confirm
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import local.escale.network.KnownLists
import local.escale.network.ListSource
import local.escale.network.ListState
import local.escale.network.Network
import org.koin.compose.koinInject
import java.net.URI
import java.util.UUID

@Serializable
data object NetworkListsRoute : NavKey

@Composable
fun NetworkListsScreen() {
    val network: Network = koinInject()
    val scope = rememberCoroutineScope()
    val config by network.config.collectAsStateWithLifecycle()
    val states by network.listStates.collectAsStateWithLifecycle()
    val loading by network.listsLoading.collectAsStateWithLifecycle()
    Blocklists(
        config.lists, states, loading,
        onChange = { edit -> network.change { it.copy(lists = edit(it.lists)) } },
        onUpdate = { scope.launch { network.refreshLists(all = true) } },
    )
}

@Composable
internal fun Blocklists(
    lists: List<ListSource>, states: Map<String, ListState>, loading: Set<String>,
    onChange: ((List<ListSource>) -> List<ListSource>) -> Unit, onUpdate: () -> Unit,
) {
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<ListSource?>(null) }
    val own = lists.filter { list -> KnownLists.none { it.id == list.id } }
    PreferenceScreen(title = stringResource(R.string.network_lists)) {
        item {
            PreferenceCategory {
                for (known in KnownLists) {
                    val list = lists.firstOrNull { it.id == known.id }
                    SwitchPreference(
                        title = known.name, summary = if (list?.enabled == true) state(states[known.id], known.id in loading) else null,
                        value = list?.enabled == true, onValueChanged = { on -> onChange { it.with(known.copy(enabled = on)) } },
                    )
                }
            }
        }
        item { Explanation(stringResource(R.string.network_lists_hagezi)) }
        item {
            PreferenceCategory(stringResource(R.string.network_lists_own)) {
                for (list in own) PreferenceWithSwitch(
                    title = list.name, summary = if (list.enabled) state(states[list.id], list.id in loading) else null, onClick = { removing = list },
                    switchValue = list.enabled, onSwitchChanged = { on -> onChange { it.with(list.copy(enabled = on)) } },
                )
                Preference(title = stringResource(R.string.network_list_add), icon = R.drawable.add_24px, onClick = { adding = true })
            }
        }
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.network_lists_update), icon = R.drawable.refresh_24px,
                    enabled = loading.isEmpty() && lists.any { it.enabled }, onClick = onUpdate,
                )
            }
        }
        item { Explanation(stringResource(R.string.network_lists_note)) }
    }
    if (adding) AddressDialog(stringResource(R.string.network_list_add), "", stringResource(R.string.network_list_address), null, { adding = false }) { address ->
        val url = runCatching { URI(address) }.getOrNull()?.takeIf { it.scheme.equals("https", ignoreCase = true) && it.host != null }
            ?: return@AddressDialog context.getString(R.string.network_list_invalid)
        val name = url.host + url.path.orEmpty().trimEnd('/').substringAfterLast('/').let { if (it.isEmpty()) "" else " · $it" }
        onChange { it + ListSource(UUID.randomUUID().toString(), name, address) }
        null
    }
    removing?.let { list ->
        Confirm(stringResource(R.string.network_list_remove), list.url, onDismiss = { removing = null }) { onChange { all -> all.filter { it.id != list.id } } }
    }
}

private fun List<ListSource>.with(list: ListSource) = if (any { it.id == list.id }) map { if (it.id == list.id) list else it } else this + list

@Composable
private fun state(state: ListState?, loading: Boolean): String {
    if (loading) return stringResource(R.string.network_list_loading)
    if (state == null || state.names == 0) return stringResource(if (state?.failed == true) R.string.network_list_failed else R.string.network_list_missing)
    val names = pluralStringResource(R.plurals.network_lists_names, state.names, number(state.names))
    return if (state.failed) stringResource(R.string.network_list_failed_old, names) else stringResource(R.string.network_lists_summary, names, ago(state.checked))
}
