package de.mm20.launcher2.ui.settings.shizuku

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ktx.isAtLeastApiLevel
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.notifications.NotificationService
import de.mm20.launcher2.permissions.PermissionsManager
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.Banner
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.appmanager.AppManagerRoute
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import local.escale.shizuku.IHelper
import local.escale.shizuku.ShizukuAccess
import local.escale.shizuku.ShizukuState
import org.koin.compose.koinInject

@Serializable
data object ShizukuSettingsRoute : NavKey

private const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/shizuku.md"
private const val WEBSITE = "https://shizuku.rikka.app/"

/** Something Escale can be allowed to do, and how the helper allows it. */
private class Right(@StringRes val label: Int, val icon: Int, val has: (Context) -> Boolean, val give: IHelper.(Context) -> String?)

@Composable
fun ShizukuSettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backStack = LocalBackStack.current
    val shizuku: ShizukuAccess = koinInject()
    val permissions: PermissionsManager = koinInject()
    val state by shizuku.state.collectAsStateWithLifecycle()
    val running by shizuku.running.collectAsStateWithLifecycle()
    val all = remember { rights(context) }
    var missing by remember { mutableStateOf(all.filterNot { it.has(context) }) }
    val update = {
        permissions.onResume()
        missing = all.filterNot { it.has(context) }
    }
    LifecycleResumeEffect(Unit) {
        shizuku.refresh()
        update()
        onPauseOrDispose { }
    }
    val run: (IHelper.() -> String?) -> Unit = { action ->
        scope.launch {
            shizuku.use(action)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            update()
        }
    }

    PreferenceScreen(title = stringResource(R.string.shizuku_name), helpUrl = HELP) {
        if (state != ShizukuState.Ready) item { ShizukuBanner(state) }
        // The banner opens it while it does not run
        if (running != null) item { PreferenceCategory { OpenShizuku() } }
        item {
            PreferenceCategory(title = stringResource(R.string.shizuku_permissions)) {
                if (missing.size > 1) Preference(
                    title = stringResource(R.string.shizuku_allow_all),
                    summary = stringResource(R.string.shizuku_allow_all_summary),
                    icon = R.drawable.security_24px,
                    enabled = state == ShizukuState.Ready,
                    onClick = {
                        val now = missing
                        run { now.mapNotNull { it.give(this, context) }.firstOrNull() }
                    },
                )
                for (right in all) {
                    val has = right !in missing
                    Preference(
                        title = stringResource(right.label),
                        icon = right.icon,
                        summary = stringResource(if (has) R.string.shizuku_allowed else R.string.shizuku_tap_to_allow),
                        enabled = has || state == ShizukuState.Ready,
                        onClick = { if (!has) run { right.give(this, context) } },
                        controls = if (has) {
                            { Icon(painterResource(R.drawable.check_24px), null, tint = MaterialTheme.colorScheme.primary) }
                        } else null,
                    )
                }
            }
        }
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.appman_name),
                    summary = stringResource(R.string.appman_summary),
                    icon = R.drawable.apps_24px,
                    onClick = { backStack.add(AppManagerRoute) },
                )
            }
        }
    }
}

/** Leads to Shizuku's own pages and says how it runs. */
@Composable
internal fun OpenShizuku() {
    val context = LocalContext.current
    val shizuku: ShizukuAccess = koinInject()
    val running by shizuku.running.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        shizuku.refresh()
        onPauseOrDispose { }
    }
    Preference(
        icon = R.drawable.security_24px,
        title = stringResource(R.string.shizuku_name),
        summary = running.let {
            when {
                it == null -> stringResource(R.string.shizuku_stopped)
                it.root -> stringResource(R.string.shizuku_running_root, it.version)
                else -> stringResource(R.string.shizuku_running_adb, it.version)
            }
        },
        onClick = { shizuku.settings()?.let { context.tryStartActivity(it) } },
    )
}

/** Says why Shizuku cannot be used, with the step that changes it. [more] is what that means for the page. */
@Composable
internal fun ShizukuBanner(state: ShizukuState, more: String? = null) {
    val context = LocalContext.current
    val shizuku: ShizukuAccess = koinInject()
    val text = stringResource(
        when (state) {
            ShizukuState.NotInstalled -> R.string.shizuku_not_installed
            ShizukuState.NotRunning -> R.string.shizuku_not_running
            else -> R.string.shizuku_not_allowed
        }
    )
    Banner(
        modifier = Modifier.fillMaxWidth(),
        icon = R.drawable.security_24px,
        text = if (more == null) text else "$text. $more",
        primaryAction = {
            TextButton({
                val manager = shizuku.manager()
                when {
                    manager == null -> context.tryStartActivity(Intent(Intent.ACTION_VIEW, WEBSITE.toUri()))
                    state == ShizukuState.NotAllowed && shizuku.request() -> {}
                    else -> shizuku.settings()?.let { context.tryStartActivity(it) }
                }
            }) {
                Text(
                    stringResource(
                        when (state) {
                            ShizukuState.NotInstalled -> R.string.shizuku_get
                            ShizukuState.NotRunning -> R.string.shizuku_open
                            else -> R.string.shizuku_allow
                        }
                    )
                )
            }
        },
    )
}

private fun rights(context: Context): List<Right> {
    val declared = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
    fun asked(@StringRes label: Int, icon: Int, vararg names: String): Right? {
        val wanted = names.filter { it in declared }
        if (wanted.isEmpty()) return null
        return Right(label, icon,
            has = { c -> wanted.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } },
            give = { wanted.firstNotNullOfOrNull { grant(it) } },
        )
    }

    val listener = ComponentName(context, NotificationService::class.java)
    return listOfNotNull(
        asked(R.string.shizuku_calendar, R.drawable.event_24px, Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
        asked(R.string.shizuku_contacts, R.drawable.person_24px, Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS),
        asked(R.string.shizuku_location, R.drawable.location_on_24px, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION),
        asked(R.string.shizuku_calls, R.drawable.call_24px, Manifest.permission.CALL_PHONE),
        if (isAtLeastApiLevel(33)) asked(R.string.shizuku_notify, R.drawable.notifications_24px, Manifest.permission.POST_NOTIFICATIONS) else null,
        if (isAtLeastApiLevel(37)) asked(R.string.shizuku_network, R.drawable.lan_24px, Manifest.permission.ACCESS_LOCAL_NETWORK) else null,
        if (isAtLeastApiLevel(30)) Right(R.string.shizuku_files, R.drawable.folder_24px,
            has = { Environment.isExternalStorageManager() }, give = { allow("MANAGE_EXTERNAL_STORAGE") }) else null,
        Right(R.string.shizuku_listener, R.drawable.notifications_24px,
            has = { it.lists("enabled_notification_listeners", listener) }, give = { listenToNotifications(listener.flattenToString()) }),
    )
}

private fun Context.lists(setting: String, service: ComponentName) =
    Settings.Secure.getString(contentResolver, setting).orEmpty().split(':').any { ComponentName.unflattenFromString(it) == service }
