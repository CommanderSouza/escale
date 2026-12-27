// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.automations

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.ListPreference
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.SliderPreference
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.settings.syncthing.FieldRow
import de.mm20.launcher2.ui.settings.syncthing.PasswordField
import de.mm20.launcher2.ui.settings.syncthing.Sym
import local.escale.automations.Field
import local.escale.automations.Words
import local.escale.automations.core.Automation
import local.escale.automations.core.Condition
import local.escale.automations.core.Place
import local.escale.automations.core.Rules
import local.escale.secrets.Secrets
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** The names of the user's variables, for the texts that can use them. */
internal val LocalVariables = compositionLocalOf { emptySet<String>() }

/** The row that fills in [field]. [onChange] gets what became different. */
@Composable
internal fun FieldInput(field: Field, values: Map<String, String>, words: Words, automation: Automation, onChange: (Map<String, String>) -> Unit) {
    val value = values[field.key] ?: field.start
    val label = stringResource(field.label)
    val missing = field.needed && value.isBlank()
    val summary = words.value(field, values)
    val set = { new: String -> onChange(mapOf(field.key to new)) }
    when (field) {
        is Field.Text -> TextInput(
            label, value, automation, field.filled, field.lines,
            when (field.type) {
                Field.Type.Text -> KeyboardType.Text
                Field.Type.Link -> KeyboardType.Uri
                Field.Type.Name -> KeyboardType.Ascii
            },
            field.hint?.let { stringResource(it) }, set,
        )
        is Field.Secret -> SecretInput(label, field.hint?.let { stringResource(it) }, value.isNotEmpty(), summary, set)
        is Field.Number -> NumberInput(field, value.toIntOrNull() ?: field.start.toInt(), words) { set("$it") }
        is Field.Choice -> ListPreference(
            title = label, items = field.options.map { (key, name) -> stringResource(name) to key }, value = value.takeIf { key -> field.options.any { it.first == key } } ?: field.options.first().first, onValueChanged = set,
        )
        is Field.Switch -> SwitchPreference(title = label, summary = field.hint?.let { stringResource(it) }, value = value == "true", onValueChanged = { set("$it") })
        is Field.Time -> Dialogs(label, summary) { close -> TimeDialog(label, value, close, set) }
        Field.Days -> DaysInput(value, set)
        is Field.Circle -> PlaceInput(field, label, values, summary, onChange)
        is Field.Pick -> if (field.from == Field.Source.Sound) SoundInput(label, value, summary, set) else Dialogs(label, if (missing) stringResource(R.string.auto_missing) else summary, missing) { close ->
            PickDialog(field, value, words, automation, close, set)
        }
    }
}

/** A row that opens a dialog. */
@Composable
private fun Dialogs(title: String, summary: String?, missing: Boolean = false, dialog: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Preference(
        title = { Text(title) }, summary = summary?.let { { Text(it, color = if (missing) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified) } },
        onClick = { open = true },
    )
    if (open) dialog { open = false }
}

// ---------------------------------------------------------------- texts

/** A text of the user's. When it can be [filled], a button offers the values that there are. */
@Composable
internal fun TextInput(
    label: String, value: String, automation: Automation, filled: Boolean, lines: Int = 1, keyboard: KeyboardType = KeyboardType.Text, support: String? = null, onChange: (String) -> Unit,
) {
    // Kept here too, or the cursor would jump while the change goes round.
    var text by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val set = { new: TextFieldValue ->
        val changed = new.text != text.text
        text = new
        if (changed) onChange(new.text)
    }
    FieldRow {
        OutlinedTextField(
            text, set, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, minLines = if (lines > 1) 2 else 1, maxLines = lines,
            textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(keyboardType = keyboard), supportingText = support?.let { { Text(it) } },
            trailingIcon = if (!filled) null else {
                {
                    ValueMenu(automation) { name ->
                        val put = "{{$name}}"
                        set(TextFieldValue(text.text.replaceRange(text.selection.min, text.selection.max, put), TextRange(text.selection.min + put.length)))
                    }
                }
            },
        )
    }
}

@Composable
private fun ValueMenu(automation: Automation, onPick: (String) -> Unit) {
    val variables = LocalVariables.current
    var open by remember { mutableStateOf(false) }
    val kinds = automation.conditions.map { it.kind }
    val names = buildList {
        val fromApps = Condition.NOTIFICATION in kinds
        val fromNtfy = Condition.NTFY in kinds
        if (fromApps || fromNtfy) {
            add("event.title" to stringResource(R.string.auto_value_event_title))
            add("event.text" to stringResource(R.string.auto_value_event_text))
        }
        if (fromApps) add("event.name" to stringResource(R.string.auto_value_event_name))
        if (fromNtfy) add("event.topic" to stringResource(R.string.auto_value_event_topic))
        for (name in variables.sorted()) add(name to stringResource(R.string.auto_variable))
        add("time" to stringResource(R.string.auto_value_time))
        add("date" to stringResource(R.string.auto_value_date))
        add("battery" to stringResource(R.string.auto_value_battery))
        // Only known while something watches them.
        if (Condition.WIFI in kinds) add("wifi" to stringResource(R.string.auto_value_wifi))
        if (Condition.APP in kinds) add("app" to stringResource(R.string.auto_value_app))
    }
    Box {
        IconButton(onClick = { open = true }) { Sym(R.drawable.data_object_24px, stringResource(R.string.auto_insert)) }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            for ((name, label) in names) DropdownMenuItem(
                text = {
                    Column {
                        Text(name)
                        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                onClick = {
                    open = false
                    onPick(name)
                },
            )
        }
    }
}

/** Never shown again once it is stored; an empty one takes it away. */
@Composable
private fun SecretInput(label: String, hint: String?, isSet: Boolean, summary: String?, onChange: (String) -> Unit) = Dialogs(label, summary ?: hint) { close ->
    var secret by remember { mutableStateOf("") }
    AskDialog(label, ready = isSet || secret.isNotEmpty(), close, {
        onChange(if (secret.isBlank()) "" else Secrets.encrypt(secret.trim()))
        true
    }) { PasswordField(label, secret) { secret = it } }
}

/** [use] answers whether the dialog may close. */
@Composable
internal fun AskDialog(title: String, ready: Boolean, onDismiss: () -> Unit, use: () -> Boolean, content: @Composable () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, title = { Text(title) }, text = content,
    confirmButton = { TextButton(enabled = ready, onClick = { if (use()) onDismiss() }) { Text(stringResource(android.R.string.ok)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
)

// ---------------------------------------------------------------- numbers and times

/** A slider, unless its steps would be too fine for a finger. */
@Composable
private fun NumberInput(field: Field.Number, value: Int, words: Words, onChange: (Int) -> Unit) {
    val label = stringResource(field.label)
    if ((field.range.last - field.range.first) / field.step <= 72) return SliderPreference(
        title = label, value = value.coerceIn(field.range), min = field.range.first, max = field.range.last, step = field.step, onValueChanged = onChange,
        label = { Text(words.number(field, it), Modifier.width(96.dp).padding(start = 12.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End) },
    )
    Dialogs(label, words.number(field, value)) { close ->
        var text by remember { mutableStateOf("$value") }
        val number = text.toIntOrNull()?.takeIf { it in field.range }
        AskDialog(label, number != null, close, {
            onChange(number!!)
            true
        }) {
            OutlinedTextField(
                text, { text = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), singleLine = true, isError = number == null,
                supportingText = { Text(stringResource(R.string.auto_number_range, field.range.first, field.range.last)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, value: String, onDismiss: () -> Unit, onChange: (String) -> Unit) {
    val start = Rules.time(value) ?: LocalTime.of(7, 0)
    val state = rememberTimePickerState(start.hour, start.minute, DateFormat.is24HourFormat(LocalContext.current))
    AskDialog(title, true, onDismiss, {
        onChange(String.format(Locale.ROOT, "%02d:%02d", state.hour, state.minute))
        true
    }) { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { TimePicker(state) } }
}

/** The days of the week in the order of the user's language. None chosen is all of them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DaysInput(value: String, onChange: (String) -> Unit) {
    val chosen = Rules.parseDays(value).ifEmpty { DayOfWeek.entries.toSet() }
    val first = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceBright).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.auto_days), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (day in (0L..6L).map(first::plus)) {
                val name = day.getDisplayName(TextStyle.FULL, Locale.getDefault())
                val shape = MaterialTheme.shapes.small
                ToggleButton(
                    day in chosen, { on ->
                        // The last one cannot go: no day at all would mean every day.
                        val days = if (on) chosen + day else chosen - day
                        if (days.isNotEmpty()) onChange(if (days.size == 7) "" else Rules.writeDays(days))
                    },
                    Modifier.weight(1f).height(40.dp).semantics { contentDescription = name }, shapes = ToggleButtonShapes(shape, shape, shape),
                    colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) { Text(day.getDisplayName(TextStyle.NARROW_STANDALONE, Locale.getDefault()).uppercase()) }
            }
        }
    }
}

// ---------------------------------------------------------------- a sound, from Android's own list

@Composable
private fun SoundInput(label: String, value: String, summary: String?, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        if (answer.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val sound = answer.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
        onChange(sound?.toString().orEmpty())
    }
    Preference(title = label, summary = summary, onClick = {
        val ask = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, value.ifEmpty { null }?.toUri())
        if (ask.resolveActivity(context.packageManager) != null) pick.launch(ask) else context.tryStartActivity(ask)
    })
}

// ---------------------------------------------------------------- a place

@Composable
private fun PlaceInput(field: Field.Circle, label: String, values: Map<String, String>, summary: String?, onChange: (Map<String, String>) -> Unit) {
    val place = Place.of(values)
    val write = { at: Pair<Double, Double> -> onChange(mapOf(Place.LATITUDE to "${at.first}", Place.LONGITUDE to "${at.second}")) }
    Dialogs(label, summary ?: stringResource(R.string.auto_missing), missing = place == null) { close -> PlaceDialog(label, place, close, write) }
    if (field.withRadius) SliderPreference(
        title = stringResource(R.string.auto_radius), value = (place?.radius ?: values[Place.RADIUS]?.toDoubleOrNull() ?: 200.0).toInt().coerceIn(100, 2000), min = 100, max = 2000, step = 100,
        onValueChanged = { onChange(mapOf(Place.RADIUS to "$it")) },
        label = { Text(stringResource(R.string.auto_metres, it), Modifier.width(80.dp).padding(start = 12.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End) },
    )
}
