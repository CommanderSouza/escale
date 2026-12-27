// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.appmanager

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import de.mm20.launcher2.ui.R
import local.escale.shizuku.Background
import local.escale.shizuku.PhoneApp
import local.escale.shizuku.PhoneApps

/** What can be done to several apps at once. Those with a [question] ask it first. */
internal enum class Batch(
    @StringRes val label: Int, @DrawableRes val icon: Int, @StringRes val question: Int? = null, @StringRes val text: Int = 0,
    val fits: (PhoneApp) -> Boolean, val act: suspend PhoneApps.(String) -> String?,
) {
    Stop(R.string.appman_stop, R.drawable.close_24px, fits = { it.isOpen && !it.frozen }, act = { stop(it) }),
    Hold(
        R.string.appman_hold, R.drawable.battery_full_24px,
        fits = { it.isOpen && !it.frozen && it.background != Background.Never }, act = { background(it, Background.Never) },
    ),
    Freeze(
        R.string.appman_freeze, R.drawable.ac_unit_24px, R.string.appman_batch_freeze, R.string.appman_batch_freeze_text,
        fits = { it.isOpen && it.keep == null && !it.frozen }, act = { freeze(it, true) },
    ),
    Unfreeze(R.string.appman_unfreeze, R.drawable.light_mode_24px, fits = { it.mayUnfreeze }, act = { freeze(it, false) }),
    Clear(
        R.string.appman_clear, R.drawable.delete_forever_24px, R.string.appman_batch_clear, R.string.appman_batch_clear_text,
        fits = { it.isOpen }, act = { clear(it) },
    ),
    Uninstall(
        R.string.appman_uninstall, R.drawable.delete_24px, R.string.appman_batch_uninstall, R.string.appman_batch_uninstall_text,
        fits = { it.installed && it.keep == null }, act = { remove(it) },
    ),
}

/** Asks once for all, by name, and names those that stay as they are. */
@Composable
internal fun BatchDialog(batch: Batch, chosen: List<PhoneApp>, onDismiss: () -> Unit, onYes: () -> Unit) {
    val (fit, not) = chosen.partition(batch.fits)
    val risks = if (batch == Batch.Clear) emptyList() else fit.mapNotNull { app -> app.risk?.let { "${app.label}: ${stringResource(it.text)}" } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(batch.question!!)) },
        text = {
            Text(
                listOfNotNull(
                    fit.joinToString { it.label }, *risks.toTypedArray(), stringResource(batch.text),
                    if (not.isEmpty()) null else stringResource(R.string.appman_batch_not, not.joinToString { it.label }),
                ).joinToString("\n\n"),
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onYes() }) { Text(stringResource(batch.label)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
