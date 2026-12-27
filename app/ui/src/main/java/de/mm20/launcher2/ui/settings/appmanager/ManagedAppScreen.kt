// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.appmanager

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.network.AppIcon
import de.mm20.launcher2.ui.settings.network.AppRuleDialog
import de.mm20.launcher2.ui.settings.network.NetworkRoute
import de.mm20.launcher2.ui.settings.network.ruleName
import de.mm20.launcher2.ui.settings.network.with
import de.mm20.launcher2.ui.settings.shizuku.ShizukuBanner
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import de.mm20.launcher2.ui.settings.syncthing.open
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import local.escale.network.AppRule
import local.escale.network.Network
import local.escale.shizuku.AppPermission
import local.escale.shizuku.Background
import local.escale.shizuku.Keep
import local.escale.shizuku.PhoneApp
import local.escale.shizuku.PhoneApps
import local.escale.shizuku.Risk
import local.escale.shizuku.ShizukuAccess
import local.escale.shizuku.ShizukuState
import org.koin.compose.koinInject

/** One app in the app manager, by its package. */
@Serializable
data class ManagedAppRoute(val name: String) : NavKey

/** What the page can do with its app. */
internal sealed interface Deed {
    data class Freeze(val frozen: Boolean) : Deed
    data object Uninstall : Deed
    data object Restore : Deed
    data class Hold(val use: Background) : Deed
    data object Stop : Deed
    data class Reach(val rule: AppRule?) : Deed
    data object Clear : Deed
    data object Permissions : Deed
    data object NetworkProtection : Deed
    data object AndroidPage : Deed
}

@Composable
fun ManagedAppScreen(name: String) {
    val context = LocalContext.current
    val backStack = LocalBackStack.current
    val scope = rememberCoroutineScope()
    val apps: PhoneApps = koinInject()
    val shizuku: ShizukuAccess = koinInject()
    val network: Network = koinInject()
    val state by shizuku.state.collectAsStateWithLifecycle()
    val config by network.config.collectAsStateWithLifecycle()
    val protects by network.enabled.collectAsStateWithLifecycle()
    var app by remember { mutableStateOf<PhoneApp?>(null) }
    var permissions by remember { mutableStateOf(emptyList<AppPermission>()) }
    var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        shizuku.refresh()
        network.look()
        tick++
        onPauseOrDispose {}
    }
    OnAppsChanged { if (!busy) tick++ }
    LaunchedEffect(tick) {
        permissions = apps.permissions(name)
        app = apps.one(name)
        // Uninstalled in Android's dialog, or meanwhile
        if (app == null && backStack.lastOrNull() == ManagedAppRoute(name)) backStack.removeLastOrNull()
    }
    val exempted by produceState(emptySet<String>(), state) { value = apps.exempted() }

    // [done] says what happened where the page does not show it.
    fun change(@StringRes done: Int? = null, action: suspend () -> String?) {
        scope.launch {
            busy = true
            val text = action() ?: done?.let { context.getString(it, app?.label ?: name) }
            if (text != null) Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            busy = false
            tick++
        }
    }
    val now = app ?: return PreferenceScreen(title = { Text("") }) { item { LinearProgressIndicator(Modifier.fillMaxWidth()) } }
    ManagedApp(now, config.apps[name], protects, state, permissions, exempted = name in exempted, busy = busy) { deed ->
        val page = Uri.fromParts("package", name, null)
        when (deed) {
            is Deed.Freeze -> change { apps.freeze(name, deed.frozen) }
            Deed.Uninstall -> if (now.system) change { apps.remove(name) } else open(context, Intent(Intent.ACTION_DELETE, page))
            Deed.Restore -> change { apps.restore(name) }
            is Deed.Hold -> change { apps.background(name, deed.use) }
            Deed.Stop -> change(R.string.appman_stopped) { apps.stop(name) }
            Deed.Clear -> change(R.string.appman_cleared) { apps.clear(name) }
            is Deed.Reach -> network.change { it.copy(apps = it.apps.with(name, deed.rule)) }
            Deed.Permissions -> backStack.add(AppPermissionsRoute(name))
            Deed.NetworkProtection -> backStack.add(NetworkRoute)
            Deed.AndroidPage -> open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, page))
        }
    }
}

/** A question the page asks before it goes on. */
private enum class Question { Freeze, Uninstall, Clear, Background, Network }

@Composable
internal fun ManagedApp(
    app: PhoneApp, rule: AppRule?, protects: Boolean, state: ShizukuState, permissions: List<AppPermission> = emptyList(),
    exempted: Boolean = false, busy: Boolean = false, onDeed: (Deed) -> Unit,
) {
    var question by remember { mutableStateOf<Question?>(null) }
    val ready = state == ShizukuState.Ready && !busy
    PreferenceScreen(title = app.label, helpUrl = HELP) {
        if (state != ShizukuState.Ready) item { ShizukuBanner(state, stringResource(R.string.appman_without_shizuku)) }
        item {
            PreferenceCategory {
                Preference(
                    title = { Text(app.label) },
                    summary = { Text(listOfNotNull(app.name, app.version.ifEmpty { null }, if (app.system) stringResource(R.string.appman_from_phone) else null).joinToString("\n")) },
                    icon = { AppIcon(app.name) },
                )
            }
        }
        if (!app.installed) item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.appman_restore), summary = stringResource(R.string.appman_restore_summary), icon = R.drawable.restore_24px,
                    enabled = ready, onClick = { onDeed(Deed.Restore) },
                )
            }
        }
        val kept = app.keep?.let(::reason)
        if (kept != null) item { Explanation(stringResource(kept)) }
        if (app.installed) {
            item {
                PreferenceCategory {
                    if (app.keep == null || app.mayUnfreeze) SwitchPreference(
                        title = stringResource(R.string.appman_freeze), summary = stringResource(R.string.appman_freeze_summary), icon = R.drawable.ac_unit_24px,
                        enabled = ready, value = app.frozen, onValueChanged = { if (it && app.system) question = Question.Freeze else onDeed(Deed.Freeze(it)) },
                    )
                    // Android asks by itself for an app of the user, and knows best what may go.
                    if (!app.system || app.keep == null) Preference(
                        title = stringResource(R.string.appman_uninstall), icon = R.drawable.delete_24px,
                        summary = stringResource(if (app.system) R.string.appman_uninstall_system_summary else R.string.appman_uninstall_summary),
                        enabled = if (app.system) ready else !busy, onClick = { if (app.system) question = Question.Uninstall else onDeed(Deed.Uninstall) },
                    )
                    if (app.isOpen && !app.frozen) Preference(
                        title = stringResource(R.string.appman_background), icon = R.drawable.battery_full_24px,
                        summary = stringResource(if (exempted) R.string.appman_background_kept else app.background.label),
                        enabled = ready && !exempted, onClick = { question = Question.Background },
                    )
                    if (app.isOpen && !app.frozen) Preference(
                        title = stringResource(R.string.appman_stop), summary = stringResource(R.string.appman_stop_summary), icon = R.drawable.close_24px,
                        enabled = ready, onClick = { onDeed(Deed.Stop) },
                    )
                }
            }
            if (permissions.isNotEmpty() || app.isOpen) item {
                PreferenceCategory {
                    if (permissions.isNotEmpty()) Preference(
                        title = stringResource(R.string.appman_permissions), icon = R.drawable.lock_24px,
                        summary = permissions.filter { it.granted }.joinToString { it.label }.ifEmpty { stringResource(R.string.appman_permissions_none) },
                        onClick = { onDeed(Deed.Permissions) },
                    )
                    if (app.isOpen) Preference(
                        title = stringResource(R.string.appman_clear), icon = R.drawable.delete_forever_24px, summary = stringResource(R.string.appman_clear_summary),
                        enabled = ready, onClick = { question = Question.Clear },
                    )
                }
            }
            if (app.usesNetwork) item {
                PreferenceCategory {
                    Preference(
                        title = stringResource(R.string.appman_network), icon = R.drawable.public_24px, summary = stringResource(ruleName(rule)),
                        onClick = { question = Question.Network },
                    )
                    if (rule != null && !protects) Preference(
                        title = stringResource(R.string.appman_network_off), icon = R.drawable.warning_24px, summary = stringResource(R.string.appman_network_off_summary),
                        onClick = { onDeed(Deed.NetworkProtection) },
                    )
                }
            }
            item {
                PreferenceCategory {
                    Preference(
                        title = stringResource(R.string.appman_android_page), icon = R.drawable.open_in_new_24px, summary = stringResource(R.string.appman_android_page_summary),
                        onClick = { onDeed(Deed.AndroidPage) },
                    )
                }
            }
        }
    }
    val close = { question = null }
    when (question) {
        null -> {}
        Question.Freeze -> Ask(R.string.appman_freeze_ask, R.string.appman_freeze_ask_text, R.string.appman_freeze, app, close) { onDeed(Deed.Freeze(true)) }
        Question.Uninstall -> Ask(R.string.appman_uninstall_ask, R.string.appman_uninstall_ask_text, R.string.appman_uninstall, app, close) { onDeed(Deed.Uninstall) }
        Question.Clear -> Ask(R.string.appman_clear_ask, R.string.appman_clear_ask_text, R.string.appman_clear, app.copy(risk = null), close) { onDeed(Deed.Clear) }
        Question.Background -> BackgroundDialog(app.label, app.background, close) { onDeed(Deed.Hold(it)) }
        Question.Network -> AppRuleDialog(app.label, rule, close) { onDeed(Deed.Reach(it)) }
    }
}

/** Asks before something is done that a tap cannot take back, or that others may notice. */
@Composable
internal fun Ask(@StringRes title: Int, @StringRes text: Int, @StringRes yes: Int, app: PhoneApp, onDismiss: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(title, app.label)) },
    text = {
        Text(listOfNotNull(app.risk?.text, text).map { stringResource(it) }.joinToString("\n\n"))
    },
    confirmButton = { TextButton(onClick = { onDismiss(); onYes() }) { Text(stringResource(yes)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
)

@get:StringRes
internal val Risk.text
    get() = when (this) {
        Risk.Hardware -> R.string.appman_risk_hardware
        Risk.Emergency -> R.string.appman_risk_emergency
    }

private val Background.label
    get() = when (this) {
        Background.Normal -> R.string.appman_background_normal
        Background.Unrestricted -> R.string.appman_background_unrestricted
        Background.Never -> R.string.appman_background_never
    }

private val Background.summary
    get() = when (this) {
        Background.Normal -> R.string.appman_background_normal_summary
        Background.Unrestricted -> R.string.appman_background_unrestricted_summary
        Background.Never -> R.string.appman_background_never_summary
    }

/** Picks what an app may do in the background; a tap is the choice. */
@Composable
internal fun BackgroundDialog(label: String, now: Background?, onDismiss: () -> Unit, onChoose: (Background) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(label) },
    text = {
        Column {
            for (use in Background.entries) ListItem(
                headlineContent = { Text(stringResource(use.label)) }, supportingContent = { Text(stringResource(use.summary)) },
                leadingContent = { RadioButton(selected = use == now, onClick = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clip(MaterialTheme.shapes.small).clickable {
                    onChoose(use)
                    onDismiss()
                },
            )
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
)

@StringRes
private fun reason(keep: Keep): Int? = when (keep) {
    Keep.Escale -> null
    Keep.Shizuku -> R.string.appman_keep_shizuku
    Keep.Android -> R.string.appman_keep_android
    Keep.Keyboard -> R.string.appman_keep_keyboard
    Keep.Admin -> R.string.appman_keep_admin
    Keep.Home -> R.string.appman_keep_home
    Keep.Phone -> R.string.appman_keep_phone
    Keep.Elsewhere -> R.string.appman_keep_elsewhere
}
