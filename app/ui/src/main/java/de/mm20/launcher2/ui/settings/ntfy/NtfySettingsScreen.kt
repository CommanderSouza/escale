// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.ntfy

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.WorkDialog
import de.mm20.launcher2.ui.component.WorkField
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.sync.Permissions
import kotlinx.serialization.Serializable
import local.escale.ntfy.Connection
import local.escale.ntfy.Ntfy
import local.escale.ntfy.Problem
import local.escale.ntfy.core.Inbox
import local.escale.ntfy.core.Settings
import local.escale.ntfy.core.Topic
import local.escale.ntfy.picture
import org.koin.compose.koinInject

@Serializable
data object NtfySettingsRoute : NavKey

internal const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/ntfy.md"

@Composable
fun NtfySettingsScreen() {
    val ntfy: Ntfy = koinInject()
    val backStack = LocalBackStack.current
    val settings by ntfy.settings.collectAsStateWithLifecycle()
    val inbox by ntfy.inbox.collectAsStateWithLifecycle()
    val connections by ntfy.connections.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    NtfyPage(
        settings ?: return, inbox ?: return, connections,
        onEnabled = ntfy::setEnabled, onInstant = ntfy::setInstant, onAdd = { adding = true }, onTopic = { backStack.add(NtfyTopicRoute(it.id)) },
    )
    if (adding) TopicDialog(null) { adding = false }
}

@Composable
internal fun NtfyPage(
    settings: Settings,
    inbox: Inbox,
    connections: Map<String, Connection>,
    onEnabled: (Boolean) -> Unit,
    onInstant: (Boolean) -> Unit,
    onAdd: () -> Unit,
    onTopic: (Topic) -> Unit,
) = PreferenceScreen(title = stringResource(R.string.ntfy_name), helpUrl = HELP) {
    if (settings.active) item { Permissions(null, R.string.ntfy_permission_battery.takeIf { settings.instant }, R.string.ntfy_permission_notifications) }
    item {
        PreferenceCategory {
            SwitchPreference(
                title = stringResource(R.string.ntfy_enable), summary = stringResource(R.string.ntfy_enable_summary),
                icon = R.drawable.notifications_24px, value = settings.enabled, onValueChanged = onEnabled,
            )
            SwitchPreference(
                title = stringResource(R.string.ntfy_instant), summary = stringResource(R.string.ntfy_instant_summary),
                icon = R.drawable.bolt_24px, value = settings.instant, enabled = settings.enabled, onValueChanged = onInstant,
            )
        }
    }
    item {
        PreferenceCategory(stringResource(R.string.ntfy_topics)) {
            for (topic in settings.topics) {
                val unread = inbox.of(topic).count { !it.read }
                val broken = connections[topic.server] as? Connection.Broken
                Preference(
                    title = topic.title,
                    summary = when {
                        broken == null -> topic.server.substringAfter("://")
                        broken.status == 401 || broken.status == 403 -> stringResource(R.string.ntfy_login_needed)
                        else -> stringResource(R.string.ntfy_no_connection, topic.server.substringAfter("://"))
                    },
                    icon = {
                        val picture = remember(topic.icon) { topic.picture()?.asImageBitmap() }
                        if (picture != null && broken == null) TopicPicture(picture) else Icon(
                            painterResource(
                                when {
                                    broken != null -> R.drawable.error_24px
                                    topic.muted -> R.drawable.visibility_off_24px
                                    else -> R.drawable.tag_24px
                                },
                            ),
                            contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    controls = if (unread == 0) null else {
                        { Badge { Text("$unread") } }
                    },
                    onClick = { onTopic(topic) },
                )
            }
            Preference(title = stringResource(R.string.ntfy_add), icon = R.drawable.add_24px, onClick = onAdd)
        }
    }
}

@Composable
internal fun TopicPicture(picture: ImageBitmap) =
    Image(picture, contentDescription = null, Modifier.size(40.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop)

/** Adds a topic, or changes the login of the server of [topic]. */
@Composable
internal fun TopicDialog(topic: Topic?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val ntfy: Ntfy = koinInject()
    var name by remember { mutableStateOf(topic?.name.orEmpty()) }
    var label by remember { mutableStateOf("") }
    var server by remember { mutableStateOf(topic?.server ?: Topic.PUBLIC_SERVER) }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    WorkDialog(
        title = stringResource(if (topic == null) R.string.ntfy_add else R.string.ntfy_login),
        ready = name.isNotBlank() && (topic == null || secret.isNotEmpty()), address = server, onDismiss = onDismiss,
        work = {
            val problem = ntfy.add(server, name, user, secret, label)
            if (problem == null) onDismiss()
            problem?.text(context)
        },
    ) { enabled ->
        if (topic == null) {
            WorkField(name, { name = it }, R.string.ntfy_topic, enabled, KeyboardType.Uri, hint = R.string.ntfy_topic_hint)
            WorkField(server, { server = it }, R.string.ntfy_server, enabled, KeyboardType.Uri)
            WorkField(label, { label = it }, R.string.ntfy_label, enabled, KeyboardType.Text, hint = R.string.ntfy_label_hint)
        }
        WorkField(user, { user = it }, R.string.ntfy_user, enabled, KeyboardType.Email, hint = R.string.ntfy_user_hint)
        WorkField(secret, { secret = it }, R.string.ntfy_secret, enabled, KeyboardType.Password)
    }
}

internal fun Problem.text(context: Context): String = context.getString(
    when (this) {
        Problem.Address -> R.string.ntfy_problem_address
        Problem.NoConnection -> R.string.ntfy_problem_connection
        Problem.NoServer -> R.string.ntfy_problem_server
        Problem.Login -> R.string.ntfy_problem_login
        Problem.Refused -> R.string.ntfy_problem_refused
    },
)
