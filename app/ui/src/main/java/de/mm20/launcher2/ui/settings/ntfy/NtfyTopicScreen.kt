// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.ntfy

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.LargeMessage
import de.mm20.launcher2.ui.component.markdown.MarkdownText
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import local.escale.ntfy.Notifications
import local.escale.ntfy.Ntfy
import local.escale.ntfy.copy
import local.escale.ntfy.core.Action
import local.escale.ntfy.core.Emojis
import local.escale.ntfy.core.Message
import local.escale.ntfy.core.Topic
import local.escale.ntfy.core.isSafeLink
import local.escale.ntfy.picture
import local.escale.ntfy.topicIcon
import org.koin.compose.koinInject
import java.io.ByteArrayOutputStream
import java.io.IOException

/** The messages of a topic, by [Topic.id]. */
@Serializable
data class NtfyTopicRoute(val id: String) : NavKey

@Serializable
data class NtfyTopicSettingsRoute(val id: String) : NavKey

@Composable
fun NtfyTopicScreen(id: String) {
    val ntfy: Ntfy = koinInject()
    val notifications: Notifications = koinInject()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backStack = LocalBackStack.current
    val settings by ntfy.settings.collectAsStateWithLifecycle()
    val inbox by ntfy.inbox.collectAsStateWithLifecycle()
    val topic = settings?.topics?.find { it.id == id } ?: return
    val messages = inbox?.of(topic) ?: return

    // Also those that arrive while the page is open.
    LifecycleResumeEffect(messages.firstOrNull()?.id) {
        ntfy.markRead(topic)
        onPauseOrDispose {}
    }
    TopicPage(
        topic, messages, notifications.emojis,
        onSend = { text, done ->
            scope.launch {
                val problem = ntfy.send(topic, text)
                if (problem == null) done() else Toast.makeText(context, problem.text(context), Toast.LENGTH_LONG).show()
            }
        },
        onAction = { action ->
            when (action.action) {
                Action.VIEW -> context.tryStartActivity(Intent(Intent.ACTION_VIEW, action.url.toUri()))
                Action.COPY -> context.copy(action)
                Action.HTTP -> scope.launch {
                    val problem = ntfy.act(action)
                    Toast.makeText(context, if (problem == null) context.getString(R.string.ntfy_action_done, action.label) else problem.text(context), Toast.LENGTH_SHORT).show()
                }
            }
        },
        onDelete = ntfy::delete,
        onSettings = { backStack.add(NtfyTopicSettingsRoute(id)) },
    )
}

@Composable
internal fun TopicPage(
    topic: Topic,
    messages: List<Message>,
    emojis: Emojis,
    onSend: (text: String, done: () -> Unit) -> Unit,
    onAction: (Action) -> Unit,
    onDelete: (Message) -> Unit,
    onSettings: () -> Unit,
) = PreferenceScreen(
    title = topic.title,
    topBarActions = {
        IconButton(onClick = onSettings) { Icon(painterResource(R.drawable.tune_24px), stringResource(R.string.settings)) }
    },
) {
    item(key = "send") {
        var text by rememberSaveable { mutableStateOf("") }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.ntfy_send_hint)) },
            maxLines = 5,
            trailingIcon = {
                IconButton(enabled = text.isNotBlank(), onClick = { onSend(text.trim()) { text = "" } }) {
                    Icon(painterResource(R.drawable.send_24px), stringResource(R.string.ntfy_send))
                }
            },
        )
    }
    if (messages.isEmpty()) item(key = "empty") {
        Box(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp), Alignment.Center) {
            LargeMessage(
                icon = R.drawable.notifications_24px, text = stringResource(R.string.ntfy_empty, topic.name),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    items(messages, key = { it.id }) { message -> MessageCard(message, emojis, onAction, { onDelete(message) }, Modifier.animateItem()) }
}

@Composable
private fun MessageCard(message: Message, emojis: Emojis, onAction: (Action) -> Unit, onDelete: () -> Unit, modifier: Modifier) {
    val (emoji, tags) = remember(message.tags) { emojis.split(message.tags) }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceBright) {
        Column(Modifier.padding(start = 16.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val time = DateUtils.getRelativeTimeSpanString(message.time * 1000, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
                Text(
                    (listOf(time, priorityName(message.priority).takeIf { message.priority != 3 }) + tags).filterNotNull().joinToString(" · "),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (message.priority > 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                IconButton(onClick = onDelete) { Icon(painterResource(R.drawable.close_24px), stringResource(R.string.menu_delete)) }
            }
            Column(Modifier.padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (message.title.isNotEmpty()) Text(listOf(emoji, message.title).filter { it.isNotEmpty() }.joinToString(" "), style = MaterialTheme.typography.titleMedium)
                val text = (if (message.title.isEmpty() && emoji.isNotEmpty()) "$emoji " else "") + message.message
                SelectionContainer {
                    if (message.isMarkdown) MarkdownText(text, onTextChange = {}) else Text(text, style = MaterialTheme.typography.bodyMedium)
                }
                val actions = buildList {
                    message.click?.takeIf(::isSafeLink)?.let { add(Action(Action.VIEW, stringResource(R.string.ntfy_open), url = it)) }
                    addAll(message.actions.filter { it.works })
                    message.attachment?.takeIf { isSafeLink(it.url) }?.let { add(Action(Action.VIEW, it.name.ifEmpty { stringResource(R.string.ntfy_attachment) }, url = it.url)) }
                }
                if (actions.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (action in actions) FilledTonalButton(onClick = { onAction(action) }, modifier = Modifier.heightIn(min = 40.dp), shape = MaterialTheme.shapes.medium) { Text(action.label) }
                }
            }
        }
    }
}

@Composable
private fun priorityName(priority: Int) = stringResource(
    when (priority) {
        1 -> R.string.ntfy_priority_min
        2 -> R.string.ntfy_priority_low
        4 -> R.string.ntfy_priority_high
        5 -> R.string.ntfy_priority_max
        else -> R.string.ntfy_priority_default
    },
)

/** The picture that a topic's notifications and its row in the list have. */
@Composable
internal fun IconPreference(topic: Topic, onPick: () -> Unit, onRemove: () -> Unit) {
    val picture = remember(topic.icon) { topic.picture()?.asImageBitmap() }
    Preference(
        title = stringResource(R.string.ntfy_icon), summary = stringResource(R.string.ntfy_icon_summary),
        icon = {
            if (picture != null) TopicPicture(picture)
            else Icon(painterResource(R.drawable.photo_24px), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        controls = if (picture == null) null else {
            { IconButton(onClick = onRemove) { Icon(painterResource(R.drawable.close_24px), stringResource(R.string.ntfy_icon_remove)) } }
        },
        onClick = onPick,
    )
}

private const val LARGEST_PICTURE = 20 * 1024 * 1024

private fun readIcon(context: Context, uri: Uri): String? = try {
    context.contentResolver.openInputStream(uri)?.use { source ->
        val bytes = ByteArrayOutputStream()
        val part = ByteArray(64 * 1024)
        while (bytes.size() <= LARGEST_PICTURE) {
            val count = source.read(part)
            if (count < 0) break
            bytes.write(part, 0, count)
        }
        topicIcon(bytes.toByteArray())
    }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
}

@Composable
fun NtfyTopicSettingsScreen(id: String) {
    val ntfy: Ntfy = koinInject()
    val backStack = LocalBackStack.current
    val settings by ntfy.settings.collectAsStateWithLifecycle()
    val topic = settings?.topics?.find { it.id == id } ?: return
    var login by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val icon = withContext(Dispatchers.IO) { readIcon(context, uri) }
            if (icon == null) Toast.makeText(context, R.string.ntfy_icon_unreadable, Toast.LENGTH_LONG).show()
            // Its other settings may have changed while the picture was chosen.
            else ntfy.settings.value?.topics?.find { it.id == id }?.let { ntfy.update(it.copy(icon = icon)) }
        }
    }

    PreferenceScreen(title = topic.title) {
        item {
            PreferenceCategory {
                IconPreference(topic, onPick = { pick.launch("image/*") }, onRemove = { ntfy.update(topic.copy(icon = "")) })
                TextPreference(
                    title = stringResource(R.string.ntfy_label), value = topic.label, summary = topic.title,
                    onValueChanged = { ntfy.update(topic.copy(label = it.trim())) },
                )
                Preference(title = stringResource(R.string.ntfy_address), summary = topic.id)
                Preference(
                    title = stringResource(R.string.ntfy_login),
                    summary = settings?.logins?.get(topic.server)?.let { it.user.ifEmpty { stringResource(R.string.ntfy_login_token) } } ?: stringResource(R.string.ntfy_login_none),
                    onClick = { login = true },
                )
            }
        }
        item {
            PreferenceCategory {
                SwitchPreference(
                    title = stringResource(R.string.ntfy_mute), summary = stringResource(R.string.ntfy_mute_summary), value = topic.muted,
                    onValueChanged = { ntfy.update(topic.copy(muted = it)) },
                )
                ListPreference(
                    title = stringResource(R.string.ntfy_least), value = topic.least, enabled = !topic.muted,
                    items = (Message.MIN..Message.MAX).map { priorityName(it) to it },
                    onValueChanged = { ntfy.update(topic.copy(least = it)) },
                )
            }
        }
        item {
            PreferenceCategory {
                Preference(title = stringResource(R.string.ntfy_clear), icon = R.drawable.delete_24px, onClick = { clearing = true })
                Preference(title = stringResource(R.string.ntfy_leave), icon = R.drawable.close_24px, onClick = { leaving = true })
            }
        }
    }
    if (login) TopicDialog(topic) { login = false }
    if (clearing) Confirm(stringResource(R.string.ntfy_clear), stringResource(R.string.ntfy_clear_confirm, topic.title), onDismiss = { clearing = false }) { ntfy.clear(topic) }
    if (leaving) Confirm(stringResource(R.string.ntfy_leave), stringResource(R.string.ntfy_leave_confirm, topic.title), onDismiss = { leaving = false }) {
        // Back past the page of its messages, too.
        backStack.removeAll { it == NtfyTopicSettingsRoute(id) || it == NtfyTopicRoute(id) }
        ntfy.remove(topic)
    }
}
