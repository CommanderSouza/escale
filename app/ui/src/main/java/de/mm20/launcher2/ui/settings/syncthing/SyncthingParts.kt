// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.Banner
import de.mm20.launcher2.ui.component.MissingPermissionBanner
import de.mm20.launcher2.ui.settings.sync.Permissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.escale.scan.Kind
import local.escale.scan.make
import local.escale.syncthing.RelaisGuard
import java.io.File
import java.util.Locale

/** A Material Symbol. */
@Composable
internal fun Sym(@DrawableRes id: Int, description: String? = null, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Icon(painterResource(id), description, modifier, tint = tint)
}

/** The shape of row [index] of [count] when a group is drawn row by row in a lazy list. */
@Composable
internal fun rowShape(index: Int, count: Int): Shape {
    val outer = MaterialTheme.shapes.medium as CornerBasedShape
    val inner = MaterialTheme.shapes.extraSmall as CornerBasedShape
    val top = if (index == 0) outer else inner
    val bottom = if (index == count - 1) outer else inner
    return inner.copy(topStart = top.topStart, topEnd = top.topEnd, bottomStart = bottom.bottomStart, bottomEnd = bottom.bottomEnd)
}

@Composable
internal fun MenuItem(text: String, @DrawableRes icon: Int, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, onClick = onClick, enabled = enabled, leadingIcon = { Sym(icon) })
}

/** The ⋮ button and its menu; [content] gets a function that closes the menu. */
@Composable
internal fun MoreMenu(content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Sym(R.drawable.more_vert_24px, stringResource(R.string.syncthing_more_options)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            content { open = false }
        }
    }
}

/** A button in a screen's content: 48 dp high with the corners of a card. */
@Composable
internal fun ContentButton(text: String, @DrawableRes icon: Int?, modifier: Modifier = Modifier, main: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val size = modifier.defaultMinSize(minHeight = 48.dp)
    val shape = MaterialTheme.shapes.medium
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Sym(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (main) Button(onClick, size, enabled, shape, content = content) else FilledTonalButton(onClick, size, enabled, shape, content = content)
}

/** An empty screen, as Escale's LargeMessage: an icon, a line, and a button for the next step. */
@Composable
internal fun EmptyMessage(@DrawableRes icon: Int, text: String, button: String, @DrawableRes buttonIcon: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Sym(icon, null, Modifier.padding(bottom = 24.dp).size(64.dp), color)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color, textAlign = TextAlign.Center)
        Spacer(Modifier.size(24.dp))
        ContentButton(button, buttonIcon, main = true, onClick = onClick)
    }
}

/** A form's text field, a row of its group. */
@Composable
internal fun Field(
    label: String, value: String, onChange: (String) -> Unit, enabled: Boolean = true, singleLine: Boolean = true,
    mono: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, support: String? = null, trailing: @Composable (() -> Unit)? = null,
) = FieldRow {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, singleLine = singleLine,
        textStyle = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), supportingText = support?.let { { Text(it) } }, trailingIcon = trailing,
    )
}

/** The row of a group that holds a text field. */
@Composable
internal fun FieldRow(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceBright).padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
}

/** A password in a dialog, shown on demand. */
@Composable
internal fun PasswordField(label: String, value: String, modifier: Modifier = Modifier, wrong: Boolean = false, onChange: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, isError = wrong,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Sym(if (shown) R.drawable.visibility_off_24px else R.drawable.visibility_24px, stringResource(R.string.syncthing_show_password))
            }
        },
    )
}

/** A text of its own between two groups. */
@Composable
internal fun Explanation(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------------------------------------------------------------- what is missing

/** What keeps Syncthing from working: Relais, or a permission. Nothing when all is well. */
@Composable
internal fun SyncthingBanners() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose {}
    }
    val relais = remember(tick) { RelaisGuard.isInstalled(context) }
    val network = remember(tick) {
        Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    Column {
        if (relais) Banner(
            Modifier.padding(bottom = 12.dp), stringResource(R.string.syncthing_relais_installed), R.drawable.warning_24px,
            primaryAction = {
                Button(shape = MaterialTheme.shapes.medium, onClick = { RelaisGuard.page(context)?.let { open(context, it) } }) { Text(stringResource(R.string.syncthing_uninstall_relais)) }
            },
        )
        Permissions(R.string.syncthing_permission_files, R.string.syncthing_permission_battery, R.string.syncthing_permission_notifications)
        if (!network) MissingPermissionBanner(Modifier.padding(bottom = 12.dp), stringResource(R.string.syncthing_permission_network), onClick = {
            ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        })
    }
}

internal fun open(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    toast(context, R.string.syncthing_no_app)
    false
} catch (_: SecurityException) {
    toast(context, R.string.syncthing_no_app)
    false
}

internal fun toast(context: Context, text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

/** Opens a synced file in another app, a directory in the file manager. */
internal fun openPath(context: Context, path: String) {
    val file = File(path)
    if (!file.exists()) return toast(context, R.string.syncthing_not_there)
    if (file.isDirectory) {
        val root = Environment.getExternalStorageDirectory().path
        val id = if (path == root || path.startsWith("$root/")) "primary:" + path.removePrefix(root).trim('/')
        else path.removePrefix("/storage/").let { it.substringBefore('/') + ":" + it.substringAfter('/', "").trim('/') }
        open(context, Intent(Intent.ACTION_VIEW).setDataAndType(
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", id), DocumentsContract.Document.MIME_TYPE_DIR,
        ).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return
    }
    val uri = try {
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    } catch (_: IllegalArgumentException) { // not on the shared storage
        return toast(context, R.string.syncthing_no_app)
    }
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT)) ?: "*/*"
    open(context, Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}

// ---------------------------------------------------------------- a device's ID

internal data class ShownDevice(val name: String, val id: String)

/** A device ID to scan from another device, to copy or to send. */
@Composable
internal fun DeviceIdDialog(device: ShownDevice, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val code = remember(device.id) { make(device.id, Kind.Qr) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Sym(R.drawable.qr_code_2_24px) },
        title = { Text(device.name.ifBlank { stringResource(R.string.syncthing_device_id) }, textAlign = TextAlign.Center) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (code != null) Box(Modifier.width(232.dp).clip(MaterialTheme.shapes.medium).background(Color.White).padding(16.dp)) {
                    Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
                        // Whole pixels, so no hairlines show between the modules.
                        for (y in 0 until code.height) for (x in 0 until code.width) if (code.isDark(x, y)) {
                            val left = (size.width * x / code.width).toInt()
                            val top = (size.height * y / code.height).toInt()
                            val right = (size.width * (x + 1) / code.width).toInt()
                            val bottom = (size.height * (y + 1) / code.height).toInt()
                            drawRect(Color.Black, Offset(left.toFloat(), top.toFloat()), Size((right - left).toFloat(), (bottom - top).toFloat()))
                        }
                    }
                }
                SelectionContainer { Text(device.id, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val label = stringResource(R.string.syncthing_device_id)
                    ContentButton(stringResource(R.string.syncthing_copy), R.drawable.content_copy_24px, Modifier.weight(1f)) {
                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, device.id))) }
                    }
                    ContentButton(stringResource(R.string.menu_share), R.drawable.share_24px, Modifier.weight(1f)) {
                        open(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, device.id), null))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}

// ---------------------------------------------------------------- a directory of this phone

/** The phone's storage and its cards, by path. */
private fun volumes(context: Context): List<File> =
    context.getExternalFilesDirs(null).filterNotNull().map { File(it.path.substringBefore("/Android/data/")) }.distinct()

/**
 * Picks a directory by its path, as Syncthing needs it. Android's own picker refuses some of them.
 * It never leaves [root] when that is given.
 */
@Composable
internal fun LocalFolderDialog(start: String, root: String? = null, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val tops = remember { if (root != null) listOf(File(root)) else volumes(context) }
    // Null shows the list of volumes.
    var at by remember {
        val wanted = File(start)
        mutableStateOf(if (start.isNotEmpty() && wanted.isDirectory && tops.any { wanted.startsWith(it) }) wanted else tops.firstOrNull())
    }
    var refresh by remember { mutableIntStateOf(0) }
    var naming by remember { mutableStateOf<String?>(null) }
    val here = at
    val children by produceState<List<File>?>(null, here, refresh) {
        value = null
        value = withContext(Dispatchers.IO) {
            if (here == null) tops else here.listFiles { file -> file.isDirectory && !file.isHidden }.orEmpty().sortedBy { it.name.lowercase() }
        }
    }
    val canGoUp = here != null && (here !in tops || tops.size > 1)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Sym(R.drawable.folder_24px) },
        title = { Text(here?.let { volumeName(context, it) } ?: stringResource(R.string.syncthing_storage), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                val colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                if (canGoUp) ListItem(
                    headlineContent = { Text(stringResource(R.string.syncthing_up)) }, leadingContent = { Sym(R.drawable.arrow_back_24px) }, colors = colors,
                    modifier = Modifier.clickable { at = if (here in tops) null else here?.parentFile },
                )
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(children.orEmpty(), key = { it.path }) { folder ->
                        ListItem(
                            headlineContent = { Text(if (here == null) volumeName(context, folder) else folder.name) },
                            leadingContent = { Sym(R.drawable.folder_24px, tint = MaterialTheme.colorScheme.primary) },
                            colors = colors, modifier = Modifier.clickable { at = folder },
                        )
                    }
                }
                val name = naming
                if (here != null && name == null) ListItem(
                    headlineContent = { Text(stringResource(R.string.syncthing_new_folder)) }, leadingContent = { Sym(R.drawable.add_24px) }, colors = colors,
                    modifier = Modifier.clickable { naming = "" },
                )
                if (here != null && name != null) OutlinedTextField(
                    name, { naming = it.replace("/", "") }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                    label = { Text(stringResource(R.string.syncthing_new_folder)) },
                    trailingIcon = {
                        IconButton(enabled = name.isNotBlank(), onClick = {
                            val fresh = File(here, name.trim())
                            if (fresh.isDirectory || fresh.mkdir()) at = fresh else toast(context, R.string.syncthing_cannot_create_folder)
                            naming = null
                            refresh++
                        }) { Sym(R.drawable.check_24px, stringResource(R.string.syncthing_create)) }
                    },
                )
            }
        },
        confirmButton = { TextButton(enabled = here != null, onClick = { here?.let { onPick(it.path) } }) { Text(stringResource(R.string.syncthing_use_folder)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private fun volumeName(context: Context, folder: File): String = when {
    folder == Environment.getExternalStorageDirectory() -> context.getString(R.string.syncthing_internal_storage)
    folder.parent == "/storage" -> context.getString(R.string.syncthing_sd_card, folder.name)
    else -> folder.name
}
