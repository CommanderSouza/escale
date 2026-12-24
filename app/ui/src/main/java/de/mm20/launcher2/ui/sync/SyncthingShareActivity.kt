// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.sync

import android.content.Context
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nutomic.syncthingandroid.service.Constants
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideSettings
import de.mm20.launcher2.ui.component.DismissableBottomSheet
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.overlays.OverlayHost
import de.mm20.launcher2.ui.settings.syncthing.LocalFolderDialog
import de.mm20.launcher2.ui.theme.LauncherTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.localsend.Shared
import local.escale.syncthing.Syncthing
import org.koin.android.ext.android.inject
import java.io.File
import java.io.IOException

private const val PREF_LAST_FOLDER = "share_last_folder"

/** "Save to Syncthing": files shared from another app are copied into a synced folder. */
class SyncthingShareActivity : BaseActivity() {
    private val syncthing: Syncthing by inject()

    class Target(val id: String, val name: String, val path: String, val inside: String)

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
                    val shared = Shared.from(this@SyncthingShareActivity, intent)
                    holder.shared.value = shared
                    if (shared == null) runOnUiThread {
                        Toast.makeText(this@SyncthingShareActivity, R.string.localsend_nothing_shared, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            }
            val shared by holder.shared.collectAsStateWithLifecycle()
            var chosen by remember { mutableStateOf<String?>(null) }
            val targets by produceState<List<Target>?>(null) {
                value = syncthing.use {
                    val last = preferences.getString(PREF_LAST_FOLDER, null)
                    runCatching { config.getFolders(api) }.getOrDefault(emptyList())
                        .filter { it.type != Constants.FOLDER_TYPE_RECEIVE_ENCRYPTED && !it.path.isNullOrEmpty() }
                        .map { Target(it.id, it.toString(), it.path, preferences.getString(Constants.PREF_FOLDER_SAVED_SUBDIRECTORY + it.id, "").orEmpty().trim('/')) }
                        .also { all -> chosen = (all.firstOrNull { it.id == last } ?: all.firstOrNull())?.id }
                }
            }
            LauncherTheme {
                ProvideSettings {
                    OverlayHost {
                        DismissableBottomSheet(expanded = true, onDismissRequest = { finish() }) {
                            SaveSheet(shared, targets, chosen, { chosen = it }, { finish() }) { target, directory, names ->
                                val ready = holder.shared.value ?: return@SaveSheet
                                holder.shared.value = null // the copying closes the files now
                                save(target, directory, ready, names)
                                finish()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun save(target: Target, directory: File, shared: Shared, names: List<String>) {
        val app = applicationContext
        scope.launch {
            syncthing.use {
                preferences.edit().putString(PREF_LAST_FOLDER, target.id)
                    .putString(Constants.PREF_FOLDER_SAVED_SUBDIRECTORY + target.id, directory.path.removePrefix(target.path).trim('/')).apply()
            }
            val copied = try {
                shared.items.zip(names).count { (item, name) -> copyInto(directory, name, item.open) }
            } finally {
                shared.close()
            }
            syncthing.use { rescan(target.id) }
            withContext(Dispatchers.Main) { tell(app, copied, names.size, target.name) }
        }
    }

    private companion object {
        /** Outlives the sheet, which closes at once. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun tell(context: Context, copied: Int, of: Int, folder: String) {
            val text = if (copied == of) context.resources.getQuantityString(R.plurals.syncthing_saved, copied, copied, folder)
            else context.getString(R.string.syncthing_saved_some, copied, of, folder)
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }
}

/** Copies under a name that is still free, first to a name Syncthing does not sync. False when it fails. */
internal fun copyInto(directory: File, name: String, open: () -> java.io.InputStream): Boolean {
    val clean = name.replace('/', '-').trim().trimStart('.').ifEmpty { "file" }
    val part = File(directory, ".syncthing.$clean.tmp")
    return try {
        directory.mkdirs()
        open().use { from -> part.outputStream().use { from.copyTo(it) } }
        val dot = clean.lastIndexOf('.').takeIf { it > 0 } ?: clean.length
        val target = generateSequence(0) { it + 1 }.map { File(directory, if (it == 0) clean else clean.take(dot) + " ($it)" + clean.drop(dot)) }.first { !it.exists() }
        part.renameTo(target)
    } catch (e: IOException) {
        Log.w("SyncthingShare", "Could not save $clean", e)
        false
    } finally {
        part.delete()
    }
}

@Composable
private fun SaveSheet(
    shared: Shared?, targets: List<SyncthingShareActivity.Target>?, chosen: String?, onChoose: (String) -> Unit, onCancel: () -> Unit,
    onSave: (SyncthingShareActivity.Target, File, List<String>) -> Unit,
) {
    var name by remember(shared) { mutableStateOf(shared?.items?.singleOrNull()?.name.orEmpty()) }
    var picked by remember(chosen) { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val target = targets?.firstOrNull { it.id == chosen }
    val directory = target?.let { File(picked ?: listOf(it.path, it.inside).filter(String::isNotEmpty).joinToString("/")) }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.syncthing_share_name), style = MaterialTheme.typography.titleLarge)
        val items = shared?.items
        if (items == null || targets == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        if (target == null || directory == null) {
            Text(stringResource(R.string.syncthing_no_folders_yet), color = MaterialTheme.colorScheme.error)
            return@Column
        }
        if (items.size == 1) OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.syncthing_file_name)) }, singleLine = true)
        else Text(items.take(3).joinToString { it.name } + if (items.size > 3) "… (${items.size})" else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PreferenceCategory {
            ListPreference(
                title = stringResource(R.string.syncthing_folder), icon = R.drawable.sync_24px,
                items = targets.map { it.name to it.id }, value = target.id, onValueChanged = onChoose,
            )
            Preference(
                title = stringResource(R.string.syncthing_subfolder), icon = R.drawable.folder_24px,
                summary = directory.path.removePrefix(target.path).trim('/').ifEmpty { "/" }, onClick = { picking = true },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            OutlinedButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
            Button(enabled = items.size > 1 || name.isNotBlank(), onClick = { onSave(target, directory, if (items.size == 1) listOf(name) else items.map { it.name }) }) {
                Text(stringResource(R.string.save))
            }
        }
    }
    if (picking && target != null && directory != null) LocalFolderDialog(directory.path, root = target.path, onPick = {
        picked = it
        picking = false
    }) { picking = false }
}
