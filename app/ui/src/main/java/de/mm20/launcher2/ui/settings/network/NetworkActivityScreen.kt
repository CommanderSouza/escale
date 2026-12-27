// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.LargeMessage
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.settings.syncthing.Sym
import de.mm20.launcher2.ui.settings.syncthing.rowShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.network.Domains
import local.escale.network.Event
import local.escale.network.Network
import local.escale.network.Reason
import org.koin.compose.koinInject
import java.util.Date

@Serializable
data object NetworkActivityRoute : NavKey

@Composable
fun NetworkActivityScreen() {
    val context = LocalContext.current
    val network: Network = koinInject()
    val scope = rememberCoroutineScope()
    val events by network.events.collectAsStateWithLifecycle(emptyList())
    val config by network.config.collectAsStateWithLifecycle()
    val names = remember(events.map { it.app }.toSet()) { events.map { it.app }.toSet() }
    val labels by produceState(emptyMap<String, String>(), names) {
        value = withContext(Dispatchers.IO) {
            names.filter { it.isNotEmpty() }.associateWith { name ->
                runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(name, 0)).toString() } }.getOrDefault(name)
            }
        }
    }
    var app by remember { mutableStateOf<String?>(null) }
    ActivityLog(
        events, labels, config.domains,
        onDomain = { name, through -> network.change { it.copy(domains = if (through == null) it.domains - name else it.domains + (name to through)) } },
        onApp = { app = it }, onClear = { scope.launch { network.clearEvents() } },
    )
    app?.let { name ->
        AppRuleDialog(labels[name] ?: name, config.apps[name], { app = null }) { rule -> network.change { it.copy(apps = it.apps.with(name, rule)) } }
    }
}

@Composable
internal fun ActivityLog(
    events: List<Event>, labels: Map<String, String>, rules: Map<String, Boolean>, onDomain: (String, Boolean?) -> Unit, onApp: (String) -> Unit, onClear: () -> Unit,
) {
    val time = DateFormat.getTimeFormat(LocalContext.current)
    var blocked by rememberSaveable { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Event?>(null) }
    val shown = remember(events, blocked) { if (blocked) events.filter { it.blocked != null } else events }
    PreferenceScreen(
        title = { Text(stringResource(R.string.network_activity)) },
        topBarActions = {
            if (events.isNotEmpty()) IconButton(onClick = onClear) { Sym(R.drawable.delete_24px, stringResource(R.string.network_activity_clear)) }
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "view") {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                ViewButton(stringResource(R.string.network_activity_all), !blocked, first = true) { blocked = false }
                ViewButton(stringResource(R.string.network_activity_blocked), blocked, first = false) { blocked = true }
            }
        }
        if (shown.isEmpty()) item(key = "none") {
            LargeMessage(
                Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 96.dp), R.drawable.history_24px,
                stringResource(R.string.network_activity_empty), MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(shown) { index, event ->
            Box(Modifier.clip(rowShape(index, shown.size))) {
                Preference(
                    title = { Text(event.target) },
                    summary = {
                        val who = if (event.app.isEmpty()) event.source() else labels[event.app] ?: event.app
                        val clock = time.format(Date(event.time))
                        Column {
                            Text("$who · " + if (event.count > 1) stringResource(R.string.network_event_times, clock, event.count) else clock)
                            Text(event.outcome(), color = if (event.blocked != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    icon = { if (event.app.isEmpty()) Sym(if (event.dns) R.drawable.language_24px else R.drawable.public_24px) else AppIcon(event.app) },
                    onClick = { chosen = event },
                )
            }
        }
    }
    chosen?.let { event ->
        val domain = remember(event) { Domains.clean(event.target) }
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(event.target) },
            text = {
                Text(
                    event.outcome() + when (domain?.let { Domains.rule(rules, it) }) {
                        null -> ""
                        true -> "\n" + stringResource(R.string.network_domain_allowed)
                        false -> "\n" + stringResource(R.string.network_domain_blocked)
                    },
                )
            },
            confirmButton = {
                if (event.app.isNotEmpty()) TextButton(onClick = { chosen = null; onApp(event.app) }) { Text(stringResource(R.string.network_activity_app_rules)) }
                if (domain != null) {
                    val through = Domains.rule(rules, domain)
                    if (through != true) TextButton(onClick = { chosen = null; onDomain(domain, true) }) { Text(stringResource(R.string.network_domain_allow)) }
                    if (through != false) TextButton(onClick = { chosen = null; onDomain(domain, false) }) { Text(stringResource(R.string.network_domain_block)) }
                }
            },
            dismissButton = {
                if (domain in rules) TextButton(onClick = { chosen = null; onDomain(domain!!, null) }) { Text(stringResource(R.string.network_domain_remove)) }
            },
        )
    }
}

/** One of two views: the group's outer corners are large, the ones between small, whatever is chosen. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RowScope.ViewButton(text: String, chosen: Boolean, first: Boolean, onClick: () -> Unit) {
    val outer = MaterialTheme.shapes.large as CornerBasedShape
    val inner = MaterialTheme.shapes.small as CornerBasedShape
    val shape = if (first) outer.copy(topEnd = inner.topEnd, bottomEnd = inner.bottomEnd) else outer.copy(topStart = inner.topStart, bottomStart = inner.bottomStart)
    ToggleButton(
        chosen, { onClick() }, Modifier.weight(1f).height(40.dp), shapes = ToggleButtonShapes(shape, shape, shape),
        colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright),
    ) { Text(text) }
}

@Composable
private fun Event.source() = stringResource(if (dns) R.string.network_event_dns else R.string.network_event_unknown)

@Composable
private fun Event.outcome(): String = when (blocked) {
    null -> tunnel?.let { stringResource(R.string.network_event_through, it) } ?: stringResource(R.string.network_event_direct)
    Reason.App -> stringResource(R.string.network_event_app)
    Reason.Mobile -> stringResource(R.string.network_event_mobile)
    Reason.Domain -> stringResource(R.string.network_event_domain)
    Reason.List -> stringResource(R.string.network_event_list, list.orEmpty())
    Reason.Tunnel -> stringResource(R.string.network_event_tunnel)
}
