package de.mm20.launcher2.ui.settings.openpgp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.MainSwitchPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.openpgp.FindKeyDialog
import de.mm20.launcher2.ui.openpgp.ImportKeys
import de.mm20.launcher2.ui.openpgp.NewKeyDialog
import de.mm20.launcher2.ui.openpgp.grouped
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.openpgp.Key
import local.escale.openpgp.KeySearch
import local.escale.openpgp.OpenPgp
import org.koin.compose.koinInject
import java.io.IOException
import java.text.DateFormat

@Serializable
data object OpenPgpSettingsRoute : NavKey

@Serializable
data class OpenPgpKeyRoute(val fingerprint: String) : NavKey

private const val HELP = "https://git.disroot.org/souzaricardo/escale/src/branch/main/docs/user-guide/integrations/openpgp.md"

@Composable
fun OpenPgpSettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openPgp: OpenPgp = koinInject()
    val keys by openPgp.keyring.keys.collectAsStateWithLifecycle()
    val apps by openPgp.apps.allowed.collectAsStateWithLifecycle()
    var enabled by remember { mutableStateOf(openPgp.enabled) }
    var making by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf<ByteArray?>(null) }
    var refusing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { openPgp.keyring.load() } }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            importing = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() } ?: ByteArray(0)
        }
    }

    PreferenceScreen(title = stringResource(R.string.openpgp_name), helpUrl = HELP) {
        item {
            PreferenceCategory {
                MainSwitchPreference(title = stringResource(R.string.openpgp_use), value = enabled, onValueChanged = {
                    openPgp.enabled = it
                    enabled = it
                })
                Preference(title = stringResource(R.string.openpgp_help), enabled = false)
            }
        }
        item {
            PreferenceCategory(title = stringResource(R.string.openpgp_mine)) {
                for (key in keys) if (key.mine) KeyRow(key)
                Preference(
                    title = stringResource(R.string.openpgp_new), summary = stringResource(R.string.openpgp_new_summary),
                    icon = R.drawable.add_24px, onClick = { making = true },
                )
            }
        }
        if (keys.any { !it.mine && !it.fromMail }) item {
            PreferenceCategory(title = stringResource(R.string.openpgp_others)) { for (key in keys) if (!key.mine && !key.fromMail) KeyRow(key) }
        }
        item {
            PreferenceCategory(title = stringResource(R.string.openpgp_add)) {
                Preference(title = stringResource(R.string.openpgp_import_file), icon = R.drawable.file_open_24px, onClick = { file.launch("*/*") })
                Preference(title = stringResource(R.string.openpgp_import_clipboard), icon = R.drawable.content_copy_24px, onClick = {
                    importing = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context).toString().toByteArray()
                })
                Preference(
                    title = stringResource(R.string.openpgp_find), summary = stringResource(R.string.openpgp_find_summary),
                    icon = R.drawable.search_24px, onClick = { searching = true },
                )
            }
        }
        if (keys.any { it.fromMail }) item {
            PreferenceCategory(title = stringResource(R.string.openpgp_from_mail)) { for (key in keys) if (key.fromMail) KeyRow(key) }
        }
        if (apps.isNotEmpty()) item {
            PreferenceCategory(title = stringResource(R.string.openpgp_apps)) {
                for (app in apps.keys) Preference(title = context.label(app), summary = stringResource(R.string.openpgp_apps_remove), icon = R.drawable.apps_24px, onClick = { refusing = app })
            }
        }
    }
    if (making) NewKeyDialog { making = false }
    if (searching) FindKeyDialog(null, onDismiss = { searching = false }) { searching = false }
    importing?.let { ImportKeys(it) { importing = null } }
    refusing?.let { app ->
        Confirm(context.label(app), stringResource(R.string.openpgp_apps_remove_confirm, context.label(app)), onDismiss = { refusing = null }) { openPgp.apps.refuse(app) }
    }
}

private fun Context.label(app: String) = runCatching { packageManager.getApplicationInfo(app, 0).loadLabel(packageManager).toString() }.getOrDefault(app)

@Composable
private fun KeyRow(key: Key) {
    val backStack = LocalBackStack.current
    Preference(
        title = key.name,
        summary = when (key.state) {
            Key.State.Expired -> stringResource(R.string.openpgp_expired)
            Key.State.Revoked -> stringResource(R.string.openpgp_revoked)
            Key.State.Valid -> key.fingerprint.takeLast(16).grouped()
        },
        icon = if (key.state != Key.State.Valid) R.drawable.warning_24px else if (key.confirmed) R.drawable.verified_20px else R.drawable.key_24px,
        onClick = { backStack.add(OpenPgpKeyRoute(key.fingerprint)) },
    )
}

@Composable
fun OpenPgpKeyScreen(fingerprint: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backStack = LocalBackStack.current
    val openPgp: OpenPgp = koinInject()
    val keys by openPgp.keyring.keys.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { openPgp.keyring.load() } }
    val key = keys.find { it.fingerprint == fingerprint } ?: return
    var deleting by remember { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    fun tell(text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pgp-keys")) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(openPgp.pgp.backup(key)) } } }
                .onSuccess { tell(R.string.openpgp_backup_saved) }
                .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
        }
    }
    val dates = remember { DateFormat.getDateInstance() }

    PreferenceScreen(title = key.name, helpUrl = HELP) {
        item {
            PreferenceCategory {
                for (name in key.userIds) Preference(title = name, icon = R.drawable.person_24px)
                Preference(title = stringResource(R.string.openpgp_fingerprint), summary = key.fingerprint.grouped(), icon = R.drawable.key_24px, onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, key.fingerprint))
                })
                Preference(
                    title = listOfNotNull(
                        stringResource(R.string.openpgp_created, dates.format(key.created)),
                        key.expires?.takeIf { key.state == Key.State.Valid }?.let { stringResource(R.string.openpgp_expires, dates.format(it)) },
                    ).joinToString(", "),
                    summary = when (key.state) {
                        Key.State.Valid -> null
                        Key.State.Expired -> stringResource(R.string.openpgp_expired)
                        Key.State.Revoked -> stringResource(R.string.openpgp_revoked)
                    },
                    icon = R.drawable.event_24px,
                )
                if (!key.mine) SwitchPreference(
                    title = stringResource(R.string.openpgp_confirmed), summary = stringResource(R.string.openpgp_confirmed_summary), icon = R.drawable.verified_20px,
                    value = key.confirmed, onValueChanged = { openPgp.keyring.confirm(key, it) },
                )
            }
        }
        item {
            PreferenceCategory {
                Preference(title = stringResource(R.string.openpgp_share), icon = R.drawable.share_24px, onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, openPgp.pgp.export(key).decodeToString())
                    context.tryStartActivity(Intent.createChooser(send, null))
                })
                Preference(title = stringResource(R.string.openpgp_update), icon = R.drawable.sync_24px, enabled = !updating, onClick = {
                    updating = true
                    scope.launch {
                        try {
                            val found = withContext(Dispatchers.IO) { KeySearch.byId(key.fingerprint).also { openPgp.keyring.add(it) } }
                            tell(if (found.isEmpty()) R.string.openpgp_found_none else R.string.openpgp_updated)
                        } catch (_: IOException) {
                            tell(R.string.openpgp_no_connection)
                        } finally {
                            updating = false
                        }
                    }
                })
                if (key.mine) Preference(
                    title = stringResource(R.string.openpgp_backup), summary = stringResource(R.string.openpgp_backup_summary), icon = R.drawable.save_24px,
                    onClick = { backup.launch("${(key.addresses.firstOrNull() ?: key.fingerprint.takeLast(16))}-secret.asc") },
                )
                Preference(title = stringResource(R.string.openpgp_delete), icon = R.drawable.delete_24px, onClick = { deleting = true })
            }
        }
    }
    if (deleting) Confirm(
        stringResource(R.string.openpgp_delete),
        stringResource(R.string.openpgp_delete_confirm, key.name) + if (key.mine) " " + stringResource(R.string.openpgp_delete_mine, key.name) else "",
        onDismiss = { deleting = false },
    ) {
        backStack.removeLastOrNull()
        openPgp.delete(key)
    }
}
