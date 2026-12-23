package de.mm20.launcher2.ui.openpgp

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.WorkDialog
import de.mm20.launcher2.ui.component.WorkField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.openpgp.Key
import local.escale.openpgp.KeySearch
import local.escale.openpgp.OpenPgp
import local.escale.openpgp.Passphrases
import org.bouncycastle.openpgp.api.OpenPGPCertificate
import org.bouncycastle.openpgp.api.OpenPGPKey
import org.koin.compose.koinInject
import java.io.IOException

/** A fingerprint in groups of four, as people compare them. */
fun String.grouped() = chunked(4).joinToString(" ")

/** Asks for whatever [key] needs to work again: the phone's fingerprint or PIN, else its passphrase. */
@Composable
fun UnlockKey(key: Key, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val openPgp: OpenPgp = koinInject()
    val activity = LocalActivity.current
    val title = stringResource(R.string.openpgp_unlock)
    var typing by remember(key.fingerprint) { mutableStateOf(false) }
    LaunchedEffect(key.fingerprint) {
        when (withContext(Dispatchers.IO) { openPgp.passphrases.state(key) }) {
            Passphrases.State.Open -> onOpen()
            Passphrases.State.Missing -> typing = true
            Passphrases.State.Locked ->
                if (activity == null || Build.VERSION.SDK_INT < 30) typing = true
                else unlockPhone(activity, title, key.name, onFail = onDismiss) {
                    // The phone may still refuse, as after a new fingerprint: then only the passphrase helps
                    if (openPgp.passphrases.state(key) == Passphrases.State.Open) onOpen() else typing = true
                }
        }
    }
    if (typing) PassphraseDialog(key, onDismiss, onOpen)
}

@Composable
private fun PassphraseDialog(key: Key, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    val openPgp: OpenPgp = koinInject()
    var passphrase by remember { mutableStateOf("") }
    WorkDialog(title = stringResource(R.string.openpgp_unlock), ready = passphrase.isNotEmpty(), onDismiss = onDismiss, work = {
        if (withContext(Dispatchers.Default) { openPgp.unlock(key, passphrase.toCharArray()) }) null.also { onOpen() }
        else context.getString(R.string.openpgp_passphrase_wrong)
    }) { enabled ->
        Text(stringResource(R.string.openpgp_passphrase_for, key.name))
        WorkField(passphrase, { passphrase = it }, R.string.openpgp_passphrase, enabled, KeyboardType.Password)
    }
}

private fun unlockPhone(activity: Activity, title: String, text: String, onFail: () -> Unit, onOpen: () -> Unit) {
    if (Build.VERSION.SDK_INT < 30) return
    BiometricPrompt.Builder(activity).setTitle(title).setDescription(text)
        .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL).build()
        .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOpen()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onFail()
        })
}

/** Makes a key pair for a name and an address. */
@Composable
fun NewKeyDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val openPgp: OpenPgp = koinInject()
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    WorkDialog(
        title = stringResource(R.string.openpgp_new),
        ready = passphrase.isNotEmpty() && again.isNotEmpty() && local.escale.openpgp.address(address) == address.trim(),
        onDismiss = onDismiss,
        work = {
            if (passphrase != again) context.getString(R.string.openpgp_passphrase_differs)
            else {
                withContext(Dispatchers.Default) {
                    openPgp.passphrases.keep(openPgp.keyring.create(name, address.trim(), passphrase.toCharArray()), passphrase.toCharArray())
                }
                onDismiss()
                null
            }
        },
    ) { enabled ->
        WorkField(name, { name = it }, R.string.openpgp_user_name, enabled, KeyboardType.Text)
        WorkField(address, { address = it }, R.string.openpgp_address, enabled, KeyboardType.Email)
        WorkField(passphrase, { passphrase = it }, R.string.openpgp_passphrase, enabled, KeyboardType.Password)
        WorkField(again, { again = it }, R.string.openpgp_passphrase_again, enabled, KeyboardType.Password, hint = R.string.openpgp_passphrase_hint)
    }
}

/** Adds the keys in [bytes]. Those of the user ask for their passphrase, one after the other. */
@Composable
fun ImportKeys(bytes: ByteArray, onDone: () -> Unit) {
    val context = LocalContext.current
    val openPgp: OpenPgp = koinInject()
    var secret by remember(bytes) { mutableStateOf<List<OpenPGPKey>>(emptyList()) }
    fun tell(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    LaunchedEffect(bytes) {
        val found = withContext(Dispatchers.Default) { runCatching { openPgp.keyring.parse(bytes) }.getOrDefault(emptyList()) }
        secret = found.filterIsInstance<OpenPGPKey>()
        val others = found.filterNot { it is OpenPGPKey }
        if (found.isEmpty()) tell(context.getString(R.string.openpgp_no_keys))
        if (others.isNotEmpty()) tell(context.getString(R.string.openpgp_added, withContext(Dispatchers.IO) { openPgp.add(others) }.joinToString { it.name }))
        if (secret.isEmpty()) onDone()
    }
    val next = secret.firstOrNull() ?: return
    val name = next.primaryUserId?.userId ?: next.allUserIds.firstOrNull()?.userId.orEmpty()
    val open = remember(next) { openPgp.keyring.isOpen(next) }
    var passphrase by remember(next) { mutableStateOf("") }
    var again by remember(next) { mutableStateOf("") }
    fun after() {
        secret = secret.drop(1)
        if (secret.isEmpty()) onDone()
    }
    WorkDialog(title = stringResource(R.string.openpgp_passphrase), ready = passphrase.isNotEmpty(), onDismiss = ::after, work = {
        if (open && passphrase != again) context.getString(R.string.openpgp_passphrase_differs)
        else try {
            val key = withContext(Dispatchers.Default) {
                openPgp.keyring.addSecret(next, passphrase.toCharArray(), protect = open).also { openPgp.passphrases.keep(it, passphrase.toCharArray()) }
            }
            tell(context.getString(R.string.openpgp_added, key.name))
            after()
            null
        } catch (_: Exception) {
            context.getString(R.string.openpgp_passphrase_wrong)
        }
    }) { enabled ->
        Text(stringResource(if (open) R.string.openpgp_passphrase_choose else R.string.openpgp_passphrase_for, name))
        WorkField(passphrase, { passphrase = it }, R.string.openpgp_passphrase, enabled, KeyboardType.Password)
        if (open) WorkField(again, { again = it }, R.string.openpgp_passphrase_again, enabled, KeyboardType.Password, hint = R.string.openpgp_passphrase_hint)
    }
}

private fun OpenPgp.add(certificates: List<OpenPGPCertificate>) = keyring.add(certificates)

/** Searches for a key online: that of the address typed or given as [wanted], or the one with the ID [wanted] if [byId]. */
@Composable
fun FindKeyDialog(wanted: String?, byId: Boolean = false, onDismiss: () -> Unit, onAdded: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openPgp: OpenPgp = koinInject()
    var address by remember { mutableStateOf(wanted.orEmpty()) }
    var found by remember { mutableStateOf<List<OpenPGPCertificate>?>(null) }
    val keys = found
    if (keys == null) WorkDialog(title = stringResource(R.string.openpgp_find), ready = address.isNotBlank(), onDismiss = onDismiss, work = {
        try {
            val result = withContext(Dispatchers.IO) { if (byId) KeySearch.byId(address) else KeySearch.byAddress(address.trim()) }
            if (result.isEmpty()) context.getString(R.string.openpgp_found_none) else null.also { found = result }
        } catch (_: IOException) {
            context.getString(R.string.openpgp_no_connection)
        }
    }) { enabled ->
        if (wanted != null) Text(stringResource(R.string.openpgp_find_missing, wanted))
        else {
            Text(stringResource(R.string.openpgp_find_summary))
            WorkField(address, { address = it }, R.string.openpgp_address, enabled, KeyboardType.Email)
        }
    } else AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.openpgp_find)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                for (key in keys) Column {
                    Text(key.allUserIds.joinToString("\n") { it.userId }, style = MaterialTheme.typography.titleMedium)
                    Text(remember(key) { key.fingerprint.joinToString("") { "%02X".format(it) }.grouped() }, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        },
        confirmButton = {
            TextButton({ scope.launch { withContext(Dispatchers.IO) { openPgp.add(keys) }; onAdded() } }) { Text(stringResource(R.string.openpgp_found_add)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
