// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.appmanager

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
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
import de.mm20.launcher2.ui.settings.syncthing.MenuItem
import de.mm20.launcher2.ui.settings.syncthing.MoreMenu
import de.mm20.launcher2.ui.settings.syncthing.rowShape
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
    var busy by remember { mutableStateOf(false) }
    OnAppsChanged { if (!busy) tick++ }
    LaunchedEffect(tick) { all = apps.all() }
    AppList(
        all, config.apps, state, busy = busy,
        onBatch = { batch, chosen ->
            scope.launch(NonCancellable) {
                busy = true
                // All of them, whatever happens to one, and also when the page is left meanwhile
                val failed = chosen.mapNotNull { app -> batch.act(apps, app.name)?.let { app to it } }
                val text = if (failed.isEmpty()) context.resources.getQuantityString(R.plurals.appman_batch_done, chosen.size, chosen.size)
                else failed.joinToString("\n") { (app, error) -> context.getString(R.string.appman_batch_failed, app.label, error) }
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                busy = false
                tick++
            }
        },
        onCaches = {
            scope.launch {
                busy = true
                var freed = 0L
                val error = apps.clearCaches { freed = it }
                val text = error ?: context.getString(R.string.appman_caches_cleared, Formatter.formatShortFileSize(context, freed))
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                busy = false
            }
        },
    ) { backStack.add(ManagedAppRoute(it.name)) }
}

/** Android uninstalls after its question is gone, so coming back to the page is too early to look. */
@Composable
internal fun OnAppsChanged(then: () -> Unit) {
    val context = LocalContext.current
    val now by rememberUpdatedState(then)
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = now()
        }
        val filter = IntentFilter().apply {
            for (action in listOf(Intent.ACTION_PACKAGE_ADDED, Intent.ACTION_PACKAGE_CHANGED, Intent.ACTION_PACKAGE_REMOVED)) addAction(action)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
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
internal fun AppList(
    all: List<PhoneApp>?, rules: Map<String, AppRule>, state: ShizukuState, start: AppView = AppView.Own, startChosen: Set<String>? = null,
    busy: Boolean = false, onBatch: (Batch, List<PhoneApp>) -> Unit = { _, _ -> }, onCaches: () -> Unit = {}, onOpen: (PhoneApp) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var view by rememberSaveable { mutableStateOf(start) }
    // The packages chosen for a batch; null while a tap opens an app's page.
    var chosen by rememberSaveable { mutableStateOf(startChosen) }
    var asking by remember { mutableStateOf<Batch?>(null) }
    val shown = remember(all, search, view) {
        val text = search.trim()
        all.orEmpty().filter {
            if (text.isEmpty()) view.has(it) else it.label.contains(text, ignoreCase = true) || it.name.contains(text, ignoreCase = true)
        }
    }
    val picked = all.orEmpty().filter { it.name in chosen.orEmpty() }
    val finish = { batch: Batch ->
        chosen = null
        onBatch(batch, picked.filter(batch.fits))
    }
    val ready = state == ShizukuState.Ready && !busy
    BackHandler(chosen != null) { chosen = null }
    PreferenceScreen(
        title = {
            val title = if (chosen == null) stringResource(R.string.appman_name) else pluralStringResource(R.plurals.appman_selected, picked.size, picked.size)
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        topBarActions = {
            MoreMenu { close ->
                if (chosen == null) {
                    MenuItem(stringResource(R.string.appman_select), R.drawable.check_circle_24px, enabled = ready) {
                        close()
                        chosen = emptySet()
                    }
                    MenuItem(stringResource(R.string.appman_caches), R.drawable.storage_24px, enabled = ready) {
                        close()
                        onCaches()
                    }
                } else for (batch in Batch.entries) MenuItem(stringResource(batch.label), batch.icon, enabled = ready && picked.any(batch.fits)) {
                    close()
                    if (batch.question != null) asking = batch else finish(batch)
                }
            }
        },
        onBack = if (chosen != null) ({ chosen = null }) else null,
        helpUrl = if (chosen == null) HELP else null,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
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
        if (all == null || busy) item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 10.dp)) }
        if (all != null && shown.isEmpty()) item(key = "none") {
            val (icon, text) = when {
                search.isNotBlank() -> R.drawable.search_24px to R.string.appman_empty
                view == AppView.Off -> R.drawable.ac_unit_24px to R.string.appman_off_empty
                else -> R.drawable.apps_24px to R.string.appman_none
            }
            LargeMessage(
                Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 96.dp), icon, stringResource(text), MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(shown, key = { _, app -> app.name }) { index, app ->
            val now = chosen
            val isChosen = now != null && app.name in now
            val toggle = { chosen = if (isChosen) now.orEmpty() - app.name else now.orEmpty() + app.name }
            // Nothing in the menu is for the others.
            val fits = Batch.entries.any { it.fits(app) }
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
                    enabled = now == null || fits,
                    onClick = { if (now == null) onOpen(app) else toggle() },
                    onLongClick = if (ready && fits) toggle else null,
                    controls = if (now == null) null else ({ Checkbox(isChosen, onCheckedChange = null, enabled = fits) }),
                    containerColor = if (isChosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceBright,
                )
            }
        }
    }
    asking?.let { batch -> BatchDialog(batch, picked, { asking = null }) { finish(batch) } }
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
