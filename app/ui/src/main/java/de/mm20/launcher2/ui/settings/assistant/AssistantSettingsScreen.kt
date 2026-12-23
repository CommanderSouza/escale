package de.mm20.launcher2.ui.settings.assistant

import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.preferences.ui.AssistantSettings
import de.mm20.launcher2.searchactions.SearchActionService
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.assistant.askAction
import de.mm20.launcher2.ui.assistant.assistantLost
import de.mm20.launcher2.ui.assistant.assistantApps
import de.mm20.launcher2.ui.assistant.isAskedBy
import de.mm20.launcher2.ui.assistant.systemAssistant
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import local.escale.shizuku.ShizukuAccess
import local.escale.shizuku.ShizukuState
import org.koin.compose.koinInject

@Serializable
data object AssistantSettingsRoute : NavKey

private const val HELP = "https://git.disroot.org/souzaricardo/escale/src/branch/main/docs/user-guide/integrations/assistant.md"

@Composable
fun AssistantSettingsScreen() {
    val context = LocalContext.current
    val settings: AssistantSettings = koinInject()
    val actions: SearchActionService = koinInject()
    val chosen by settings.app.collectAsStateWithLifecycle(null)
    val builders by remember { actions.getSearchActionBuilders() }.collectAsStateWithLifecycle(null)
    var apps by remember { mutableStateOf(assistantApps(context)) }
    var system by remember { mutableStateOf(systemAssistant(context)) }
    var lost by remember { mutableStateOf(assistantLost(context)) }
    val scope = rememberCoroutineScope()
    val shizuku: ShizukuAccess = koinInject()
    val shizukuState by shizuku.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        val read = {
            system = systemAssistant(context)
            lost = assistantLost(context)
        }
        // Android writes the settings a moment after the choice
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = read()
        }
        for (name in listOf("assistant", "voice_interaction_service")) {
            context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(name), false, observer)
        }
        shizuku.refresh()
        apps = assistantApps(context)
        read()
        onPauseOrDispose { context.contentResolver.unregisterContentObserver(observer) }
    }

    PreferenceScreen(title = stringResource(R.string.assistant_name), helpUrl = HELP) {
        item {
            PreferenceCategory(title = stringResource(R.string.assistant_power_button)) {
                if (shizukuState == ShizukuState.Ready) ListPreference(
                    title = stringResource(R.string.assistant_system),
                    summary = if (lost) stringResource(R.string.assistant_lost) else system,
                    icon = R.drawable.smartphone_24px,
                    items = listOf(stringResource(R.string.app_name) to context.packageName) + apps.filter { it.isAssistant }.map { it.label to it.packageName },
                    value = null,
                    onValueChanged = { name ->
                        if (name != null) scope.launch {
                            shizuku.use { setAssistant(name) }?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                        }
                    },
                ) else Preference(
                    title = stringResource(R.string.assistant_system),
                    summary = if (lost) stringResource(R.string.assistant_lost) else when (val name = system) {
                        null -> stringResource(R.string.assistant_system_summary)
                        "" -> stringResource(R.string.assistant_system_none)
                        else -> name
                    },
                    icon = R.drawable.smartphone_24px,
                    onClick = {
                        context.tryStartActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) ||
                            context.tryStartActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                    },
                )
                ListPreference(
                    title = stringResource(R.string.assistant_opens),
                    icon = R.drawable.power_settings_new_24px,
                    items = listOf(stringResource(R.string.assistant_opens_search) to null) + apps.map { it.label to it.packageName },
                    value = chosen,
                    onValueChanged = settings::setApp,
                )
            }
        }
        val asked = apps.filter { it.ask != null }
        if (asked.isNotEmpty()) item {
            PreferenceCategory(title = stringResource(R.string.assistant_ask)) {
                for (app in asked) {
                    val label = stringResource(R.string.assistant_ask_app, app.label)
                    val current = builders
                    SwitchPreference(
                        title = label,
                        summary = stringResource(R.string.assistant_ask_summary),
                        icon = R.drawable.search_24px,
                        enabled = current != null,
                        value = current.orEmpty().any(app::isAskedBy),
                        onValueChanged = { on ->
                            val others = current.orEmpty().filterNot(app::isAskedBy)
                            actions.saveSearchActionBuilders(if (on) listOfNotNull(app.askAction(label)) + others else others)
                        },
                    )
                }
            }
        }
    }
}
