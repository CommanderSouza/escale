// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.location.Location
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.provider.CalendarContract
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.location.LocationManagerCompat
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.settings.network.AppIcon
import de.mm20.launcher2.ui.settings.network.SearchField
import de.mm20.launcher2.ui.settings.syncthing.ContentButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import local.escale.automations.Automations
import local.escale.automations.Field
import local.escale.automations.Need
import local.escale.automations.Needs
import local.escale.automations.Words
import local.escale.automations.core.Automation
import local.escale.automations.core.Place
import local.escale.automations.core.Template
import local.escale.automations.core.entries
import local.escale.automations.number
import local.escale.network.Network
import local.escale.ntfy.Ntfy
import local.escale.sync.FolderSync
import org.koin.compose.koinInject
import java.text.Collator
import kotlin.coroutines.resume

/** Something to choose. [quiet] ones only show in a search. */
internal class Option(val value: String, val name: String, val quiet: Boolean = false)

/** Chooses one or several of what there is. */
@Composable
internal fun PickDialog(field: Field.Pick, now: String, words: Words, automation: Automation, onDismiss: () -> Unit, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val title = stringResource(field.label)
    val needs: Needs = koinInject()
    val automations: Automations = koinInject()
    val ntfy: Ntfy = koinInject()
    val network: Network = koinInject()
    val sync: FolderSync = koinInject()
    if (field.from == Field.Source.Tag) return TagDialog(title, onDismiss, onChange)
    val need = when (field.from) {
        Field.Source.Wifi -> Need.Location
        Field.Source.Bluetooth -> Need.Bluetooth
        Field.Source.Calendar -> Need.Calendar
        else -> null
    }
    val options by produceState<List<Option>?>(null) {
        value = withContext(Dispatchers.IO) {
            when (field.from) {
                Field.Source.App -> apps(context)
                Field.Source.Wifi -> listOfNotNull(if (needs.has(Need.Location)) wifiNow(context) else null)
                Field.Source.Bluetooth -> if (needs.has(Need.Bluetooth)) devices(context) else emptyList()
                Field.Source.Calendar -> if (needs.has(Need.Calendar)) calendars(context) else emptyList()
                Field.Source.Topic -> ntfy.settings.filterNotNull().first().topics.map { Option(it.id, it.title) }
                Field.Source.Tunnel -> network.config.value.tunnels.map { Option("${it.id}", it.name) }
                Field.Source.Folder -> sync.config.value.pairs.map { Option(it.name, it.name) }
                Field.Source.Automation -> automations.saved.filterNotNull().first().automations.filter { it.id != automation.id }.map { Option(it.id, words.title(it)) }
                Field.Source.Variable -> automations.saved.filterNotNull().first().variables.keys.sorted().map { Option(it, it) }
                else -> emptyList()
            }
        }
    }
    val new = when (field.from) {
        Field.Source.Wifi -> R.string.auto_wifi_add
        Field.Source.Variable -> R.string.auto_variable_new
        else -> null
    }
    PickList(
        title, options, now.entries().toSet(), field.many, field.none?.let { stringResource(it) }, new, icons = field.from == Field.Source.App, need = need?.takeIf { !needs.has(it) },
        name = { words.name(field.from, it) }, check = { field.from != Field.Source.Variable || Template.NAME.matches(it) }, onDismiss = onDismiss,
    ) { chosen ->
        if (field.from == Field.Source.Variable) for (name in chosen) if (name !in automations.saved.value?.variables.orEmpty()) automations.setVariable(name, "")
        onChange(chosen.joinToString("\n"))
    }
}

/** [new] is the label of a field for one that is not in the list, null when there can be none. */
@Composable
internal fun PickList(
    title: String, options: List<Option>?, now: Set<String>, many: Boolean, none: String?, new: Int?, icons: Boolean, need: Need?,
    name: (String) -> String, check: (String) -> Boolean, onDismiss: () -> Unit, onChoose: (Set<String>) -> Unit,
) {
    var chosen by remember { mutableStateOf(now) }
    var search by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    val pick = { value: String ->
        if (many) chosen = if (value in chosen) chosen - value else chosen + value else {
            onChoose(setOf(value))
            onDismiss()
        }
    }
    val all = remember(options) {
        // Also those that are chosen but not there, as a network that is out of reach.
        options?.let { list -> now.filter { value -> list.none { it.value == value } }.map { Option(it, name(it)) } + list.sortedByDescending { it.value in now } }
    }
    val shown = all.orEmpty().filter { if (search.isBlank()) !it.quiet || it.value in now else it.name.contains(search.trim(), ignoreCase = true) || it.value.contains(search.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (need != null) NeedBanners(setOf(need))
                if (all == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if ((all?.size ?: 0) > 12) SearchField(search, stringResource(R.string.auto_search)) { search = it }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (none != null && !many && search.isEmpty()) item { PickRow(none, now.isEmpty(), false, null) { onChoose(emptySet()); onDismiss() } }
                    items(shown, key = { it.value }) { option -> PickRow(option.name, option.value in chosen, many, option.value.takeIf { icons }) { pick(option.value) } }
                    if (all != null && shown.isEmpty() && new == null && need == null) item { Text(stringResource(if (search.isEmpty()) R.string.auto_pick_none else R.string.auto_search_empty)) }
                }
                if (new != null) OutlinedTextField(
                    typed, { typed = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(new)) }, isError = typed.isNotEmpty() && !check(typed.trim()),
                    supportingText = if (typed.isNotEmpty() && !check(typed.trim())) { { Text(stringResource(R.string.auto_variable_wrong)) } } else null,
                )
            }
        },
        confirmButton = {
            if (many || new != null) TextButton(enabled = typed.isEmpty() || check(typed.trim()), onClick = {
                val added = typed.trim()
                onChoose(if (added.isEmpty()) chosen else if (many) chosen + added else setOf(added))
                onDismiss()
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun PickRow(name: String, chosen: Boolean, many: Boolean, app: String?, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    leadingContent = { if (app != null) AppIcon(app) else if (many) Checkbox(chosen, null) else RadioButton(chosen, null) },
    trailingContent = if (app == null) null else { { if (many) Checkbox(chosen, null) else RadioButton(chosen, null) } },
    modifier = Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick),
)

// ---------------------------------------------------------------- what there is

/** Every app of this phone. Those without an icon of their own are only found by a search. */
private fun apps(context: Context): List<Option> {
    val manager = context.packageManager
    val order = Collator.getInstance()
    val open = manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.toSet()
    return manager.getInstalledApplications(0).filter { it.packageName != context.packageName && (it.packageName in open || it.flags and ApplicationInfo.FLAG_HAS_CODE != 0) }
        .map { Option(it.packageName, it.loadLabel(manager).toString(), quiet = it.packageName !in open) }.sortedWith { a, b -> order.compare(a.name, b.name) }
}

/** The network in use; older ones Android does not tell. */
@Suppress("DEPRECATION")
private fun wifiNow(context: Context): Option? =
    context.applicationContext.getSystemService(WifiManager::class.java).connectionInfo?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() && it != WifiManager.UNKNOWN_SSID }
        ?.let { Option(it, context.getString(R.string.auto_wifi_now, it)) }

@SuppressLint("MissingPermission")
private fun devices(context: Context): List<Option> =
    context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().map { Option(it.address, it.name ?: it.address) }.sortedBy { it.name.lowercase() }

private fun calendars(context: Context): List<Option> = buildSet {
    context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME), null, null, null)?.use { row ->
        while (row.moveToNext()) row.getString(0)?.let(::add)
    }
}.sorted().map { Option(it, it) }

// ---------------------------------------------------------------- a tag

/** Waits for a tag. While it is open, no app opens for the tag, Escale's own included. */
@Composable
private fun TagDialog(title: String, onDismiss: () -> Unit, onChange: (String) -> Unit) {
    val activity = LocalActivity.current
    val adapter = remember { activity?.let(NfcAdapter::getDefaultAdapter)?.takeIf { it.isEnabled } }
    if (activity != null && adapter != null) DisposableEffect(Unit) {
        read(activity, adapter) { number ->
            activity.runOnUiThread {
                onChange(number)
                onDismiss()
            }
        }
        onDispose { if (!activity.isDestroyed) adapter.disableReaderMode(activity) }
    }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(stringResource(if (adapter == null) R.string.auto_tag_none else R.string.auto_tag_hold)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private fun read(activity: Activity, adapter: NfcAdapter, onTag: (String) -> Unit) = adapter.enableReaderMode(
    activity, { tag -> onTag(tag.number) }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V, null,
)

// ---------------------------------------------------------------- a place

/** Where the phone is now, or whatever has coordinates in it. */
@Composable
internal fun PlaceDialog(title: String, place: Place?, onDismiss: () -> Unit, onChange: (Pair<Double, Double>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val needs: Needs = koinInject()
    var text by remember { mutableStateOf(place?.let { "${it.latitude}, ${it.longitude}" }.orEmpty()) }
    var looking by remember { mutableStateOf(false) }
    var unknown by remember { mutableStateOf(false) }
    val at = Place.parse(text)
    AskDialog(title, at != null, onDismiss, {
        onChange(at!!)
        true
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NeedBanners(setOf(Need.Location, Need.LocationOn))
            ContentButton(stringResource(R.string.auto_place_here), R.drawable.location_on_24px, Modifier.fillMaxWidth(), enabled = !looking) {
                if (!needs.has(Need.Location)) return@ContentButton
                scope.launch {
                    looking = true
                    val here = here(context)
                    unknown = here == null
                    if (here != null) text = String.format(java.util.Locale.ROOT, "%.5f, %.5f", here.latitude, here.longitude)
                    looking = false
                }
            }
            if (looking) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.auto_place_type)) }, isError = text.isNotBlank() && at == null, maxLines = 3,
                supportingText = { Text(stringResource(if (unknown) R.string.auto_place_unknown else if (text.isNotBlank() && at == null) R.string.auto_place_wrong else R.string.auto_place_type_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        }
    }
}

/** Asks whatever part of the phone knows it; null when none does within half a minute. */
@SuppressLint("MissingPermission")
private suspend fun here(context: Context): Location? {
    val manager = context.getSystemService(LocationManager::class.java)
    for (provider in listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)) {
        if (provider !in manager.allProviders || !manager.isProviderEnabled(provider)) continue
        val found = withTimeoutOrNull(if (provider == LocationManager.GPS_PROVIDER) 30_000 else 10_000) {
            suspendCancellableCoroutine { answer ->
                val cancel = android.os.CancellationSignal()
                answer.invokeOnCancellation { cancel.cancel() }
                LocationManagerCompat.getCurrentLocation(manager, provider, cancel, context.mainExecutor) { answer.resume(it) }
            }
        }
        if (found != null) return found
    }
    return null
}
