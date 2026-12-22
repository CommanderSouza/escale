package de.mm20.launcher2.ui.settings.dav

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.WorkDialog
import de.mm20.launcher2.ui.component.WorkField
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import local.escale.dav.DavAccount
import local.escale.dav.DavRepository
import local.escale.dav.text
import org.koin.compose.koinInject

@Composable
internal fun AddAccountDialog(dav: DavRepository, onDismiss: () -> Unit, onAdded: (String) -> Unit) {
    val context = LocalContext.current
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    WorkDialog(
        title = stringResource(R.string.dav_add_account),
        ready = server.isNotBlank() && user.isNotBlank() && password.isNotEmpty(),
        address = server,
        onDismiss = onDismiss,
        work = {
            when (val result = dav.addAccount(server, user.trim(), password)) {
                is DavRepository.AddResult.Added -> null.also { onAdded(result.id) }
                is DavRepository.AddResult.Failed -> result.problem.text(context)
            }
        },
    ) { enabled ->
        WorkField(server, { server = it }, R.string.dav_server, enabled, KeyboardType.Uri, placeholder = R.string.dav_server_hint)
        WorkField(user, { user = it }, R.string.dav_user, enabled, KeyboardType.Email)
        WorkField(password, { password = it }, R.string.dav_password, enabled, KeyboardType.Password, hint = R.string.dav_password_hint)
    }
}

@Composable
internal fun PasswordDialog(dav: DavRepository, account: DavAccount, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    WorkDialog(
        title = stringResource(R.string.dav_change_password), ready = password.isNotEmpty(), address = account.url, onDismiss = onDismiss,
        work = { dav.setPassword(account.id, password).also { if (it == null) onDismiss() }?.text(context) },
    ) { enabled ->
        WorkField(password, { password = it }, R.string.dav_password, enabled, KeyboardType.Password, hint = R.string.dav_password_hint)
    }
}

/** Asks for the address first, then for the name and the color, starting with the calendar's own. */
@Composable
internal fun SubscribeDialog(dav: DavRepository, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var address by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<DavRepository.Preview?>(null) }
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(COLORS.first()) }
    WorkDialog(
        title = stringResource(R.string.dav_add_subscription),
        ready = if (found == null) address.isNotBlank() else name.isNotBlank(),
        address = address,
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
                (result.exceptionOrNull() as? DavRepository.ProblemException)?.problem?.text(context)
            }
        },
    ) { enabled ->
        WorkField(address, { address = it }, R.string.dav_address, enabled && found == null, KeyboardType.Uri)
        if (found != null) {
            WorkField(name, { name = it }, R.string.dav_calendar_name, enabled, KeyboardType.Text)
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

private val COLORS = listOf(0xFF4C6FBF, 0xFF00897B, 0xFF43A047, 0xFFF9A825, 0xFFEF6C00, 0xFFD84343, 0xFFD81B60, 0xFF8E44AD, 0xFF6D7B87).map { it.toInt() }

@Composable
private fun Colors(selected: Int, onSelect: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (color in (listOf(selected) + COLORS).distinct().sortedBy { COLORS.indexOf(it) }) Box(Modifier.size(36.dp).clip(CircleShape).clickable { onSelect(color) }, Alignment.Center) {
        Dot(color, Modifier.size(36.dp))
        if (color == selected) Icon(painterResource(R.drawable.check_24px), null, tint = Color.White)
    }
}
