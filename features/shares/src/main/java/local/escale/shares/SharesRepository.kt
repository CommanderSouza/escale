package local.escale.shares

import android.content.Context
import android.provider.DocumentsContract
import android.util.AtomicFile
import android.util.Log
import de.mm20.launcher2.backup.Backupable
import de.mm20.launcher2.webdav.WebDav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import local.escale.secrets.Secrets
import local.escale.theme.ThemePublisher
import java.io.File
import java.io.IOException
import java.util.UUID

/** The network shares, and the connections to them. */
class SharesRepository internal constructor(private val context: Context, webDav: WebDav, themes: ThemePublisher) : Backupable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val file = AtomicFile(File(context.filesDir, "shares.json"))
    private val connections = mutableMapOf<String, Smb>()

    // Read right away: Android asks the provider for the shares as soon as the process starts.
    private val _shares = MutableStateFlow(runCatching { json.decodeFromString<List<Share>>(file.readFully().decodeToString()) }.getOrDefault(emptyList()))
    val shares: StateFlow<List<Share>> = _shares.asStateFlow()

    internal val authority = context.packageName + ".shares"

    /** The WebDAV folder of file search, as one more root. */
    internal val webdav = WebDavDocuments(context, webDav, themes, scope) { changed(it) }

    init {
        // The root comes and goes with the account and its "Show in Files" switch.
        scope.launch {
            combine(webDav.account, webDav.showInFiles, webDav.loaded) { account, show, loaded -> Triple(account?.url, show, loaded) }
                .distinctUntilChanged()
                .collect { context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(authority), null) }
        }
    }

    internal fun changed(folder: DocumentPath) =
        context.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(authority, folder.toString()), null)

    internal fun share(id: String): Share? = shares.value.find { it.id == id }

    internal fun smb(id: String): Smb? = synchronized(connections) {
        val share = share(id) ?: return null
        connections.getOrPut(id) { Smb(scope, share.address, share.user, share.password?.let { Secrets.decrypt(it) }.orEmpty()) }
    }

    /** Connects, and saves the share when that works. Answers with what went wrong. */
    suspend fun add(address: String, name: String, user: String, password: String): Problem? {
        val parsed = Address.parse(address) ?: return Problem.Address
        check(parsed, user, password)?.let { return it }
        change { it + Share(UUID.randomUUID().toString(), name.trim().ifEmpty { parsed.folder.substringAfterLast('/').ifEmpty { parsed.share } }, parsed, user.trim(), encrypted(password)) }
        return null
    }

    /** Changes how to reach a share, when the new way works. */
    suspend fun edit(id: String, address: String, user: String, password: String): Problem? {
        val parsed = Address.parse(address) ?: return Problem.Address
        check(parsed, user, password)?.let { return it }
        change { shares -> shares.map { if (it.id == id) it.copy(address = parsed, user = user.trim(), password = encrypted(password)) else it } }
        disconnect(id)
        return null
    }

    fun rename(id: String, name: String) = change { shares -> shares.map { if (it.id == id && name.isNotBlank()) it.copy(name = name.trim()) else it } }

    fun setReadOnly(id: String, readOnly: Boolean) = change { shares -> shares.map { if (it.id == id) it.copy(readOnly = readOnly) else it } }

    fun remove(id: String) {
        change { shares -> shares.filter { it.id != id } }
        disconnect(id)
        context.revokeUriPermission(DocumentsContract.buildTreeDocumentUri(authority, "$id/"), READ_WRITE)
    }

    /** Null when the share can be opened. */
    suspend fun check(id: String): Problem? = withContext(Dispatchers.IO) {
        val smb = smb(id) ?: return@withContext Problem.NotFound
        test(smb)
    }

    private suspend fun check(address: Address, user: String, password: String) = withContext(Dispatchers.IO) {
        val smb = Smb(scope, address, user.trim(), password)
        test(smb).also { smb.close() }
    }

    private fun test(smb: Smb): Problem? = try {
        smb.list("")
        null
    } catch (e: ProblemException) {
        Log.w(TAG, "Could not open the share", e)
        e.problem
    }

    private fun encrypted(password: String) = password.takeIf { it.isNotEmpty() }?.let { Secrets.encrypt(it) }

    private fun disconnect(id: String) = synchronized(connections) { connections.remove(id)?.close() }

    @Synchronized
    private fun change(block: (List<Share>) -> List<Share>) {
        val after = block(_shares.value)
        if (after == _shares.value) return
        _shares.value = after
        val stream = file.startWrite()
        try {
            stream.write(json.encodeToString(after).toByteArray())
            file.finishWrite(stream)
        } catch (e: IOException) {
            file.failWrite(stream)
            Log.e(TAG, "Could not save the shares", e)
        }
        context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(authority), null)
    }

    /** Without the passwords: only this phone can read them. */
    override suspend fun backup(toDir: File) = withContext(Dispatchers.IO) {
        File(toDir, BACKUP).writeText(json.encodeToString(shares.value.map { it.copy(password = null) }))
    }

    override suspend fun restore(fromDir: File) = withContext(Dispatchers.IO) {
        val saved = File(fromDir, BACKUP).takeIf { it.exists() } ?: return@withContext
        val restored = runCatching { json.decodeFromString<List<Share>>(saved.readText()) }.getOrNull() ?: return@withContext
        val before = shares.value
        before.forEach { disconnect(it.id) }
        // On the same phone the passwords are still here.
        change { restored.map { share -> share.copy(password = before.find { it.id == share.id && it.address == share.address && it.user == share.user }?.password) } }
    }

    companion object {
        private const val TAG = "Escale"
        private const val BACKUP = "shares.0000"
        private const val READ_WRITE = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
