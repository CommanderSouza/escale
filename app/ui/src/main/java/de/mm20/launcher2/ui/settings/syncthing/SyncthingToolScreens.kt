// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.text.format.DateUtils
import android.util.Base64
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.navigation3.runtime.NavKey
import com.nutomic.syncthingandroid.model.Device
import com.nutomic.syncthingandroid.model.DiskEvent
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.util.ConfigXml
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.locals.LocalBackStack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.syncthing.Syncthing
import local.escale.syncthing.lastSync
import org.koin.compose.koinInject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.GeneralSecurityException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** The files that changed last. */
@Serializable
data object SyncthingChangesRoute : NavKey

/** What the engine wrote to its log. */
@Serializable
data object SyncthingLogRoute : NavKey

/** Syncthing's own interface. */
@Serializable
data object SyncthingWebRoute : NavKey

// ---------------------------------------------------------------- recent changes

internal data class Change(val name: String, val folder: String, val device: String, val time: Long, val directory: Boolean, val deleted: Boolean, val added: Boolean, val path: String)

/** The newest first, as Syncthing tells them. */
internal fun changes(events: List<DiskEvent>, devices: List<Device>, ownId: String, own: String, paths: Map<String, String>): List<Change> =
    events.filter { it.data.path.isNotEmpty() }.map { event ->
        val data = event.data
        val folder = data.folder.orEmpty().ifEmpty { data.folderID.orEmpty() }
        val inside = data.path.substringBeforeLast('/', "")
        Change(
            name = data.path.substringAfterLast('/'),
            folder = data.label.orEmpty().ifEmpty { folder } + if (inside.isEmpty()) "" else " › " + inside.replace("/", " › "),
            // Syncthing shortens the ID of who changed it.
            device = when {
                data.modifiedBy.isNullOrEmpty() -> ""
                ownId.startsWith(data.modifiedBy) -> own
                else -> devices.firstOrNull { it.deviceID.startsWith(data.modifiedBy) }?.displayName ?: data.modifiedBy
            },
            time = lastSync("", "", event.time.orEmpty()), directory = data.type == "dir",
            deleted = data.action == "deleted", added = data.action == "added", path = paths[folder]?.let { "$it/${data.path}" }.orEmpty(),
        )
    }

@Composable
fun SyncthingChangesScreen() {
    val context = LocalContext.current
    val syncthing: Syncthing = koinInject()
    val own = stringResource(R.string.syncthing_this_device)
    val list by produceState<List<Change>?>(null) {
        while (true) {
            syncthing.use {
                ask<List<DiskEvent>>(5000) { getDiskEvents(200, it) }?.let { events ->
                    changes(events, config.getDevices(api, false), deviceId, own, config.getFolders(api).associate { it.id to it.path })
                }
            }?.let { value = it }
            delay(5000)
        }
    }
    ChangesScreen(list) { change -> if (change.path.isNotEmpty()) openPath(context, change.path) }
}

@Composable
internal fun ChangesScreen(list: List<Change>?, onOpen: (Change) -> Unit) {
    val context = LocalContext.current
    PreferenceScreen(title = stringResource(R.string.syncthing_recent_changes_title), helpUrl = HELP) {
        if (list.isNullOrEmpty()) {
            item { PreferenceCategory { Preference(title = stringResource(if (list == null) R.string.syncthing_changes_loading else R.string.syncthing_no_recent_changes), enabled = false) } }
            return@PreferenceScreen
        }
        for (day in list.groupBy { DateUtils.formatDateTime(context, it.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY) }) item(key = day.key) {
            PreferenceCategory(day.key) {
                for (change in day.value) Preference(
                    title = change.name,
                    summary = listOf(change.folder, listOf(
                        stringResource(if (change.deleted) R.string.syncthing_change_deleted else if (change.added) R.string.syncthing_change_added else R.string.syncthing_change_modified),
                        change.device, DateUtils.formatDateTime(context, change.time, DateUtils.FORMAT_SHOW_TIME),
                    ).filter { it.isNotEmpty() }.joinToString(" · ")).joinToString("\n"),
                    icon = if (change.deleted) R.drawable.delete_24px else if (change.directory) R.drawable.folder_24px else R.drawable.draft_24px,
                    enabled = !change.deleted, onClick = { onOpen(change) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- log

private const val LOG_BYTES = 64 * 1024

/** The end of the log, without a line cut in two. */
internal fun tail(file: File, bytes: Int = LOG_BYTES): List<String> {
    if (!file.exists()) return emptyList()
    return RandomAccessFile(file, "r").use { log ->
        val start = (log.length() - bytes).coerceAtLeast(0)
        val buffer = ByteArray((log.length() - start).toInt())
        log.seek(start)
        log.readFully(buffer)
        String(buffer, Charsets.UTF_8).lines().drop(if (start > 0) 1 else 0).filter { it.isNotBlank() }
    }
}

@Composable
fun SyncthingLogScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var lines by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            val atEnd = lines == null || !list.canScrollForward
            lines = withContext(Dispatchers.IO) { runCatching { tail(Constants.getSyncthingLogFile(context)) }.getOrDefault(emptyList()) }
            if (atEnd && !lines.isNullOrEmpty()) list.scrollToItem(lines!!.size - 1)
            delay(3000)
        }
    }
    PreferenceScreen(
        title = stringResource(R.string.syncthing_log_title), lazyColumnState = list, verticalArrangement = Arrangement.spacedBy(2.dp),
        topBarActions = {
            IconButton(enabled = !lines.isNullOrEmpty(), onClick = {
                scope.launch {
                    val copy = File(context.cacheDir, "syncthing.log")
                    withContext(Dispatchers.IO) { Constants.getSyncthingLogFile(context).copyTo(copy, overwrite = true) }
                    open(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, context.packageName + ".fileprovider", copy)), null))
                }
            }) { Sym(R.drawable.share_24px, stringResource(R.string.menu_share)) }
        },
    ) {
        val shown = lines
        if (shown != null && shown.isEmpty()) item { PreferenceCategory { Preference(title = stringResource(R.string.syncthing_log_empty), enabled = false) } }
        if (shown != null) items(shown.size) { index ->
            Text(
                shown[index], Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceBright, rowShape(index, shown.size)).padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp,
            )
        }
    }
}

// ---------------------------------------------------------------- web GUI

private class Web(val url: String, val user: String, val password: String, val certificate: X509Certificate)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SyncthingWebScreen() {
    val backStack = LocalBackStack.current
    val activity = LocalActivity.current
    val syncthing: Syncthing = koinInject()
    var view by remember { mutableStateOf<WebView?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    val web by produceState<Web?>(null) {
        while (value == null) {
            value = syncthing.use {
                if (api == null) return@use null
                runCatching {
                    val config = ConfigXml(context).apply { loadConfig() }
                    val certificate = Constants.getHttpsCertFile(context).inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
                    Web(config.webGuiUrl.toString(), config.webUIUsername, config.webUIPassword, certificate)
                }.getOrNull()
            }
            delay(1000)
        }
    }
    val leave: () -> Unit = { if (backStack.size <= 1) activity?.finish() else backStack.removeLastOrNull() }
    BackHandler { view?.takeIf { it.canGoBack() }?.goBack() ?: leave() }
    WebScreen(problem, loaded, leave) {
        val target = web
        if (target != null) AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = Client(target, context, onLoaded = { loaded = true }) { problem = it }
                    val credentials = Base64.encodeToString("${target.user}:${target.password}".toByteArray(), Base64.NO_WRAP)
                    loadUrl(target.url, mapOf("Authorization" to "Basic $credentials"))
                    view = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = {
                view = null
                it.destroy()
            },
        )
    }
}

@Composable
internal fun WebScreen(problem: String?, loaded: Boolean, onLeave: () -> Unit, page: @Composable () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.syncthing_web_gui_title)) },
                navigationIcon = { IconButton(onClick = onLeave) { Sym(R.drawable.arrow_back_24px, stringResource(R.string.syncthing_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.Center) {
            if (problem == null) page()
            if (problem != null) Text(
                stringResource(R.string.syncthing_web_failed, problem), Modifier.padding(32.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            ) else if (!loaded) LoadingIndicator()
        }
    }
}

/** Shows only the web GUI of this phone's own engine, known by its certificate. */
private class Client(private val web: Web, private val context: Context, private val onLoaded: () -> Unit, private val onProblem: (String) -> Unit) : WebViewClient() {
    private val host = Uri.parse(web.url).host

    @SuppressLint("WebViewClientOnReceivedSslError") // goes on only with the engine's own certificate
    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        try {
            val shown = x509(error.certificate) ?: throw GeneralSecurityException("No certificate")
            shown.verify(web.certificate.publicKey)
            handler.proceed()
        } catch (e: GeneralSecurityException) {
            handler.cancel()
            onProblem(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun x509(certificate: SslCertificate): X509Certificate? {
        val bytes = SslCertificate.saveState(certificate)?.getByteArray("x509-certificate") ?: return null
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as? X509Certificate
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (request.url.host == host) return false
        open(context, Intent(Intent.ACTION_VIEW, request.url))
        return true
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) onProblem("${error.description} (${error.errorCode})")
    }

    override fun onPageFinished(view: WebView, url: String) = onLoaded()

    /** Without this a crash of the web page would take the launcher with it. */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onProblem("renderer")
        return true
    }
}
