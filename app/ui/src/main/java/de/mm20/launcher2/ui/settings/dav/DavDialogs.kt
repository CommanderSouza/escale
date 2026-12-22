package de.mm20.launcher2.ui.settings.dav

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.coroutines.launch
import local.escale.dav.DavAccount
import local.escale.dav.DavRepository
import local.escale.dav.Problem
import local.escale.dav.text
import org.koin.compose.koinInject

@Composable
internal fun AddAccountDialog(dav: DavRepository, onDismiss: () -> Unit, onAdded: (String) -> Unit) {
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    WorkDialog(
        title = stringResource(R.string.dav_add_account),
        ready = server.isNotBlank() && user.isNotBlank() && password.isNotEmpty(),
        onDismiss = onDismiss,
        work = {
            when (val result = dav.addAccount(server, user.trim(), password)) {
                is DavRepository.AddResult.Added -> null.also { onAdded(result.id) }
                is DavRepository.AddResult.Failed -> result.problem
            }
        },
    ) { enabled ->
        Field(server, { server = it }, R.string.dav_server, enabled, KeyboardType.Uri, placeholder = R.string.dav_server_hint)
        Field(user, { user = it }, R.string.dav_user, enabled, KeyboardType.Email)
        Field(password, { password = it }, R.string.dav_password, enabled, KeyboardType.Password, hint = R.string.dav_password_hint)
    }
}

@Composable
internal fun PasswordDialog(dav: DavRepository, account: DavAccount, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    WorkDialog(
        title = stringResource(R.string.dav_change_password), ready = password.isNotEmpty(), onDismiss = onDismiss,
        work = { dav.setPassword(account.id, password).also { if (it == null) onDismiss() } },
    ) { enabled ->
        Field(password, { password = it }, R.string.dav_password, enabled, KeyboardType.Password, hint = R.string.dav_password_hint)
    }
}

/** Asks for the address first, then for the name and the color, starting with the calendar's own. */
@Composable
internal fun SubscribeDialog(dav: DavRepository, onDismiss: () -> Unit) {
    var address by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<DavRepository.Preview?>(null) }
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(COLORS.first()) }
    WorkDialog(
        title = stringResource(R.string.dav_add_subscription),
        ready = if (found == null) address.isNotBlank() else name.isNotBlank(),
        onDismiss = onDismiss,
        work = {
            val preview = found
            if (preview != null) {
                dav.addSubscription(preview.url, name.trim(), color)
                onDismiss()
                null
            } else {
                val result = dav.preview(address)
                result.getOrNull()?.let {
                    name = it.name.orEmpty()
                    color = it.color ?: COLORS.first()
                    found = it
                }
                (result.exceptionOrNull() as? DavRepository.ProblemException)?.problem
            }
        },
    ) { enabled ->
        Field(address, { address = it }, R.string.dav_address, enabled && found == null, KeyboardType.Uri)
        if (found != null) {
            Field(name, { name = it }, R.string.dav_calendar_name, enabled, KeyboardType.Text)
            Colors(color) { color = it }
        }
    }
}

@Composable
fun CalendarSubscriptionScreen(id: String) {
    val backStack = LocalBackStack.current
    val dav: DavRepository = koinInject()
    val state by dav.state.collectAsStateWithLifecycle()
    val syncing by dav.syncing.collectAsStateWithLifecycle()
    val subscription = state?.subscriptions?.find { it.id == id } ?: return
    var removing by remember { mutableStateOf(false) }

    fun change(name: String = subscription.name, color: Int = subscription.color, reminders: Boolean = subscription.reminders) =
        dav.changeSubscription(id, name, color, reminders)

    PreferenceScreen(title = subscription.name) {
        item { PermissionBanner(listOf(local.escale.dav.CollectionKind.Calendar)) }
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.dav_sync_now), summary = status(id in syncing, subscription.synced, subscription.problem) ?: stringResource(R.string.dav_never),
                    icon = if (subscription.problem != null) R.drawable.sync_problem_24px else R.drawable.sync_24px,
                    enabled = id !in syncing, onClick = { dav.syncNow(id) },
                )
            }
        }
        item {
            PreferenceCategory {
                TextPreference(title = stringResource(R.string.dav_calendar_name), value = subscription.name, onValueChanged = { if (it.isNotBlank()) change(name = it.trim()) })
                Preference(
                    title = { Text(stringResource(R.string.dav_color)) },
                    summary = { Colors(subscription.color) { change(color = it) } },
                )
                SwitchPreference(
                    title = stringResource(R.string.dav_reminders), summary = stringResource(R.string.dav_reminders_summary),
                    value = subscription.reminders, onValueChanged = { change(reminders = it) },
                )
                Preference(title = stringResource(R.string.dav_address), summary = subscription.url)
                Preference(title = stringResource(R.string.dav_unsubscribe), icon = R.drawable.delete_24px, onClick = { removing = true })
            }
        }
    }
    if (removing) Confirm(stringResource(R.string.dav_unsubscribe), stringResource(R.string.dav_unsubscribe_confirm, subscription.name), onDismiss = { removing = false }) {
        backStack.removeLastOrNull()
        dav.removeSubscription(id)
    }
}

/** A dialog whose OK takes a while and may fail: [work] answers with the problem, or null when it went well. */
@Composable
private fun WorkDialog(title: String, ready: Boolean, onDismiss: () -> Unit, work: suspend () -> Problem?, fields: @Composable (enabled: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Problem?>(null) }
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fields(!working)
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let { Text(it.text(context), color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = ready && !working, onClick = {
                working = true
                problem = null
                scope.launch {
                    try {
                        problem = work()
                    } finally {
                        working = false
                    }
                }
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: Int, enabled: Boolean, type: KeyboardType, placeholder: Int? = null, hint: Int? = null) =
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(stringResource(label)) }, enabled = enabled, singleLine = true,
        placeholder = placeholder?.let { { Text(stringResource(it)) } },
        supportingText = hint?.let { { Text(stringResource(it)) } },
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = type, imeAction = ImeAction.Next, autoCorrectEnabled = type == KeyboardType.Text,
            capitalization = if (type == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
        ),
    )

private val COLORS = listOf(0xFF4C6FBF, 0xFF00897B, 0xFF43A047, 0xFFF9A825, 0xFFEF6C00, 0xFFD84343, 0xFFD81B60, 0xFF8E44AD, 0xFF6D7B87).map { it.toInt() }

@Composable
private fun Colors(selected: Int, onSelect: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (color in (listOf(selected) + COLORS).distinct().sortedBy { COLORS.indexOf(it) }) Box(Modifier.size(36.dp).clip(CircleShape).clickable { onSelect(color) }, Alignment.Center) {
        Dot(color, Modifier.size(36.dp))
        if (color == selected) Icon(painterResource(R.drawable.check_24px), null, tint = Color.White)
    }
}
