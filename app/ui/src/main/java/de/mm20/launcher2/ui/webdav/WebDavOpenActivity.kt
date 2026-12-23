// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.webdav

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import android.webkit.MimeTypeMap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideSettings
import de.mm20.launcher2.ui.component.DismissableBottomSheet
import de.mm20.launcher2.ui.overlays.OverlayHost
import de.mm20.launcher2.ui.theme.LauncherTheme
import de.mm20.launcher2.webdav.HttpStatusException
import de.mm20.launcher2.webdav.WebDav
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.io.File
import java.io.IOException

/** Downloads a file of the WebDAV account into the cache, then opens it with another app. */
class WebDavOpenActivity : BaseActivity() {
    private val webDav: WebDav by inject()

    sealed interface State {
        /** [total] is -1 when the server did not say. */
        data class Downloading(val read: Long, val total: Long) : State
        data class Ready(val file: File) : State
        data class Failed(val why: String) : State
    }

    /** Keeps the download going across a rotation. */
    class Holder : ViewModel() {
        val state = MutableStateFlow<State?>(null)
        var job: Job? = null
    }

    private val url by lazy { intent.getStringExtra(WebDav.EXTRA_URL) }
    private val name by lazy {
        intent.getStringExtra(WebDav.EXTRA_NAME)?.takeIf { it.isNotBlank() }
            ?: url?.trimEnd('/')?.substringAfterLast('/') ?: "file"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (url == null) return finish()
        setContent {
            val holder: Holder = viewModel()
            LaunchedEffect(Unit) { if (holder.state.value == null) start(holder) }
            val state by holder.state.collectAsStateWithLifecycle()
            LaunchedEffect(state) { (state as? State.Ready)?.let { open(holder, it.file) } }
            LauncherTheme {
                ProvideSettings {
                    OverlayHost {
                        DismissableBottomSheet(expanded = true, onDismissRequest = { cancel(holder) }) {
                            Column(
                                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Text(name, style = MaterialTheme.typography.titleLarge)
                                when (val now = state) {
                                    is State.Failed -> Text(now.why, color = MaterialTheme.colorScheme.error)
                                    is State.Downloading -> {
                                        Text(stringResource(R.string.webdav_downloading), style = MaterialTheme.typography.bodyMedium)
                                        if (now.total > 0) LinearProgressIndicator(
                                            progress = { (now.read.toFloat() / now.total).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) else LinearProgressIndicator(Modifier.fillMaxWidth())
                                    }
                                    else -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                                TextButton(modifier = Modifier.align(Alignment.End), onClick = { cancel(holder) }) {
                                    Text(stringResource(if (state is State.Failed) android.R.string.ok else android.R.string.cancel))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun start(holder: Holder) {
        val folder = File(cacheDir, DOWNLOADS)
        holder.state.value = State.Downloading(0, -1)
        holder.job = holder.viewModelScope.launch {
            // Old downloads go first, so that the cache does not keep every file ever opened.
            val now = System.currentTimeMillis()
            folder.listFiles()?.filter { now - it.lastModified() > KEEP }?.forEach { it.deleteRecursively() }
            // A folder of its own, so that the file keeps its name and two files of the same name do not meet.
            val target = File(File(folder, Integer.toHexString(url!!.hashCode())), safeName(name))
            target.parentFile?.mkdirs()
            var done = false
            holder.state.value = try {
                webDav.download(url!!, target) { read, total -> holder.state.value = State.Downloading(read, total) }
                target.setLastModified(System.currentTimeMillis())
                done = true
                State.Ready(target)
            } catch (e: HttpStatusException) {
                State.Failed(getString(R.string.webdav_download_failed, "HTTP ${e.status}"))
            } catch (e: IOException) {
                State.Failed(getString(R.string.webdav_download_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                // Also when cancelled: half a file must not be opened later.
                if (!done) target.delete()
            }
        }
    }

    private fun open(holder: Holder, file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val type = intent.getStringExtra(WebDav.EXTRA_TYPE)?.takeIf { it.isNotEmpty() && it != "application/octet-stream" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        view.clipData = ClipData.newRawUri(name, uri)
        try {
            startActivity(view)
            finish()
        } catch (_: ActivityNotFoundException) {
            holder.state.value = State.Failed(getString(R.string.webdav_no_app, name))
        }
    }

    private fun cancel(holder: Holder) {
        holder.job?.cancel()
        finish()
    }

    private fun safeName(name: String) = name.replace(Regex("[/\\\\:*?\"<>|\\u0000-\\u001f]"), "_").take(120).ifBlank { "file" }

    private companion object {
        const val DOWNLOADS = "webdav-open"
        const val KEEP = 24 * 60 * 60 * 1000L
    }
}
