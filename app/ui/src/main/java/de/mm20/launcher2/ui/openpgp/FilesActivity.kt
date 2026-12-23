package de.mm20.launcher2.ui.openpgp

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideSettings
import de.mm20.launcher2.ui.component.DismissableBottomSheet
import de.mm20.launcher2.ui.overlays.OverlayHost
import de.mm20.launcher2.ui.theme.LauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.openpgp.Key
import local.escale.openpgp.LockedException
import local.escale.openpgp.NotForMeException
import local.escale.openpgp.OpenPgp
import local.escale.openpgp.Opened
import local.escale.openpgp.Signature
import org.koin.android.ext.android.inject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID

/** Opens encrypted files and messages, adds keys from files, and encrypts what is shared with it. */
class FilesActivity : BaseActivity() {
    private val openPgp: OpenPgp by inject()

    private sealed interface Page {
        data object Working : Page
        class Keys(val bytes: ByteArray) : Page
        class Locked(val key: Key, val again: () -> Unit) : Page
        class Message(val opened: Opened, val text: String?) : Page
        data object Encrypt : Page
        class Failed(val why: String) : Page
    }

    /** Keeps the page and the decrypted file across a rotation. The file goes with it. */
    class Holder : ViewModel() {
        internal val page = MutableStateFlow<Any?>(null)
        internal var plain: File? = null
        override fun onCleared() { plain?.delete() }
    }

    /** What came in: a file, or text. */
    private val uri: Uri? by lazy {
        if (intent.action == Intent.ACTION_VIEW) intent.data else IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
    }
    private val text: String? by lazy { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }
    private val name: String by lazy {
        uri?.let { uri ->
            runCatching { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
                ?: uri.lastPathSegment?.substringAfterLast('/')
        } ?: "message.txt"
    }

    private fun input(): InputStream = uri?.let { contentResolver.openInputStream(it) } ?: text.orEmpty().byteInputStream()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Another app must not make this one read its own files
        if (uri?.scheme.let { it != null && it != "content" } || uri?.authority?.startsWith(packageName) == true || uri == null && text == null) return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val holder: Holder = viewModel()
            LaunchedEffect(Unit) { if (holder.page.value == null) begin(holder) }
            val page by holder.page.collectAsStateWithLifecycle()
            LauncherTheme {
                ProvideSettings {
                    OverlayHost {
                        when (val now = page as Page?) {
                            is Page.Keys -> ImportKeys(now.bytes, ::finish)
                            is Page.Locked -> UnlockKey(now.key, ::finish, now.again)
                            else -> DismissableBottomSheet(expanded = true, onDismissRequest = ::finish) {
                                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    when (now) {
                                        is Page.Message -> Message(holder, now)
                                        is Page.Encrypt -> Encrypt(holder)
                                        is Page.Failed -> Text(stringResource(R.string.openpgp_failed, now.why))
                                        else -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun begin(holder: Holder) {
        holder.page.value = Page.Working
        holder.viewModelScope.launch(Dispatchers.IO) {
            holder.page.value = try {
                val head = input().use { stream -> ByteArray(HEAD).let { it.copyOf(maxOf(0, stream.read(it))) } }
                val armor = Regex("-----BEGIN PGP ([A-Z ]+)-----").find(head.decodeToString())?.groupValues?.get(1)
                // The first byte of a binary file says what it is: 5 and 6 are keys
                val tag = head.firstOrNull()?.toInt()?.and(0xff)?.let { if (it and 0xc0 == 0xc0) it and 0x3f else if (it and 0x80 != 0) it shr 2 and 0xf else null }
                val keys = armor?.endsWith("KEY BLOCK") ?: (tag == 5 || tag == 6)
                if (intent.action == Intent.ACTION_SEND && armor == null && !name.matches(Regex(".*\\.(gpg|pgp|asc)", RegexOption.IGNORE_CASE))) Page.Encrypt
                else if (keys) Page.Keys(input().use { it.readBytes() })
                else open(holder)
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    private fun open(holder: Holder): Page {
        val folder = File(cacheDir, "openpgp").apply { mkdirs() }
        holder.plain?.delete()
        val file = File(folder, UUID.randomUUID().toString()).also { holder.plain = it }
        return try {
            val opened = input().use { from -> file.outputStream().use { openPgp.pgp.open(from, it) } }
            val text = if (file.length() <= LONGEST_TEXT) runCatching {
                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(file.readBytes())).toString().takeIf { '\u0000' !in it }
            }.getOrNull() else null
            Page.Message(opened, text)
        } catch (e: Exception) {
            file.delete()
            if (e is LockedException) Page.Locked(e.key) { begin(holder) } else failed(e)
        }
    }

    private fun failed(e: Exception) = Page.Failed(if (e is NotForMeException) getString(R.string.openpgp_not_for_me) else e.message ?: e.javaClass.simpleName)

    @Composable
    private fun Message(holder: Holder, message: Page.Message) {
        val signature = when (val signature = message.opened.signature) {
            Signature.None -> stringResource(R.string.openpgp_signed_none)
            Signature.Bad -> stringResource(R.string.openpgp_signed_bad)
            is Signature.Unknown -> stringResource(R.string.openpgp_signed_unknown, "%016X".format(signature.id))
            is Signature.Good -> stringResource(if (signature.key.confirmed) R.string.openpgp_signed_by else R.string.openpgp_signed_unchecked, signature.key.name)
        }
        val plainName = message.opened.name?.replace(Regex("[/\\\\]"), "_") ?: name.replace(Regex("\\.(gpg|pgp|asc)$", RegexOption.IGNORE_CASE), "")
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { to ->
            if (to != null) lifecycleScope.launch { write(to) { out -> holder.plain!!.inputStream().use { it.copyTo(out) } } }
        }
        Column {
            Text(plainName, style = MaterialTheme.typography.titleLarge)
            Text(signature, style = MaterialTheme.typography.bodyMedium,
                color = if (message.opened.signature == Signature.Bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (!message.opened.encrypted) Text(stringResource(R.string.openpgp_was_plain), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        message.text?.let { SelectionContainer(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) { Text(it) } }
        Button({ save.launch(plainName) }) { Text(stringResource(R.string.openpgp_save)) }
    }

    @Composable
    private fun Encrypt(holder: Holder) {
        val keys by produceState<List<Key>>(emptyList()) { value = withContext(Dispatchers.IO) { openPgp.keyring.load().filter { !it.fromMail && openPgp.keyring.canEncrypt(it) } } }
        val signer by produceState<Key?>(null) { value = withContext(Dispatchers.IO) { openPgp.keyring.load().firstOrNull(openPgp.keyring::canSign) } }
        var chosen by remember(keys) { mutableStateOf(keys.filter { it.mine }.map { it.fingerprint }.toSet()) }
        var sign by remember { mutableStateOf(true) }
        var working by remember { mutableStateOf(false) }
        var locked by remember { mutableStateOf<Key?>(null) }
        val to = keys.filter { it.fingerprint in chosen }
        fun encrypt(target: Uri?) {
            working = true
            lifecycleScope.launch {
                try {
                    val from = signer.takeIf { sign }
                    if (target != null) write(target) { out -> input().use { openPgp.pgp.encrypt(it, out, to, from, armor = false, name = name) } }
                    else {
                        val message = withContext(Dispatchers.IO) { ByteArrayOutputStream().also { out -> input().use { openPgp.pgp.encrypt(it, out, to, from) } }.toString() }
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message), null))
                        finish()
                    }
                } catch (e: Exception) {
                    holder.page.value = failed(e)
                } finally {
                    working = false
                }
            }
        }
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { if (it != null) encrypt(it) }
        val go = { if (uri != null) save.launch("$name.gpg") else encrypt(null) }

        Text(stringResource(R.string.openpgp_encrypt), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.heightIn(max = 400.dp)) {
            items(keys, key = { it.fingerprint }) { key ->
                val toggle = { chosen = if (key.fingerprint in chosen) chosen - key.fingerprint else chosen + key.fingerprint }
                Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(key.fingerprint in chosen, { toggle() })
                    Text(key.name)
                }
            }
        }
        signer?.let {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.openpgp_encrypt_sign, it.name), Modifier.weight(1f))
                Switch(sign, { sign = it })
            }
        }
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(enabled = to.isNotEmpty() && !working, onClick = {
            val from = signer
            if (sign && from != null) locked = from else go()
        }) { Text(stringResource(R.string.openpgp_encrypt_button)) }
        locked?.let { key -> UnlockKey(key, { locked = null }) { locked = null; go() } }
    }

    /** Fills [to], and leaves nothing half written behind. */
    private suspend fun write(to: Uri, fill: (java.io.OutputStream) -> Unit) {
        val problem = withContext(Dispatchers.IO) {
            runCatching { contentResolver.openOutputStream(to, "wt")!!.use(fill) }
                .onFailure { runCatching { android.provider.DocumentsContract.deleteDocument(contentResolver, to) } }.exceptionOrNull()
        }
        Toast.makeText(this, problem?.let { getString(R.string.openpgp_failed, it.message) } ?: getString(R.string.openpgp_saved), Toast.LENGTH_LONG).show()
        if (problem == null) finish()
    }

    private companion object {
        const val HEAD = 4096
        const val LONGEST_TEXT = 200_000L
    }
}
