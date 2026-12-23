package de.mm20.launcher2.ui.openpgp

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toBitmap
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideSettings
import de.mm20.launcher2.ui.settings.SettingsActivity
import de.mm20.launcher2.ui.theme.LauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.escale.openpgp.Ask
import local.escale.openpgp.Key
import local.escale.openpgp.OpenPgp
import local.escale.openpgp.OpenPgpService
import org.koin.android.ext.android.inject

/** What another app's request needs from the user: started by that app, which repeats the request with what comes back. */
class PromptActivity : BaseActivity() {
    private val openPgp: OpenPgp by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val about = intent.getStringExtra(OpenPgpService.EXTRA_ABOUT) ?: return finish()
        if (intent.action == OpenPgpService.ACTION_KEY) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_ROUTE, SettingsActivity.ROUTE_OPENPGP_KEY).putExtra(SettingsActivity.EXTRA_KEY, about))
            return finish()
        }
        val ask = Ask.entries.find { it.name == intent.getStringExtra(OpenPgpService.EXTRA_ASK) } ?: return finish()
        val request = IntentCompat.getParcelableExtra(intent, OpenPgpService.EXTRA_REQUEST, Intent::class.java) ?: return finish()
        request.setExtrasClassLoader(OpenPgpService::class.java.classLoader)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // Nothing drawn over this may trick anyone into allowing it
        window.decorView.filterTouchesWhenObscured = true
        setResult(RESULT_CANCELED)
        val done = {
            setResult(RESULT_OK, request)
            finish()
        }
        setContent {
            LauncherTheme {
                ProvideSettings {
                    when (ask) {
                        Ask.Allow -> Allow(about) {
                            openPgp.apps.allow(about)
                            done()
                        }
                        Ask.Unlock -> {
                            val key by produceState<Key?>(null) { value = withContext(Dispatchers.IO) { openPgp.keyring.find(about) } }
                            key?.let { UnlockKey(it, ::finish, done) }
                        }
                        Ask.SignKey -> PickKey(about) {
                            request.putExtra(OpenPgpService.EXTRA_SIGN_KEY_ID, it?.id ?: 0L)
                            done()
                        }
                        Ask.FindAddress, Ask.FindId -> FindKeyDialog(about, ask == Ask.FindId, ::finish, done)
                    }
                }
            }
        }
    }

    @Composable
    private fun Allow(packageName: String, onAllow: () -> Unit) {
        val app = remember { packageManager.getApplicationInfo(packageName, 0) }
        val icon = remember { app.loadIcon(packageManager).toBitmap(144, 144).asImageBitmap() }
        AlertDialog(
            onDismissRequest = ::finish,
            icon = { Image(icon, null, Modifier.size(48.dp)) },
            title = { Text(stringResource(R.string.openpgp_allow, app.loadLabel(packageManager).toString())) },
            text = {
                Column {
                    Text(stringResource(R.string.openpgp_allow_text))
                    Text(packageName, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onAllow) { Text(stringResource(R.string.openpgp_allow_button)) } },
            dismissButton = { TextButton(::finish) { Text(stringResource(android.R.string.cancel)) } },
        )
    }

    /** The user's keys, those for [address] first. */
    @Composable
    private fun PickKey(address: String, onPick: (Key?) -> Unit) {
        val keys by produceState<List<Key>?>(null) {
            value = withContext(Dispatchers.IO) {
                openPgp.keyring.load().filter(openPgp.keyring::canSign).sortedByDescending { key -> key.addresses.any { it.equals(address, true) } }
            }
        }
        AlertDialog(
            onDismissRequest = ::finish,
            title = { Text(stringResource(R.string.openpgp_sign_key)) },
            text = {
                Column {
                    for (key in keys.orEmpty()) Column(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onPick(key) }.padding(8.dp)
                    ) {
                        Text(key.name, style = MaterialTheme.typography.titleMedium)
                        Text(key.fingerprint.takeLast(16).grouped(), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        stringResource(R.string.openpgp_sign_key_none), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onPick(null) }.padding(8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton({
                    startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_ROUTE, SettingsActivity.ROUTE_OPENPGP))
                    finish()
                }) { Text(stringResource(R.string.openpgp_add)) }
            },
            dismissButton = { TextButton(::finish) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}
