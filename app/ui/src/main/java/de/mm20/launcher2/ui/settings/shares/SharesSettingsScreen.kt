package de.mm20.launcher2.ui.settings.shares

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.WorkDialog
import de.mm20.launcher2.ui.component.WorkField
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.serialization.Serializable
import local.escale.shares.Share
import local.escale.shares.SharesRepository
import local.escale.shares.text
import org.koin.compose.koinInject

@Serializable
data object SharesSettingsRoute : NavKey

@Serializable
data class ShareRoute(val id: String) : NavKey

private const val HELP = "https://git.disroot.org/souzaricardo/escale/src/branch/main/docs/user-guide/integrations/network-shares.md"

@Composable
fun SharesSettingsScreen() {
    val backStack = LocalBackStack.current
    val repository: SharesRepository = koinInject()
    val shares by repository.shares.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }

    PreferenceScreen(title = stringResource(R.string.shares_name), helpUrl = HELP) {
        item {
            PreferenceCategory {
                for (share in shares) Preference(
                    title = share.name, summary = share.address.toString(), icon = R.drawable.lan_24px,
                    onClick = { backStack.add(ShareRoute(share.id)) },
                )
                Preference(
                    title = stringResource(R.string.shares_add), summary = stringResource(R.string.shares_add_summary),
                    icon = R.drawable.add_24px, onClick = { adding = true },
                )
            }
        }
        item { PreferenceCategory { Preference(title = stringResource(R.string.shares_help), enabled = false) } }
    }
    if (adding) ShareDialog(null) { adding = false }
}

@Composable
fun ShareScreen(id: String) {
    val backStack = LocalBackStack.current
    val context = LocalContext.current
    val repository: SharesRepository = koinInject()
    val shares by repository.shares.collectAsStateWithLifecycle()
    val share = shares.find { it.id == id } ?: return
    var changing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var checks by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<String?>(null) }
    val lostPassword = share.user.isNotEmpty() && share.password == null

    LaunchedEffect(checks, share.address, share.user, share.password) {
        result = null
        result = if (lostPassword) context.getString(R.string.shares_no_password)
        else repository.check(id)?.text(context) ?: context.getString(R.string.shares_works)
    }

    PreferenceScreen(title = share.name, helpUrl = HELP) {
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.shares_test), summary = result ?: stringResource(R.string.shares_checking),
                    icon = R.drawable.sync_24px, enabled = result != null, onClick = { checks++ },
                )
                Preference(title = stringResource(R.string.shares_open), icon = R.drawable.folder_24px, onClick = {
                    val root = DocumentsContract.buildRootUri("${context.packageName}.shares", id)
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW).setDataAndType(root, DocumentsContract.Root.MIME_TYPE_ITEM).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        )
                    } catch (_: ActivityNotFoundException) {
                    }
                })
            }
        }
        item {
            PreferenceCategory {
                TextPreference(title = stringResource(R.string.shares_label), value = share.name, onValueChanged = { repository.rename(id, it) })
                Preference(
                    title = stringResource(R.string.shares_login), summary = listOf(share.user, share.address.toString()).filter { it.isNotEmpty() }.joinToString(" · "),
                    icon = R.drawable.lock_24px, onClick = { changing = true },
                )
                SwitchPreference(
                    title = stringResource(R.string.shares_read_only), summary = stringResource(R.string.shares_read_only_summary),
                    value = share.readOnly, onValueChanged = { repository.setReadOnly(id, it) },
                )
                Preference(title = stringResource(R.string.shares_remove), icon = R.drawable.delete_24px, onClick = { removing = true })
            }
        }
    }
    if (changing) ShareDialog(share) { changing = false }
    if (removing) Confirm(stringResource(R.string.shares_remove), stringResource(R.string.shares_remove_confirm, share.name), onDismiss = { removing = false }) {
        backStack.removeLastOrNull()
        repository.remove(id)
    }
}

/** Adds a share, or changes how to reach [share]. */
@Composable
private fun ShareDialog(share: Share?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val repository: SharesRepository = koinInject()
    var address by remember { mutableStateOf(share?.address?.toString().orEmpty()) }
    var user by remember { mutableStateOf(share?.user.orEmpty()) }
    var password by remember { mutableStateOf("") }
    WorkDialog(
        title = stringResource(if (share == null) R.string.shares_add else R.string.shares_login), ready = address.isNotBlank(), address = address, onDismiss = onDismiss,
        work = {
            val problem = if (share == null) repository.add(address, "", user, password) else repository.edit(share.id, address, user, password)
            if (problem == null) onDismiss()
            problem?.text(context)
        },
    ) { enabled ->
        WorkField(address, { address = it }, R.string.shares_address, enabled, KeyboardType.Uri, placeholder = R.string.shares_address_hint)
        WorkField(user, { user = it }, R.string.dav_user, enabled, KeyboardType.Email, hint = R.string.shares_user_hint)
        WorkField(password, { password = it }, R.string.dav_password, enabled, KeyboardType.Password)
    }
}
