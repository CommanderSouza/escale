// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.sync

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideSettings
import de.mm20.launcher2.ui.component.DismissableBottomSheet
import de.mm20.launcher2.ui.overlays.OverlayHost
import de.mm20.launcher2.ui.settings.sync.RemoteFolderDialog
import de.mm20.launcher2.ui.theme.LauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import local.escale.localsend.Shared
import local.escale.sync.CloudUpload
import local.escale.sync.FolderSync
import local.escale.sync.FolderSyncScreens
import local.escale.sync.UploadItem
import org.koin.android.ext.android.inject

/** "Upload to cloud": files shared from another app go to a folder of the WebDAV account. */
class CloudShareActivity : BaseActivity() {
    private val upload: CloudUpload by inject()
    private val folderSync: FolderSync by inject()

    /** Holds the opened files across a rotation; whatever was not handed on is closed with it. */
    class Holder : ViewModel() {
        val shared = MutableStateFlow<Shared?>(null)
        var started = false
        override fun onCleared() { shared.value?.close() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val holder: Holder = viewModel()
            LaunchedEffect(Unit) {
                if (holder.started) return@LaunchedEffect
                holder.started = true
                lifecycleScope.launch(Dispatchers.IO) {
                    // Shared files may be read only while this activity lives: they are opened now.
                    val shared = Shared.from(this@CloudShareActivity, intent)
                    holder.shared.value = shared
                    if (shared == null) runOnUiThread {
                        Toast.makeText(this@CloudShareActivity, R.string.localsend_nothing_shared, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            }
            val shared by holder.shared.collectAsStateWithLifecycle()
            val config by folderSync.config.collectAsStateWithLifecycle()
            val account by folderSync.account.collectAsStateWithLifecycle()
            var folder by remember { mutableStateOf<String?>(null) }
            var choosing by remember { mutableStateOf(false) }
            val target = folder ?: config.uploadFolder
            LauncherTheme {
                ProvideSettings {
                    OverlayHost {
                        DismissableBottomSheet(expanded = true, onDismissRequest = { finish() }) {
                            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.upload_name), style = MaterialTheme.typography.titleLarge)
                                val items = shared?.items
                                if (items == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else Text(
                                    pluralStringResource(R.plurals.upload_count, items.size, items.size, items.take(3).joinToString { it.name } + if (items.size > 3) "…" else ""),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (account == null) {
                                    Text(stringResource(R.string.sync_account_missing), color = MaterialTheme.colorScheme.error)
                                    Button(onClick = { startActivity(FolderSyncScreens.intent(this@CloudShareActivity)); finish() }) {
                                        Text(stringResource(R.string.settings))
                                    }
                                    return@Column
                                }
                                ListItem(
                                    headlineContent = { Text("/$target") },
                                    overlineContent = { Text(stringResource(R.string.upload_to)) },
                                    leadingContent = { Icon(painterResource(R.drawable.cloud_24px), null, tint = MaterialTheme.colorScheme.primary) },
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                                    OutlinedButton(onClick = { choosing = true }) { Text(stringResource(R.string.upload_change_folder)) }
                                    Button(enabled = items != null, onClick = {
                                        val ready = holder.shared.value ?: return@Button
                                        holder.shared.value = null // the upload closes the files now
                                        upload.upload(target, ready.items.map { UploadItem(it.name, it.size, it.open) }) { ready.close() }
                                        finish()
                                    }) { Text(stringResource(R.string.upload_start)) }
                                }
                            }
                        }
                    }
                }
                if (choosing) RemoteFolderDialog(target, onPick = { folder = it; choosing = false }) { choosing = false }
            }
        }
    }
}
