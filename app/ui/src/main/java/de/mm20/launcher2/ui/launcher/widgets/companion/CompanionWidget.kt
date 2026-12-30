package de.mm20.launcher2.ui.launcher.widgets.companion

import android.content.Intent
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.preferences.search.ContactSearchSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.search.contacts.ContactAvatar
import de.mm20.launcher2.ui.launcher.search.mail.MailRow
import de.mm20.launcher2.ui.launcher.search.messages.MessageRow
import de.mm20.launcher2.ui.launcher.search.notes.NoteRow
import de.mm20.launcher2.ui.launcher.search.photos.PhotoTile
import de.mm20.launcher2.ui.settings.sync.logLook
import de.mm20.launcher2.ui.theme.transparency.transparency
import de.mm20.launcher2.widgets.CompanionWidget
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import local.escale.integrations.Answer
import local.escale.integrations.AppUpdate
import local.escale.integrations.AppUpdates
import local.escale.integrations.CompanionApp
import local.escale.integrations.Integrations
import local.escale.integrations.RecentCall
import local.escale.integrations.RouterState
import local.escale.sync.FolderSync
import local.escale.sync.FolderSyncScreens
import local.escale.sync.PairStatus
import local.escale.sync.SyncFolder
import local.escale.sync.SyncStatus
import local.escale.syncthing.Syncthing
import local.escale.syncthing.SyncthingScreens
import local.escale.syncthing.SyncthingStatus
import org.koin.compose.koinInject
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun CompanionWidget(widget: CompanionWidget) {
    Column(modifier = Modifier.padding(8.dp)) {
        when (widget.kind) {
            CompanionWidget.Kind.Notes -> NotesContent()
            CompanionWidget.Kind.Month -> MonthContent()
            CompanionWidget.Kind.Sync -> SyncContent()
            CompanionWidget.Kind.Photos -> PhotosContent()
            CompanionWidget.Kind.Calls -> CallsContent()
            CompanionWidget.Kind.Messages -> MessagesContent()
            CompanionWidget.Kind.Mail -> MailContent()
            CompanionWidget.Kind.Updates -> UpdatesContent()
            CompanionWidget.Kind.Network -> NetworkContent()
            CompanionWidget.Kind.Routers -> RoutersContent()
        }
    }
}

@Composable
private fun NotesContent() {
    val integrations: Integrations = koinInject()
    val folderSync: FolderSync = koinInject()
    // Carnet hears only of its own edits; a folder sync may bring others.
    val notes by remember {
        integrations.recentNotes(5, also = folderSync.overview().map { it.lastSync }.distinctUntilChanged().drop(1))
    }.collectAsStateWithLifecycle(null)
    Header(stringResource(R.string.widget_name_recent_notes)) {
        Action(R.drawable.add_24px, stringResource(R.string.notes_quick_note), integrations.quickNote())
        OpenApp(CompanionApp.Carnet)
    }
    WhenReady(notes, CompanionApp.Carnet) { list ->
        Tile {
            if (list.isEmpty()) Hint(stringResource(R.string.notes_none))
            for (note in list) NoteRow(note, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

@Composable
private fun MonthContent() {
    val integrations: Integrations = koinInject()
    val context = LocalContext.current
    // Null follows the current month.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val answer by remember(chosen) { integrations.month(chosen) }.collectAsStateWithLifecycle(null)
    // The month before stays while the next one is read, so the card does not jump.
    var shown by remember { mutableStateOf(answer) }
    if (answer != null) shown = answer
    val month = (shown as? Answer.Ready)?.value

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = month != null, onClick = { chosen = month?.previous }) {
            Icon(painterResource(R.drawable.chevron_backward_24px), stringResource(R.string.month_previous))
        }
        TextButton(modifier = Modifier.weight(1f), onClick = { chosen = null }) {
            Text(
                month?.let { monthName(it.month) } ?: stringResource(R.string.widget_name_month),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(enabled = month != null, onClick = { chosen = month?.next }) {
            Icon(painterResource(R.drawable.chevron_forward_24px), stringResource(R.string.month_next))
        }
        Action(R.drawable.add_24px, stringResource(R.string.month_add_purchase), integrations.addPurchase())
        OpenApp(CompanionApp.Tirelire)
    }
    WhenReady(shown, CompanionApp.Tirelire) {
        val amounts = it.amounts
        val open = { context.tryStartActivity(integrations.openMonth()); Unit }
        if (amounts == null) {
            Tile(onClick = open) { Hint(stringResource(R.string.month_none)) }
            return@WhenReady
        }
        Tile(onClick = open) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Amount(R.string.month_in, amounts["in"])
                for ((key, label) in inParts) Amount(label, amounts[key], part = true)
                Amount(R.string.month_out, amounts["out"], Modifier.padding(top = 8.dp))
                for ((key, label) in outParts) Amount(label, amounts[key], part = true)
            }
        }
        Tile(color = MaterialTheme.colorScheme.primary, onClick = open) {
            Amount(
                R.string.month_free, amounts["free"], Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

private val inParts = listOf(
    "carry" to R.string.month_carry, "pay" to R.string.month_pay,
    "income" to R.string.month_income, "repayments" to R.string.month_repayments,
)
private val outParts = listOf("bills" to R.string.month_bills, "cards" to R.string.month_cards, "oneoffs" to R.string.month_oneoffs)

/** `December`, with the year when it is not this one. */
private fun monthName(month: String): String {
    val ym = YearMonth.parse(month)
    val pattern = if (ym.year == YearMonth.now().year) "LLLL" else "LLLL yyyy"
    return ym.format(DateTimeFormatter.ofPattern(pattern)).replaceFirstChar { it.uppercase() }
}

@Composable
private fun Amount(
    @StringRes label: Int,
    amount: String?,
    modifier: Modifier = Modifier,
    part: Boolean = false,
    style: TextStyle = if (part) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,
) {
    val color = if (part) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified
    Row(modifier = modifier.fillMaxWidth().padding(start = if (part) 12.dp else 0.dp, top = if (part) 2.dp else 0.dp)) {
        Text(stringResource(label), Modifier.weight(1f), style = style, color = color, maxLines = 1)
        Text(amount.orEmpty(), style = style, color = color, maxLines = 1)
    }
}

/** Folder sync and Syncthing, each under its own name when both are used. */
@Composable
private fun SyncContent() {
    val folderSync: FolderSync = koinInject()
    val syncthing: Syncthing = koinInject()
    val folders by remember { folderSync.overview() }.collectAsStateWithLifecycle(null)
    val status by syncthing.status.collectAsStateWithLifecycle(SyncthingStatus())
    // Folder sync's hint to set it up stays when there is nothing else to show.
    val withFolders = folders?.folders?.isNotEmpty() == true || !status.enabled
    val both = withFolders && status.enabled
    Header(stringResource(R.string.widget_name_sync)) {
        if (!both && withFolders) FolderSyncActions(folders)
        if (!both && status.enabled) SyncthingActions(status)
    }
    if (withFolders) {
        if (both) SubHeader(stringResource(R.string.sync_name)) { FolderSyncActions(folders) }
        FolderSyncList(folders)
    }
    if (status.enabled) {
        if (both) SubHeader(stringResource(R.string.syncthing_name)) { SyncthingActions(status) }
        SyncthingList(status)
    }
}

@Composable
private fun FolderSyncActions(status: SyncStatus?) {
    val folderSync: FolderSync = koinInject()
    val context = LocalContext.current
    IconButton(
        enabled = status != null && status.account && status.folders.isNotEmpty() && !status.busy && status.online,
        onClick = { folderSync.syncAll() },
    ) { Icon(painterResource(R.drawable.sync_24px), stringResource(R.string.sync_now)) }
    IconButton(onClick = { context.tryStartActivity(FolderSyncScreens.intent(context)) }) {
        Icon(painterResource(R.drawable.settings_24px), stringResource(R.string.sync_name))
    }
}

@Composable
private fun FolderSyncList(status: SyncStatus?) {
    val context = LocalContext.current
    status ?: return
    if (!status.account || status.folders.isEmpty()) {
        Tile(onClick = { context.tryStartActivity(FolderSyncScreens.intent(context)) }) {
            Hint(stringResource(if (!status.account) R.string.sync_account_missing else R.string.sync_no_folders))
        }
        return
    }
    Tile {
        for (folder in status.folders) FolderRow(folder, status.online) { context.tryStartActivity(FolderSyncScreens.intent(context, folder.name)) }
    }
    val folderSync: FolderSync = koinInject()
    val recent by remember { folderSync.journal.recentFiles(3) }.collectAsStateWithLifecycle(emptyList())
    if (recent.isNotEmpty()) Tile(onClick = { context.tryStartActivity(FolderSyncScreens.activity(context)) }) {
        for (entry in recent) {
            val (icon, verb) = logLook(entry)
            SyncedFileRow(icon, entry.path, stringResource(verb), entry.time)
        }
    }
}

/** A file that was synced lately; the tile around it opens the whole activity. */
@Composable
private fun SyncedFileRow(@DrawableRes icon: Int, path: String, detail: String, time: Long) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(path.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL).toString(),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
    }
}

@Composable
private fun SyncthingActions(status: SyncthingStatus) {
    val syncthing: Syncthing = koinInject()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    IconButton(onClick = { scope.launch { syncthing.setPaused(!status.paused) } }) {
        if (status.paused) Icon(painterResource(R.drawable.play_arrow_24px), stringResource(R.string.syncthing_widget_resume))
        else Icon(painterResource(R.drawable.pause_24px), stringResource(R.string.syncthing_widget_pause))
    }
    IconButton(
        enabled = status.running && status.folders.none { it.busy },
        onClick = { scope.launch { syncthing.syncNow() } },
    ) { Icon(painterResource(R.drawable.sync_24px), stringResource(R.string.sync_now)) }
    IconButton(onClick = { context.tryStartActivity(SyncthingScreens.intent(context)) }) {
        Icon(painterResource(R.drawable.settings_24px), stringResource(R.string.syncthing_name))
    }
}

@Composable
private fun SyncthingList(status: SyncthingStatus) {
    val context = LocalContext.current
    val open = { context.tryStartActivity(SyncthingScreens.intent(context)); Unit }
    if (!status.running) {
        Tile(onClick = open) { Hint(stringResource(if (status.paused) R.string.syncthing_widget_paused else R.string.syncthing_widget_not_running)) }
        return
    }
    Tile {
        if (status.folders.isEmpty()) Hint(stringResource(R.string.sync_no_folders))
        for (folder in status.folders) SyncthingFolderRow(folder, open)
    }
    if (status.devices.isNotEmpty()) Tile {
        for (device in status.devices) SyncthingDeviceRow(device, open)
    }
    if (status.recent.isNotEmpty()) Tile(onClick = { context.tryStartActivity(SyncthingScreens.intent(context, SyncthingScreens.ROUTE_CHANGES)) }) {
        for (file in status.recent) SyncedFileRow(R.drawable.draft_24px, file.path, file.folder, file.time)
    }
}

@Composable
private fun SyncthingFolderRow(folder: SyncthingStatus.FolderInfo, onClick: () -> Unit) {
    val trouble = folder.failed
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(
                painterResource(
                    when {
                        trouble -> R.drawable.sync_problem_24px
                        folder.state == "paused" -> R.drawable.pause_24px
                        folder.busy -> R.drawable.sync_24px
                        else -> R.drawable.check_circle_24px
                    }
                ),
                contentDescription = null,
                tint = if (trouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f)) {
                Text(folder.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    syncthingFolderState(folder),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (trouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (folder.state == "syncing") LinearProgressIndicator(
            progress = { folder.completion / 100f },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

@Composable
private fun syncthingFolderState(folder: SyncthingStatus.FolderInfo): String = when {
    folder.state == "paused" -> stringResource(R.string.sync_paused)
    folder.failed -> folder.error.ifEmpty { stringResource(R.string.sync_needs_attention, folder.name) }
    folder.state == "syncing" -> stringResource(R.string.syncthing_widget_syncing, folder.completion)
    folder.busy -> stringResource(R.string.sync_checking)
    folder.lastSync == 0L -> stringResource(R.string.sync_up_to_date)
    System.currentTimeMillis() - folder.lastSync < DateUtils.MINUTE_IN_MILLIS -> stringResource(R.string.sync_just_now)
    else -> stringResource(R.string.sync_up_to_date_since, DateUtils.getRelativeTimeSpanString(folder.lastSync).toString())
}

@Composable
private fun SyncthingDeviceRow(device: SyncthingStatus.DeviceInfo, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            painterResource(if (device.connected) R.drawable.link_24px else R.drawable.link_off_24px),
            contentDescription = null,
            tint = if (device.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(device.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                !device.connected -> stringResource(R.string.syncthing_widget_disconnected)
                device.completion < 100 -> stringResource(R.string.syncthing_widget_syncing, device.completion)
                else -> stringResource(R.string.sync_up_to_date)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun FolderRow(folder: SyncFolder, online: Boolean, onClick: () -> Unit) {
    val trouble = folder.failed || folder.conflicts > 0
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(
                painterResource(
                    when {
                        trouble -> R.drawable.sync_problem_24px
                        folder.busy -> R.drawable.sync_24px
                        else -> R.drawable.check_circle_24px
                    }
                ),
                contentDescription = null,
                tint = if (trouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f)) {
                Text(folder.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    folderState(folder, online),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (trouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (folder.state == PairStatus.State.Syncing && folder.total > 0) LinearProgressIndicator(
            progress = { folder.done.toFloat() / folder.total },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

@Composable
private fun folderState(folder: SyncFolder, online: Boolean): String = when {
    folder.state == PairStatus.State.Paused -> stringResource(R.string.sync_paused)
    folder.state == PairStatus.State.Listing -> stringResource(R.string.sync_checking)
    folder.state == PairStatus.State.Syncing -> stringResource(R.string.sync_progress, folder.done, folder.total)
    folder.state == PairStatus.State.Stopped -> stringResource(R.string.sync_stopped)
    folder.state == PairStatus.State.Error -> folder.error
    folder.conflicts > 0 -> pluralStringResource(R.plurals.sync_conflicts, folder.conflicts, folder.conflicts)
    !online || folder.state == PairStatus.State.Offline -> stringResource(R.string.sync_offline)
    folder.lastSync == 0L -> stringResource(R.string.sync_up_to_date)
    System.currentTimeMillis() - folder.lastSync < DateUtils.MINUTE_IN_MILLIS -> stringResource(R.string.sync_just_now)
    else -> stringResource(R.string.sync_up_to_date_since, DateUtils.getRelativeTimeSpanString(folder.lastSync).toString())
}

@Composable
private fun PhotosContent() {
    val integrations: Integrations = koinInject()
    val photos by remember { integrations.recentPhotos(PHOTO_COLUMNS * 2) }.collectAsStateWithLifecycle(null)
    Header(stringResource(R.string.widget_name_recent_photos)) { OpenApp(CompanionApp.Gallery) }
    WhenReady(photos, CompanionApp.Gallery) { shown ->
        if (shown.photos.isEmpty()) {
            Tile { Hint(stringResource(if (shown.locked) R.string.photos_locked else R.string.photos_none)) }
            return@WhenReady
        }
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in shown.photos.chunked(PHOTO_COLUMNS)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (photo in row) PhotoTile(photo, Modifier.weight(1f).aspectRatio(1f))
                repeat(PHOTO_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private const val PHOTO_COLUMNS = 4

@Composable
private fun CallsContent() {
    val integrations: Integrations = koinInject()
    val context = LocalContext.current
    val answer by remember { integrations.recentCalls(5) }.collectAsStateWithLifecycle(null)
    val callOnTap by koinInject<ContactSearchSettings>().callOnTap.collectAsStateWithLifecycle(false)
    fun call(number: String) {
        // Nobody to call back when the number was hidden
        context.tryStartActivity(if (number.isEmpty()) integrations.open(CompanionApp.Phone) else integrations.call(number, now = callOnTap))
    }
    Header(stringResource(R.string.widget_name_calls)) {
        Action(R.drawable.dialpad_24px, stringResource(R.string.calls_dialpad), integrations.dialpad())
        OpenApp(CompanionApp.Phone)
    }
    WhenReady(answer, CompanionApp.Phone) { calls ->
        if (calls.favorites.isNotEmpty()) LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(calls.favorites) { favorite ->
                Column(
                    Modifier.width(72.dp).clip(MaterialTheme.shapes.small).clickable { call(favorite.number) }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ContactAvatar(favorite.name, Modifier.size(48.dp), favorite.photo)
                    Text(
                        favorite.name.substringBefore(' '),
                        Modifier.padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Tile {
            if (calls.recent.isEmpty()) Hint(stringResource(R.string.calls_none))
            for (recent in calls.recent) CallRow(recent) { call(recent.number) }
        }
    }
}

@Composable
private fun CallRow(call: RecentCall, onClick: () -> Unit) {
    val missed = call.kind == RecentCall.Kind.Missed
    val name = call.name.ifEmpty { call.number }.ifEmpty { stringResource(R.string.calls_unknown) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            painterResource(
                when (call.kind) {
                    RecentCall.Kind.Incoming -> R.drawable.call_received_24px
                    RecentCall.Kind.Outgoing -> R.drawable.call_made_24px
                    RecentCall.Kind.Missed -> R.drawable.call_missed_24px
                }
            ),
            stringResource(
                when (call.kind) {
                    RecentCall.Kind.Incoming -> R.string.calls_incoming
                    RecentCall.Kind.Outgoing -> R.string.calls_outgoing
                    RecentCall.Kind.Missed -> R.string.calls_missed
                }
            ),
            tint = when (call.kind) {
                RecentCall.Kind.Incoming -> MaterialTheme.colorScheme.tertiary
                RecentCall.Kind.Outgoing -> MaterialTheme.colorScheme.primary
                RecentCall.Kind.Missed -> MaterialTheme.colorScheme.error
            },
        )
        Text(
            if (call.count > 1) "$name (${call.count})" else name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            DateUtils.getRelativeTimeSpanString(call.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL).toString(),
            style = MaterialTheme.typography.bodySmall,
            color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun MessagesContent() {
    val integrations: Integrations = koinInject()
    val answer by remember { integrations.recentConversations(4) }.collectAsStateWithLifecycle(null)
    val unread = (answer as? Answer.Ready)?.value?.unread ?: 0
    val name = stringResource(R.string.widget_name_messages)
    Header(if (unread > 0) pluralStringResource(R.plurals.messages_unread, unread, name, unread) else name) {
        Action(R.drawable.add_24px, stringResource(R.string.messages_new), integrations.newMessage())
        OpenApp(CompanionApp.Messages)
    }
    WhenReady(answer, CompanionApp.Messages) { conversations ->
        Tile {
            if (conversations.recent.isEmpty()) Hint(stringResource(R.string.messages_none))
            for (conversation in conversations.recent) MessageRow(conversation)
        }
    }
}

@Composable
private fun MailContent() {
    val integrations: Integrations = koinInject()
    val answer by remember { integrations.recentMail(4) }.collectAsStateWithLifecycle(null)
    val unread = (answer as? Answer.Ready)?.value?.unread ?: 0
    val name = stringResource(R.string.widget_name_mail)
    Header(if (unread > 0) pluralStringResource(R.plurals.mail_unread, unread, name, unread) else name) {
        Action(R.drawable.edit_24px, stringResource(R.string.mail_new), integrations.newMail())
        OpenApp(CompanionApp.Courrier)
    }
    WhenReady(answer, CompanionApp.Courrier) { mail ->
        Tile {
            if (mail.recent.isEmpty()) Hint(stringResource(R.string.mail_none))
            for (item in mail.recent) MailRow(item)
        }
    }
}

@Composable
private fun UpdatesContent() {
    val integrations: Integrations = koinInject()
    val answer by remember { integrations.appUpdates(4) }.collectAsStateWithLifecycle(null)
    Header(stringResource(R.string.widget_name_updates)) { OpenApp(CompanionApp.Store) }
    val context = LocalContext.current
    WhenReady(answer, CompanionApp.Store) { updates ->
        UpdatesTile(updates, { context.tryStartActivity(integrations.openInStore(it)) }, { context.tryStartActivity(integrations.openUpdates()) })
    }
}

/** The apps with an update; a tap opens one in Store, and the line for those left out opens the list. */
@Composable
internal fun UpdatesTile(updates: AppUpdates, onOpen: (AppUpdate) -> Unit, onMore: () -> Unit) = Tile {
    if (updates.some.isEmpty()) Hint(stringResource(R.string.updates_none))
    for (update in updates.some) Row(
        Modifier.fillMaxWidth().clickable { onOpen(update) }.padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(update.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(update.version, Modifier.widthIn(max = 140.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val left = updates.count - updates.some.size
    if (left > 0) Text(
        pluralStringResource(R.plurals.updates_more, left, left),
        Modifier.fillMaxWidth().clickable(onClick = onMore).padding(horizontal = 12.dp, vertical = 10.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun RoutersContent() {
    val integrations: Integrations = koinInject()
    val answer by remember { integrations.routers() }.collectAsStateWithLifecycle(null)
    Header(stringResource(R.string.widget_name_routers)) { OpenApp(CompanionApp.Router) }
    val context = LocalContext.current
    WhenReady(answer, CompanionApp.Router) { routers ->
        RoutersTile(routers) { context.tryStartActivity(integrations.openRouter(it)) }
    }
}

/** The saved routers and how they are; a tap opens one in Router. */
@Composable
internal fun RoutersTile(routers: List<RouterState>, onOpen: (RouterState) -> Unit) = Tile {
    for (router in routers) {
        val trouble = !router.reachable || router.internet == false
        Row(
            Modifier.fillMaxWidth().clickable { onOpen(router) }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                painterResource(R.drawable.router_24px), contentDescription = null,
                tint = if (trouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    router.name.ifEmpty { stringResource(R.string.routers_unnamed) },
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    routerState(router),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (trouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun routerState(router: RouterState): String {
    fun ago(time: Long) = DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    if (!router.reachable) {
        return if (router.time == 0L) stringResource(R.string.routers_away) else stringResource(R.string.routers_away_since, ago(router.time))
    }
    return listOfNotNull(
        router.internet?.let { stringResource(if (it) R.string.routers_online else R.string.routers_offline) },
        router.clients?.let { pluralStringResource(R.plurals.routers_clients, it, it) },
        router.started?.let { stringResource(R.string.routers_started, ago(it)) },
    ).joinToString(" · ").ifEmpty { stringResource(R.string.routers_reachable) }
}

// The parts they share.

@Composable
internal fun Header(title: String, actions: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

/** The name of one app's part of a widget, with its own actions. */
@Composable
private fun SubHeader(title: String, actions: @Composable () -> Unit) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        actions()
    }
}

@Composable
private fun Action(@DrawableRes icon: Int, label: String, intent: Intent) {
    val context = LocalContext.current
    IconButton(onClick = { context.tryStartActivity(intent) }) { Icon(painterResource(icon), label) }
}

@Composable
private fun OpenApp(app: CompanionApp) =
    Action(R.drawable.open_in_new_24px, stringResource(R.string.companion_open, app.name), koinInject<Integrations>().open(app))

@Composable
internal fun Tile(
    color: Color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = MaterialTheme.transparency.surface),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    val shape = MaterialTheme.shapes.small
    if (onClick == null) Surface(modifier, shape, color) { Column { content() } }
    else Surface(onClick, modifier, shape = shape, color = color) { Column { content() } }
}

@Composable
internal fun Hint(text: String) = Text(
    text,
    modifier = Modifier.fillMaxWidth().padding(16.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
)

/** Shows [content] once the app has answered, or what is in the way. */
@Composable
private fun <T> WhenReady(answer: Answer<T>?, app: CompanionApp, content: @Composable (T) -> Unit) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    when (answer) {
        null -> {}
        is Answer.Ready -> content(answer.value)
        Answer.Missing -> Tile { Hint(stringResource(R.string.companion_missing, app.name)) }
        Answer.Silent -> Tile(onClick = { context.tryStartActivity(integrations.open(app)) }) { Hint(stringResource(R.string.companion_silent, app.name)) }
        Answer.SetUp -> Tile(onClick = { context.tryStartActivity(integrations.open(app)) }) { Hint(stringResource(R.string.companion_set_up, app.name)) }
    }
}
