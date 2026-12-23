// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.webdav

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.preferences.search.FileSearchSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.WorkField
import de.mm20.launcher2.ui.component.isLocal
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.webdav.CheckResult
import de.mm20.launcher2.webdav.WebDav
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Serializable
data object WebDavSettingsRoute : NavKey

private const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/webdav.md"

/** The WebDAV folder that file search looks in: its address and login. */
@Composable
fun WebDavSettingsScreen() {
    val context = LocalContext.current
    val webDav: WebDav = koinInject()
    val fileSearch: FileSearchSettings = koinInject()
    val scope = rememberCoroutineScope()
    val loaded by webDav.loaded.collectAsStateWithLifecycle()
    val account by webDav.account.collectAsStateWithLifecycle()
    val showInFiles by webDav.showInFiles.collectAsStateWithLifecycle()

    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    // Not saveable: it would end up in the saved state of the activity.
    var password by remember { mutableStateOf("") }
    var working by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(loaded) {
        val current = webDav.account.value
        if (loaded && current != null && url.isEmpty()) {
            url = current.url
            user = current.user
        }
    }

    fun save() {
        working = true
        message = null
        scope.launch {
            try {
                val result = webDav.checkAndSave(url, user.trim(), password)
                failed = result != CheckResult.Ok
                message = if (failed) result.text(context) else context.getString(R.string.webdav_saved)
                if (!failed) {
                    password = ""
                    fileSearch.setWebDavFiles(true)
                }
            } finally {
                working = false
            }
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { save() }

    PreferenceScreen(title = stringResource(R.string.webdav_name), helpUrl = HELP) {
        if (!loaded) return@PreferenceScreen
        item {
            PreferenceCategory {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        account?.let { stringResource(R.string.webdav_signed_in, it.user, it.url) }
                            ?: stringResource(R.string.webdav_summary),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    WorkField(url, { url = it }, R.string.webdav_url, !working, KeyboardType.Uri, placeholder = R.string.webdav_url_placeholder, hint = R.string.webdav_url_hint)
                    WorkField(user, { user = it }, R.string.webdav_user, !working, KeyboardType.Email)
                    WorkField(password, { password = it }, R.string.webdav_password, !working, KeyboardType.Password, hint = R.string.webdav_password_hint)
                    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                    message?.let {
                        Text(it, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !working && url.isNotBlank() && user.isNotBlank() && password.isNotEmpty(),
                            onClick = {
                                if (Build.VERSION.SDK_INT >= 37 && isLocal(url) && context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED)
                                    ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                                else save()
                            },
                        ) { Text(stringResource(R.string.webdav_check_save)) }
                        if (account != null) OutlinedButton(
                            enabled = !working,
                            onClick = {
                                webDav.signOut()
                                fileSearch.setWebDavFiles(false)
                                url = ""
                                user = ""
                                password = ""
                                failed = false
                                message = null
                            },
                        ) { Text(stringResource(R.string.preference_signout)) }
                    }
                }
            }
        }
        if (account != null) item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.webdav_show_in_files),
                    summary = stringResource(R.string.webdav_show_in_files_summary),
                    icon = R.drawable.folder_24px,
                    value = showInFiles,
                    onValueChanged = { webDav.setShowInFiles(it) },
                )
            }
        }
    }
}

private fun CheckResult.text(context: Context): String = when (this) {
    CheckResult.Ok -> context.getString(R.string.webdav_saved)
    CheckResult.InvalidUrl -> context.getString(R.string.webdav_error_url)
    CheckResult.Unauthorized -> context.getString(R.string.webdav_error_unauthorized)
    CheckResult.NotFound -> context.getString(R.string.webdav_error_not_found)
    CheckResult.NotAFolder -> context.getString(R.string.webdav_error_not_folder)
    CheckResult.NotWebDav -> context.getString(R.string.webdav_error_not_webdav)
    is CheckResult.Tls -> context.getString(R.string.webdav_error_tls, detail.orEmpty())
    is CheckResult.Unreachable -> context.getString(R.string.webdav_error_unreachable, detail.orEmpty())
    is CheckResult.Other -> context.getString(R.string.webdav_error_other, status)
}
