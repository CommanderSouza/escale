package de.mm20.launcher2.ui.settings.localsend

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.preferences.localsend.LocalSendSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.localsend.PeerRow
import kotlinx.serialization.Serializable
import local.escale.localsend.LocalSend
import org.koin.compose.koinInject

@Serializable
data object LocalSendSettingsRoute : NavKey

@Composable
fun LocalSendSettingsScreen() {
    val localSend: LocalSend = koinInject()
    val settings: LocalSendSettings = koinInject()
    val enabled by settings.enabled.collectAsStateWithLifecycle(false)
    val alias by settings.alias.collectAsStateWithLifecycle("")
    val name by localSend.name.collectAsStateWithLifecycle("")
    val peers by localSend.peers.collectAsStateWithLifecycle()
    val error by localSend.error.collectAsStateWithLifecycle()

    // Turned on whatever the answers are: without notifications, files can still be sent.
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        localSend.setEnabled(true)
    }
    LaunchedEffect(enabled) { if (enabled) localSend.refresh() }

    PreferenceScreen(title = stringResource(R.string.localsend_name)) {
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.preference_localsend_enable),
                    summary = error?.takeIf { enabled } ?: stringResource(R.string.preference_localsend_enable_summary),
                    icon = R.drawable.devices_24px,
                    value = enabled,
                    onValueChanged = { on ->
                        val needed = buildList {
                            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                            if (Build.VERSION.SDK_INT >= 37) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
                        }
                        if (!on) localSend.setEnabled(false)
                        else if (needed.isEmpty()) localSend.setEnabled(true)
                        else permissions.launch(needed.toTypedArray())
                    },
                )
                TextPreference(
                    title = stringResource(R.string.preference_localsend_alias),
                    value = alias,
                    summary = name,
                    placeholder = Build.MODEL,
                    onValueChanged = localSend::rename,
                )
            }
        }
        if (enabled) item {
            PreferenceCategory(stringResource(R.string.preference_localsend_nearby)) {
                if (peers.isEmpty()) Preference(title = stringResource(R.string.localsend_searching), enabled = false)
                for (peer in peers.values.sortedBy { it.alias.lowercase() }) PeerRow(peer)
            }
        }
    }
}
