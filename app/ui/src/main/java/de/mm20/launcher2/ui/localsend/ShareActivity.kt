package de.mm20.launcher2.ui.localsend

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.mm20.launcher2.preferences.localsend.LocalSendSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideSettings
import de.mm20.launcher2.ui.component.DismissableBottomSheet
import de.mm20.launcher2.ui.overlays.OverlayHost
import de.mm20.launcher2.ui.settings.SettingsActivity
import de.mm20.launcher2.ui.theme.LauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import local.escale.localsend.LocalSend
import local.escale.localsend.Shared
import local.escale.localsend.core.Peer
import org.koin.android.ext.android.inject

/** Where files and text shared from another app, or from a search result, pick the device to go to. */
class ShareActivity : BaseActivity() {
    private val localSend: LocalSend by inject()
    private val settings: LocalSendSettings by inject()

    /** Holds the opened files across a rotation; whatever was not sent is closed with it. */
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
                    val shared = Shared.from(this@ShareActivity, intent)
                    holder.shared.value = shared
                    if (shared == null) runOnUiThread {
                        Toast.makeText(this@ShareActivity, R.string.localsend_nothing_shared, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            }
            val shared by holder.shared.collectAsStateWithLifecycle()
            val enabled by settings.enabled.collectAsStateWithLifecycle(null)
            val peers by localSend.peers.collectAsStateWithLifecycle()
            LauncherTheme {
                ProvideSettings {
                    OverlayHost {
                        DismissableBottomSheet(expanded = true, onDismissRequest = { finish() }) {
                            when (enabled) {
                                true -> Devices(peers.values.sortedBy { it.alias.lowercase() }, localSend::refresh) { peer ->
                                    val ready = shared ?: return@Devices
                                    holder.shared.value = null // the transfer closes the files now
                                    localSend.send(peer, ready)
                                    finish()
                                }
                                false -> TurnOn {
                                    startActivity(
                                        Intent(this@ShareActivity, SettingsActivity::class.java)
                                            .putExtra(SettingsActivity.EXTRA_ROUTE, SettingsActivity.ROUTE_LOCALSEND)
                                    )
                                    finish()
                                }
                                null -> {}
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Devices(peers: List<Peer>, refresh: () -> Unit, onPick: (Peer) -> Unit) {
    LaunchedEffect(Unit) {
        while (true) {
            refresh()
            delay(5000)
        }
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
        Text(
            stringResource(R.string.localsend_send_to),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (peers.isEmpty()) {
            Text(
                stringResource(R.string.localsend_searching),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        LazyColumn { items(peers, key = { it.fingerprint }) { PeerRow(it) { onPick(it) } } }
    }
}

@Composable
private fun TurnOn(onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.localsend_off), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 16.dp))
        Button(onClick = onClick) { Text(stringResource(R.string.settings)) }
    }
}
