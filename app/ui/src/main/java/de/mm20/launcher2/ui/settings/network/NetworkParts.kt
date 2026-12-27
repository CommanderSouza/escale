// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.settings.syncthing.Sym
import local.escale.network.NetworkState
import local.escale.network.Phase
import local.escale.network.Tunnel
import java.text.NumberFormat

internal fun number(value: Number): String = NumberFormat.getInstance().format(value)

internal fun ago(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

internal fun bytes(context: Context, value: Long): String = Formatter.formatShortFileSize(context, value)

/** One of several choices, as a row. */
@Composable
internal fun ChoiceRow(title: String, summary: String?, chosen: Boolean, onClick: () -> Unit) = Preference(
    title = { Text(title) }, summary = summary?.let { { Text(it) } },
    icon = { RadioButton(selected = chosen, onClick = null) }, onClick = onClick,
)

/** Escale's search field, within a screen. */
@Composable
internal fun SearchField(text: String, hint: String, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(48.dp).background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Sym(R.drawable.search_24px, tint = colors.onSurfaceVariant)
        BasicTextField(
            text, onChange, Modifier.weight(1f).padding(horizontal = 12.dp), singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    field()
                }
            },
        )
        if (text.isNotEmpty()) IconButton(onClick = { onChange("") }) {
            Sym(R.drawable.close_24px, stringResource(R.string.network_search_clear), Modifier.size(24.dp), colors.onSurfaceVariant)
        }
    }
}

/** One of a few views: the group's outer corners are large, the ones between small, whatever is chosen. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RowScope.ViewButton(text: String, chosen: Boolean, first: Boolean = false, last: Boolean = false, onClick: () -> Unit) {
    val outer = MaterialTheme.shapes.large as CornerBasedShape
    val inner = MaterialTheme.shapes.small as CornerBasedShape
    val start = if (first) outer else inner
    val end = if (last) outer else inner
    val shape = inner.copy(topStart = start.topStart, bottomStart = start.bottomStart, topEnd = end.topEnd, bottomEnd = end.bottomEnd)
    ToggleButton(
        chosen, { onClick() }, Modifier.weight(1f).height(40.dp), shapes = ToggleButtonShapes(shape, shape, shape),
        colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright),
    ) { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Asks for one line. [use] takes it, or says what is wrong with it. */
@Composable
internal fun AddressDialog(title: String, start: String, label: String?, support: String?, onDismiss: () -> Unit, use: (String) -> String?) {
    var text by remember { mutableStateOf(start) }
    var wrong by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it; wrong = null }, Modifier.fillMaxWidth(), singleLine = true, isError = wrong != null,
                label = label?.let { { Text(it) } }, supportingText = (wrong ?: support)?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = {
                wrong = use(text.trim())
                if (wrong == null) onDismiss()
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
internal fun tunnelStatus(tunnel: Tunnel, protecting: Boolean, state: NetworkState): String {
    val now = state.tunnels.firstOrNull { it.id == tunnel.id }
    return when {
        !tunnel.enabled || !protecting -> stringResource(R.string.network_tunnel_off)
        state.phase != Phase.On || now == null -> stringResource(R.string.network_starting)
        now.paused -> stringResource(R.string.network_tunnel_paused)
        now.error.isNotEmpty() -> stringResource(R.string.network_tunnel_error, now.error)
        now.up -> stringResource(R.string.network_tunnel_up)
        now.lastAnswer > 0 -> stringResource(R.string.network_tunnel_idle, ago(now.lastAnswer))
        else -> stringResource(R.string.network_tunnel_waiting)
    }
}
