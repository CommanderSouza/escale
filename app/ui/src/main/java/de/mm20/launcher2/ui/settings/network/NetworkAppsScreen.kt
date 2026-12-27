// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.settings.syncthing.MoreMenu
import de.mm20.launcher2.ui.settings.syncthing.MenuItem
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import de.mm20.launcher2.ui.settings.syncthing.Sym
import de.mm20.launcher2.ui.settings.syncthing.rowShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.network.AppRule
import local.escale.network.Network
import org.koin.compose.koinInject
import java.text.Collator

@Serializable
data object NetworkAppsRoute : NavKey

/** An app that may use the network. */
internal data class NetworkApp(val name: String, val label: String, val system: Boolean)

private fun apps(context: Context): List<NetworkApp> {
    val manager = context.packageManager
    val order = Collator.getInstance()
    return manager.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        .filter { it.packageName != context.packageName && it.requestedPermissions?.contains(Manifest.permission.INTERNET) == true }
        .mapNotNull { it.applicationInfo }
        .map { NetworkApp(it.packageName, it.loadLabel(manager).toString(), it.flags and ApplicationInfo.FLAG_SYSTEM != 0 && it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0) }
        .sortedWith { a, b -> order.compare(a.label, b.label) }
}

@Composable
fun NetworkAppsScreen() {
    val context = LocalContext.current
    val network: Network = koinInject()
    val config by network.config.collectAsStateWithLifecycle()
    val all by produceState<List<NetworkApp>?>(null) { value = withContext(Dispatchers.IO) { apps(context) } }
    AppRules(all, config.apps) { app, rule -> network.change { it.copy(apps = it.apps.with(app, rule)) } }
}

internal fun Map<String, AppRule>.with(app: String, rule: AppRule?) = if (rule == null) this - app else this + (app to rule)

@Composable
internal fun AppRules(all: List<NetworkApp>?, rules: Map<String, AppRule>, onChange: (String, AppRule?) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf(false) }
    var changing by remember { mutableStateOf<NetworkApp?>(null) }
    // Rules stay in place while they are set, so the order is that of the moment the screen opened.
    val first = remember { rules.keys }
    val shown = remember(all, search, system) {
        all.orEmpty().filter { app ->
            if (search.isNotBlank()) app.label.contains(search.trim(), ignoreCase = true) || app.name.contains(search.trim(), ignoreCase = true)
            else system || !app.system || app.name in first
        }.sortedByDescending { it.name in first }
    }
    PreferenceScreen(
        title = { Text(stringResource(R.string.network_apps)) },
        topBarActions = {
            MoreMenu { close ->
                MenuItem(stringResource(if (system) R.string.network_apps_system_hide else R.string.network_apps_system), R.drawable.android_24px) {
                    close()
                    system = !system
                }
            }
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "search") { Box(Modifier.padding(bottom = 10.dp)) { SearchField(search, stringResource(R.string.network_apps_search)) { search = it } } }
        if (all == null) item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if (shown.isEmpty()) item(key = "none") { Explanation(stringResource(R.string.network_apps_empty)) }
        itemsIndexed(shown, key = { _, app -> app.name }) { index, app ->
            Box(Modifier.clip(rowShape(index, shown.size))) {
                val rule = rules[app.name]
                Preference(
                    title = { Text(app.label) },
                    summary = rule?.let { { Text(stringResource(ruleName(it)), color = if (it == AppRule.Blocked) MaterialTheme.colorScheme.error else Color.Unspecified) } },
                    icon = { AppIcon(app.name) },
                    onClick = { changing = app },
                )
            }
        }
    }
    changing?.let { app -> AppRuleDialog(app.label, rules[app.name], { changing = null }) { onChange(app.name, it) } }
}

@Composable
internal fun AppIcon(name: String) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, name) {
        value = withContext(Dispatchers.IO) {
            // Also for an app that came with the phone and was uninstalled
            runCatching {
                context.packageManager.run { getApplicationInfo(name, PackageManager.MATCH_UNINSTALLED_PACKAGES).loadIcon(this) }.toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        icon?.let { Image(it, null, Modifier.size(32.dp)) } ?: Sym(R.drawable.android_24px)
    }
}

internal fun ruleName(rule: AppRule?) = when (rule) {
    null -> R.string.network_rule_allowed
    AppRule.WifiOnly -> R.string.network_rule_wifi
    AppRule.Blocked -> R.string.network_rule_blocked
    AppRule.LeftOut -> R.string.network_rule_left_out
}

private fun ruleSummary(rule: AppRule?) = when (rule) {
    null -> R.string.network_rule_allowed_summary
    AppRule.WifiOnly -> R.string.network_rule_wifi_summary
    AppRule.Blocked -> R.string.network_rule_blocked_summary
    AppRule.LeftOut -> R.string.network_rule_left_out_summary
}

/** Picks what an app may do; a tap is the choice. */
@Composable
internal fun AppRuleDialog(label: String, now: AppRule?, onDismiss: () -> Unit, onChoose: (AppRule?) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(label) },
    text = {
        Column {
            for (rule in listOf(null, AppRule.WifiOnly, AppRule.Blocked, AppRule.LeftOut)) ListItem(
                headlineContent = { Text(stringResource(ruleName(rule))) }, supportingContent = { Text(stringResource(ruleSummary(rule))) },
                leadingContent = { RadioButton(selected = rule == now, onClick = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clip(MaterialTheme.shapes.small).clickable {
                    onChoose(rule)
                    onDismiss()
                },
            )
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
)
