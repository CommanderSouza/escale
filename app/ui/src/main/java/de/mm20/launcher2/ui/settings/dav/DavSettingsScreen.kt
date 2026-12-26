package de.mm20.launcher2.ui.settings.dav

import android.content.Intent
import android.content.pm.PackageManager
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.permissions.PermissionsManager
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.MissingPermissionBanner
import de.mm20.launcher2.ui.component.preferences.CheckboxPreference
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.ListPreferenceItem
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.ktx.harmonized
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.settings.feed.Confirm
import kotlinx.serialization.Serializable
import local.escale.dav.CollectionKind
import local.escale.dav.ContactGroups
import local.escale.dav.DavCollection
import local.escale.dav.DavRepository
import local.escale.dav.DavState
import local.escale.dav.Problem
import local.escale.dav.text
import org.koin.compose.koinInject

@Serializable
data object DavSettingsRoute : NavKey

@Serializable
data class DavAccountRoute(val id: String) : NavKey

@Serializable
data class CalendarSubscriptionRoute(val id: String) : NavKey

private const val HELP = "https://github.com/CommanderSouza/escale/blob/main/docs/user-guide/integrations/calendars-contacts.md"

/** The accounts, the subscriptions and when they sync. */
@Composable
fun DavSettingsScreen() {
    val backStack = LocalBackStack.current
    val dav: DavRepository = koinInject()
    val state = dav.state.collectAsStateWithLifecycle().value ?: DavState()
    val syncing by dav.syncing.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var subscribing by remember { mutableStateOf(false) }

    PreferenceScreen(title = stringResource(R.string.dav_name), helpUrl = HELP) {
        item { PermissionBanner(CollectionKind.entries.filter { kind ->
            // Not everyone has tasks, but nearly everyone calendars and contacts.
            if (kind == CollectionKind.TaskList) state.accounts.any { it.taskLists.any { list -> list.sync } } else state.accounts.isNotEmpty()
        }) }
        item {
            PreferenceCategory(stringResource(R.string.dav_accounts)) {
                for (account in state.accounts) Preference(
                    title = account.name,
                    summary = status(account.id in syncing, account.synced, account.anyProblem)
                        ?: if (account.collections.none { it.sync }) stringResource(R.string.dav_choose) else null,
                    icon = if (account.anyProblem != null) R.drawable.sync_problem_24px else R.drawable.person_24px,
                    onClick = { backStack.add(DavAccountRoute(account.id)) },
                )
                Preference(
                    title = stringResource(R.string.dav_add_account), summary = stringResource(R.string.dav_add_account_summary),
                    icon = R.drawable.add_24px, onClick = { adding = true },
                )
            }
        }
        item {
            PreferenceCategory(stringResource(R.string.dav_subscriptions)) {
                for (subscription in state.subscriptions) Preference(
                    title = subscription.name,
                    summary = status(subscription.id in syncing, subscription.synced, subscription.problem),
                    icon = { Dot(subscription.color) },
                    onClick = { backStack.add(CalendarSubscriptionRoute(subscription.id)) },
                )
                Preference(
                    title = stringResource(R.string.dav_add_subscription), summary = stringResource(R.string.dav_add_subscription_summary),
                    icon = R.drawable.add_24px, onClick = { subscribing = true },
                )
            }
        }
        if (state.accounts.isNotEmpty() || state.subscriptions.isNotEmpty()) item {
            PreferenceCategory(stringResource(R.string.dav_sync)) {
                Preference(title = stringResource(R.string.dav_sync_now), icon = R.drawable.sync_24px, enabled = syncing.isEmpty(), onClick = { dav.syncNow() })
                val intervals = INTERVALS.map { ListPreferenceItem(pluralStringResource(R.plurals.dav_every_hours, it, it), it) }
                ListPreference(
                    title = stringResource(R.string.dav_interval), items = intervals, value = state.every,
                    summary = stringResource(R.string.dav_interval_summary, pluralStringResource(R.plurals.dav_every_hours, state.every, state.every)),
                    onValueChanged = { dav.setInterval(it) },
                )
                SwitchPreference(
                    title = stringResource(R.string.dav_unmetered), summary = stringResource(R.string.dav_unmetered_summary),
                    value = state.unmeteredOnly, onValueChanged = { dav.setUnmeteredOnly(it) },
                )
            }
        }
    }
    if (adding) AddAccountDialog(dav, onDismiss = { adding = false }) {
        adding = false
        backStack.add(DavAccountRoute(it))
    }
    if (subscribing) SubscribeDialog(dav) { subscribing = false }
}

private val INTERVALS = listOf(1, 2, 4, 12, 24)
private val PAST_DAYS = listOf(30, 90, 365, null)

@Composable
fun DavAccountScreen(id: String) {
    val backStack = LocalBackStack.current
    val dav: DavRepository = koinInject()
    val state by dav.state.collectAsStateWithLifecycle()
    val syncing by dav.syncing.collectAsStateWithLifecycle()
    val account = state?.accounts?.find { it.id == id } ?: return
    var removing by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }

    PreferenceScreen(title = account.name, helpUrl = HELP) {
        item { PermissionBanner(account.collections.filter { it.sync }.map { it.kind }.distinct()) }
        item {
            PreferenceCategory {
                Preference(
                    title = stringResource(R.string.dav_sync_now), summary = status(id in syncing, account.synced, account.problem) ?: stringResource(R.string.dav_never),
                    icon = if (account.problem != null) R.drawable.sync_problem_24px else R.drawable.sync_24px,
                    enabled = id !in syncing, onClick = { dav.syncNow(id) },
                )
            }
        }
        for ((title, collections) in listOf(
            R.string.dav_calendars to account.calendars, R.string.dav_address_books to account.addressBooks, R.string.dav_task_lists to account.taskLists,
        )) {
            if (collections.isNotEmpty()) item {
                PreferenceCategory(stringResource(title)) {
                    if (title == R.string.dav_task_lists) TasksAppPreference()
                    for (collection in collections) CollectionPreference(collection) { on ->
                        val chosen = account.collections.filter { it.sync }.map { it.key }.toSet()
                        dav.setCollections(id, if (on) chosen + collection.key else chosen - collection.key)
                    }
                }
            }
        }
        if (account.collections.isEmpty()) item { PreferenceCategory { Preference(title = stringResource(R.string.dav_none)) } }
        item {
            PreferenceCategory {
                if (account.calendars.isNotEmpty()) ListPreference(
                    title = stringResource(R.string.dav_past), value = account.pastDays,
                    items = PAST_DAYS.map { days ->
                        ListPreferenceItem(if (days == null) stringResource(R.string.dav_past_all) else pluralStringResource(R.plurals.dav_past_days, days, days), days)
                    },
                    onValueChanged = { dav.setPastDays(id, it) },
                )
                if (account.addressBooks.isNotEmpty()) ListPreference(
                    title = stringResource(R.string.dav_groups), value = account.groups,
                    items = listOf(
                        ListPreferenceItem(stringResource(R.string.dav_groups_categories), ContactGroups.Categories),
                        ListPreferenceItem(stringResource(R.string.dav_groups_cards), ContactGroups.Cards),
                    ),
                    onValueChanged = { dav.setGroups(id, it) },
                )
                Preference(title = stringResource(R.string.dav_change_password), summary = "${account.user} · ${account.url}", icon = R.drawable.lock_24px, onClick = { changing = true })
                Preference(title = stringResource(R.string.dav_remove_account), icon = R.drawable.delete_24px, onClick = { removing = true })
            }
        }
    }
    if (changing) PasswordDialog(dav, account) { changing = false }
    if (removing) Confirm(stringResource(R.string.dav_remove_account), stringResource(R.string.dav_remove_account_confirm, account.name), onDismiss = { removing = false }) {
        backStack.removeLastOrNull()
        dav.removeAccount(id)
    }
}

/** Shows where to get the app that keeps the tasks, while it is not there. */
@Composable
private fun TasksAppPreference() {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(!DavRepository.hasTasksApp(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { missing = !DavRepository.hasTasksApp(context) }
    if (missing) Preference(
        title = stringResource(R.string.dav_tasks_app), summary = stringResource(R.string.dav_tasks_app_summary), icon = R.drawable.info_24px,
        onClick = { context.tryStartActivity(Intent(Intent.ACTION_VIEW, "market://details?id=org.tasks".toUri())) },
    )
}

@Composable
private fun CollectionPreference(collection: DavCollection, onChange: (Boolean) -> Unit) {
    val summary = listOfNotNull(
        stringResource(R.string.dav_read_only).takeIf { collection.readOnly },
        collection.problem?.takeIf { collection.sync && it.kind != Problem.Kind.Permission }?.text(LocalContext.current),
    ).joinToString(" · ").ifEmpty { null }
    if (collection.kind == CollectionKind.Calendar) CheckboxPreference(
        title = collection.name, icon = { Dot(collection.color ?: local.escale.dav.DEFAULT_COLOR) }, summary = summary, value = collection.sync, onValueChanged = onChange,
    ) else CheckboxPreference(
        title = collection.name, icon = if (collection.kind == CollectionKind.TaskList) R.drawable.task_alt_24px else R.drawable.group_24px, summary = summary, value = collection.sync, onValueChanged = onChange,
    )
}

@Composable
internal fun Dot(color: Int, modifier: Modifier = Modifier) = Box(modifier.size(24.dp).clip(CircleShape).background(color.harmonized()))

/** What an account or subscription is doing, or what went wrong. Null when it never synced. */
@Composable
internal fun status(syncing: Boolean, synced: Long, problem: Problem?): String? = when {
    syncing -> stringResource(R.string.dav_syncing)
    problem != null -> problem.text(LocalContext.current)
    System.currentTimeMillis() - synced < DateUtils.MINUTE_IN_MILLIS -> stringResource(R.string.dav_synced_now)
    synced > 0 -> stringResource(
        R.string.dav_synced,
        DateUtils.getRelativeTimeSpanString(synced, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() },
    )
    else -> null
}

/** Asks for what syncing [kinds] needs, when something is missing. */
@Composable
internal fun PermissionBanner(kinds: List<CollectionKind>) {
    val context = LocalContext.current
    val dav: DavRepository = koinInject()
    val permissions: PermissionsManager = koinInject()
    // Without Tasks.org, Android does not know its permissions.
    val needed = kinds.filter { it != CollectionKind.TaskList || DavRepository.hasTasksApp(context) }.flatMap { DavRepository.permissions(it) }
    fun missing() = needed.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    var missing by remember(needed) { mutableStateOf(missing()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { missing = missing() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        missing = missing()
        // The rest of the launcher shows calendars and contacts too.
        permissions.onResume()
        if (!missing) dav.syncNow()
    }
    if (missing) MissingPermissionBanner(text = stringResource(R.string.dav_permission), onClick = { ask.launch(needed.toTypedArray()) })
}
