package de.mm20.launcher2.ui.scan

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import de.mm20.launcher2.ui.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.scan.Code
import local.escale.scan.Compose
import local.escale.scan.Kind
import local.escale.scan.Modules
import local.escale.scan.make
import local.escale.scan.pixCode
import java.io.File

private enum class Form(val label: Int) {
    Text(R.string.scan_text),
    Wifi(R.string.scan_wifi),
    Pix(R.string.scan_pix),
    Contact(R.string.scan_contact),
    Email(R.string.scan_email),
    Phone(R.string.scan_phone),
    Message(R.string.scan_message),
    Place(R.string.scan_place),
}

/** The kind of code to show a scanned one as: the same when Escale can make it, otherwise a QR code. */
internal fun kindOf(code: Code): Kind = Kind.entries.find { it.label == code.formatName }?.takeIf { make(code.text, it) != null } ?: Kind.Qr

@Composable
internal fun MakePage(page: Page.Make, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var form by rememberSaveable { mutableStateOf(Form.Text) }
    var kind by rememberSaveable { mutableStateOf(page.kind) }
    val fields = rememberSaveable(saver = fieldSaver) { mutableStateMapOf(R.string.scan_text to page.text) }
    var hidden by rememberSaveable { mutableStateOf(false) }

    fun field(label: Int) = fields[label].orEmpty()
    val text = when (form) {
        Form.Text -> field(R.string.scan_text)
        Form.Wifi -> Compose.wifi(field(R.string.scan_wifi_name), field(R.string.scan_password), hidden)
        Form.Pix ->
            if (listOf(R.string.scan_pix_key, R.string.scan_name_field, R.string.scan_city).any { field(it).isBlank() }) ""
            else pixCode(
                field(R.string.scan_pix_key), field(R.string.scan_name_field), field(R.string.scan_city),
                field(R.string.scan_amount).trim().replace(',', '.').toBigDecimalOrNull(),
            )
        Form.Contact -> Compose.contact(
            field(R.string.scan_name_field), field(R.string.scan_phone), field(R.string.scan_email), field(R.string.scan_company), field(R.string.scan_web),
        )
        Form.Email -> Compose.email(field(R.string.scan_email), field(R.string.scan_subject), field(R.string.scan_body))
        Form.Phone -> Compose.phone(field(R.string.scan_phone))
        Form.Message -> Compose.message(field(R.string.scan_phone), field(R.string.scan_body))
        Form.Place -> Compose.place(field(R.string.scan_latitude), field(R.string.scan_longitude))
    }
    // Forms are read by phones, which expect a QR code.
    val shown = if (form == Form.Text) kind else Kind.Qr
    val modules = remember(text, shown) { make(text, shown) }

    // Cameras want a dark code on a light ground, whichever way round the theme is.
    val scheme = MaterialTheme.colorScheme
    val (light, dark) = listOf(scheme.surface, scheme.onSurface).sortedByDescending(Color::luminance)

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null && modules != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { picture(modules, dark, light).compress(Bitmap.CompressFormat.PNG, 100, it) }
                }.isSuccess
            }
            Toast.makeText(context, if (saved) R.string.scan_saved else R.string.scan_not_saved, Toast.LENGTH_SHORT).show()
        }
    }

    ColumnPage(stringResource(R.string.scan_make), onBack) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (entry in Form.entries) FilterChip(form == entry, { form = entry }, { Text(stringResource(entry.label)) })
        }
        @Composable
        fun Field(label: Int, type: KeyboardType = KeyboardType.Text, lines: Boolean = false) = OutlinedTextField(
            value = field(label),
            onValueChange = { fields[label] = it },
            label = { Text(stringResource(label)) },
            singleLine = !lines,
            keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = type == KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )
        when (form) {
            Form.Text -> Field(R.string.scan_text, lines = true)
            Form.Wifi -> {
                Field(R.string.scan_wifi_name)
                Field(R.string.scan_password, KeyboardType.Password)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.scan_wifi_hidden), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(hidden, { hidden = it })
                }
            }
            Form.Pix -> {
                Field(R.string.scan_pix_key, KeyboardType.Email)
                Field(R.string.scan_name_field)
                Field(R.string.scan_city)
                Field(R.string.scan_amount, KeyboardType.Decimal)
            }
            Form.Contact -> {
                Field(R.string.scan_name_field)
                Field(R.string.scan_phone, KeyboardType.Phone)
                Field(R.string.scan_email, KeyboardType.Email)
                Field(R.string.scan_company)
                Field(R.string.scan_web, KeyboardType.Uri)
            }
            Form.Email -> {
                Field(R.string.scan_email, KeyboardType.Email)
                Field(R.string.scan_subject)
                Field(R.string.scan_body, lines = true)
            }
            Form.Phone -> Field(R.string.scan_phone, KeyboardType.Phone)
            Form.Message -> {
                Field(R.string.scan_phone, KeyboardType.Phone)
                Field(R.string.scan_body, lines = true)
            }
            Form.Place -> {
                Field(R.string.scan_latitude)
                Field(R.string.scan_longitude)
            }
        }
        if (form == Form.Text) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (entry in Kind.entries) FilterChip(kind == entry, { kind = entry }, { Text(entry.label) })
        }
        if (modules != null) {
            Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(light).padding(24.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxWidth().aspectRatio(modules.ratio)) {
                    // Whole pixels, so no hairlines show between the modules.
                    for (y in 0 until modules.height) for (x in 0 until modules.width) if (modules.isDark(x, y)) {
                        val left = (size.width * x / modules.width).toInt()
                        val top = (size.height * y / modules.height).toInt()
                        val right = (size.width * (x + 1) / modules.width).toInt()
                        val bottom = (size.height * (y + 1) / modules.height).toInt()
                        drawRect(dark, Offset(left.toFloat(), top.toFloat()), Size((right - left).toFloat(), (bottom - top).toFloat()))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ scope.launch { share(context, withContext(Dispatchers.Default) { picture(modules, dark, light) }) } }, Modifier.weight(1f).heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) {
                    Icon(painterResource(R.drawable.share_24px), null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.menu_share))
                }
                FilledTonalButton({ save.launch("code.png") }, Modifier.weight(1f).heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) {
                    Icon(painterResource(R.drawable.save_24px), null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.save))
                }
            }
        } else if (text.isNotEmpty()) Text(
            stringResource(R.string.scan_cannot_make, shown.label),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private val fieldSaver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateMap<Int, String>, Any>(
    save = { map -> map.flatMap { listOf(it.key, it.value) } },
    restore = { list -> mutableStateMapOf<Int, String>().apply { list.chunked(2).forEach { put(it[0] as Int, it[1] as String) } } },
)

/** About 1000 pixels wide, with the quiet border codes need. */
private fun picture(modules: Modules, dark: Color, light: Color): Bitmap {
    val border = if (modules.height == 1) 10 else 4
    val scale = (1000 / (modules.width + 2 * border)).coerceAtLeast(2)
    val inner = modules.width * scale
    val innerHeight = if (modules.height == 1) (inner / modules.ratio).toInt() else modules.height * scale
    val width = inner + 2 * border * scale
    val height = innerHeight + 2 * border * scale
    val on = dark.toArgb()
    val pixels = IntArray(width * height) { light.toArgb() }
    for (y in 0 until innerHeight) for (x in 0 until inner) {
        if (modules.isDark(x / scale, y * modules.height / innerHeight)) pixels[(y + border * scale) * width + x + border * scale] = on
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

private suspend fun share(context: Context, picture: Bitmap) {
    val uri = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "code.png")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    }
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri(null, uri)
    context.open(Intent.createChooser(send, null))
}
