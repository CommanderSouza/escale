// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.search.calculator

import android.content.ClipData
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import kotlinx.coroutines.launch
import local.escale.integrations.Calculation
import local.escale.integrations.Integrations
import org.koin.compose.koinInject

/** The answer of the app Calculator, laid out like Escale's own. A tap opens it there, to go on with. */
@Composable
fun CalculationItem(calculation: Calculation) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val integrations: Integrations = koinInject()

    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClickLabel = stringResource(R.string.calculation_open),
                onLongClickLabel = stringResource(R.string.calculation_copy),
                onLongClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipData.newPlainText(null, calculation.copy).toClipEntry())
                        // Newer systems show themselves that something was copied
                        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.scan_copied, Toast.LENGTH_SHORT).show()
                    }
                },
            ) { context.tryStartActivity(integrations.openCalculation(calculation)) }
            .padding(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                calculation.formula, Modifier.weight(1f).alignByBaseline(), MaterialTheme.colorScheme.secondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
            )
            calculation.degrees?.let {
                Text(
                    stringResource(if (it) R.string.calculation_degrees else R.string.calculation_radians), Modifier.alignByBaseline(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Text("= ${calculation.result}", Modifier.align(Alignment.End), style = MaterialTheme.typography.titleLarge)
    }
}
