package de.mm20.launcher2.ui.settings.scan

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.preferences.ui.ScanSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.scan.ScanActivity
import de.mm20.launcher2.ui.scan.ScanTile
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

@Serializable
data object ScanSettingsRoute : NavKey

@Composable
fun ScanSettingsScreen() {
    val context = LocalContext.current
    val settings: ScanSettings = koinInject()
    val button by settings.button.collectAsStateWithLifecycle(null)
    val history by settings.history.collectAsStateWithLifecycle(null)

    PreferenceScreen(title = stringResource(R.string.scan_name)) {
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.scan_start),
                    icon = R.drawable.qr_code_scanner_24px,
                    onClick = { context.startActivity(ScanActivity.intent(context)) },
                )
                SwitchPreference(
                    title = stringResource(R.string.scan_button),
                    summary = stringResource(R.string.scan_button_summary),
                    icon = R.drawable.search_24px,
                    value = button == true,
                    onValueChanged = settings::setButton,
                )
                SwitchPreference(
                    title = stringResource(R.string.scan_history_keep),
                    summary = stringResource(R.string.scan_history_summary),
                    icon = R.drawable.history_24px,
                    value = history == true,
                    onValueChanged = settings::setHistory,
                )
                if (Build.VERSION.SDK_INT >= 33) Preference(
                    title = stringResource(R.string.scan_tile),
                    summary = stringResource(R.string.scan_tile_summary),
                    icon = R.drawable.tune_24px,
                    onClick = { addTile(context) },
                )
            }
        }
    }
}

@RequiresApi(33)
private fun addTile(context: Context) = context.getSystemService(StatusBarManager::class.java).requestAddTileService(
    ComponentName(context, ScanTile::class.java),
    context.getString(R.string.scan_start),
    Icon.createWithResource(context, R.drawable.qr_code_scanner_24px),
    context.mainExecutor,
) {}
