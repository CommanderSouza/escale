package local.escale.integrations

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds Escale's companion apps and asks them things, through the provider each one has for Escale
 * (docs/integrations.md). An app counts only when it is signed with its own key: the debug launcher
 * talks to debug builds signed like itself instead.
 */
class Companions(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(4))
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** Emits at once, and again when an app comes, goes or is updated. */
    private val packages: Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        trySend(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }.conflate()

    /** The apps that are here and genuine, kept current as apps come and go. */
    val installed: Flow<Set<CompanionApp>> = packages.map { CompanionApp.entries.filter(::isInstalled).toSet() }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)
        .shareIn(scope, SharingStarted.WhileSubscribed(5000), 1)

    /** Whether Calendar is here, and new enough to keep tasks. */
    val hasTasks: Flow<Boolean> = packages.map { tasks() != null }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /**
     * Calendar's tasks: a content provider that answers only Escale (docs/integrations.md). Null when Calendar is not
     * here, or too old.
     */
    fun tasks(): Uri? {
        if (!isInstalled(CompanionApp.Calendar)) return null
        val authority = "${packageOf(CompanionApp.Calendar)}.tasks"
        if (context.packageManager.resolveContentProvider(authority, 0)?.packageName != packageOf(CompanionApp.Calendar)) return null
        return Uri.parse("content://$authority")
    }

    /** Opens the task with [id] in Calendar. */
    fun openTask(id: Long): Intent {
        val name = packageOf(CompanionApp.Calendar)
        return Intent(Intent.ACTION_EDIT, Uri.parse("content://$name.tasks/tasks/$id")).setClassName(name, "local.escale.tasks.TaskEditActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun packageOf(app: CompanionApp) = if (debug) app.packageName + ".debug" else app.packageName

    fun isInstalled(app: CompanionApp): Boolean {
        val name = packageOf(app)
        val packages = context.packageManager
        val enabled = runCatching { packages.getApplicationInfo(name, 0).enabled }.getOrDefault(false)
        return when {
            !enabled -> false
            debug -> packages.checkSignatures(context.packageName, name) == PackageManager.SIGNATURE_MATCH
            // Older systems cannot check a certificate this way, and the apps need a newer one anyway.
            Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> false
            app.certificate == null -> false
            else -> packages.hasSigningCertificate(name, app.certificate.hexToByteArray(), PackageManager.CERT_INPUT_SHA256)
        }
    }

    /** What [app] answers, or null when it is missing, refuses, fails or takes over [TIMEOUT] ms. */
    internal suspend fun ask(app: CompanionApp, method: String, arg: String? = null, extras: Bundle? = null): Bundle? {
        // In a scope of its own: a call that hangs cannot be cancelled, but it need not be waited for.
        val answer = scope.async {
            if (!isInstalled(app)) return@async null
            try {
                // Unstable: with the usual kind, the system stops Escale too if the app dies during the call.
                context.contentResolver.acquireUnstableContentProviderClient(authority(app))
                    ?.use { it.call(method, arg, extras) }
            } catch (e: Exception) {
                Log.w("Escale", "${app.name} did not answer $method", e)
                null
            }
        }
        return withTimeoutOrNull(TIMEOUT) { answer.await() }
    }

    /** Emits at once, and again whenever [app] says that what it shares has changed. */
    internal fun changes(app: CompanionApp): Flow<Unit> = changes(Uri.parse("content://${authority(app)}"))

    /** The same for the photos and videos on the device, which change without Gallery running. */
    internal fun mediaChanges(): Flow<Unit> = changes(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)

    private fun changes(vararg uris: Uri): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        try {
            for (uri in uris) context.contentResolver.registerContentObserver(uri, true, observer)
        } catch (e: SecurityException) {
            Log.w("Escale", "Nothing to follow at ${uris.first()}", e) // an older version of the app
        }
        trySend(Unit)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }.conflate()

    private fun authority(app: CompanionApp) = "${packageOf(app)}.escale"

    /** An intent for the app's main screen, with one of its own actions. */
    internal fun intent(app: CompanionApp, action: String): Intent =
        Intent(action).setClassName(packageOf(app), "${app.packageName}.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Keyboard's settings. It has no entry among the apps: Escale's settings lead to it. */
    fun keyboardSettings(): Intent = Intent(Intent.ACTION_MAIN)
        .setClassName(packageOf(CompanionApp.Keyboard), "org.futo.inputmethod.latin.uix.settings.SettingsActivity")

    private companion object {
        const val TIMEOUT = 5000L
    }
}
