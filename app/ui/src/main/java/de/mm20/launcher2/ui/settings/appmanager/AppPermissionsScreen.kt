// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.appmanager

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.settings.shizuku.ShizukuBanner
import de.mm20.launcher2.ui.settings.syncthing.Explanation
import de.mm20.launcher2.ui.settings.syncthing.Sym
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.shizuku.AppPermission
import local.escale.shizuku.PhoneApps
import local.escale.shizuku.ShizukuAccess
import local.escale.shizuku.ShizukuState
import org.koin.compose.koinInject

/** What an app in the app manager may see and do, by its package. */
@Serializable
data class AppPermissionsRoute(val name: String) : NavKey

@Composable
fun AppPermissionsScreen(name: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val apps: PhoneApps = koinInject()
    val shizuku: ShizukuAccess = koinInject()
    val state by shizuku.state.collectAsStateWithLifecycle()
    var all by remember { mutableStateOf<List<AppPermission>?>(null) }
    var open by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        shizuku.refresh()
        tick++
        onPauseOrDispose {}
    }
    LaunchedEffect(tick) {
        open = apps.one(name)?.isOpen == true
        all = apps.permissions(name)
    }
    Permissions(all, state, enabled = open && !busy) { permission, granted ->
        scope.launch {
            busy = true
            apps.permit(name, permission, granted)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            busy = false
            tick++
        }
    }
}

/** [enabled] is false for a part of Android, whose permissions can only be looked at. */
@Composable
internal fun Permissions(all: List<AppPermission>?, state: ShizukuState, enabled: Boolean, onChange: (AppPermission, Boolean) -> Unit) =
    PreferenceScreen(title = stringResource(R.string.appman_permissions), helpUrl = HELP) {
        if (state != ShizukuState.Ready) item { ShizukuBanner(state) }
        when {
            all == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            all.isEmpty() -> item { Explanation(stringResource(R.string.appman_permissions_empty)) }
            else -> {
                item { Explanation(stringResource(R.string.appman_permissions_help)) }
                item {
                    PreferenceCategory {
                        for (permission in all) {
                            val may = enabled && state == ShizukuState.Ready
                            Preference(
                                title = permission.label, summary = if (permission.always) stringResource(R.string.appman_permission_always) else null,
                                icon = { GroupIcon(permission.group) }, enabled = may, onClick = { onChange(permission, !permission.granted) },
                                controls = {
                                    Switch(permission.granted, onCheckedChange = { onChange(permission, it) }, enabled = may, thumbContent = {
                                        Sym(if (permission.granted) R.drawable.check_20px else R.drawable.close_20px, modifier = Modifier.size(SwitchDefaults.IconSize))
                                    })
                                },
                            )
                        }
                    }
                }
            }
        }
    }

/** Android's own symbol for a group of permissions. */
@Composable
private fun GroupIcon(group: String) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, group) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.run { getPermissionGroupInfo(group, 0).loadUnbadgedIcon(this) }.toBitmap(72, 72).asImageBitmap() }.getOrNull()
        }
    }
    icon?.let { Icon(it, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary) } ?: Sym(R.drawable.lock_24px, tint = MaterialTheme.colorScheme.primary)
}
