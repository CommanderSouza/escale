package de.mm20.launcher2.ui.launcher.widgets.clock.parts

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import local.escale.integrations.Answer
import local.escale.integrations.Integrations
import local.escale.integrations.SyncStatus

/** Under the clock while one of Navette's folders failed or has conflicts to settle; a tap opens it. */
class SyncPartProvider(private val integrations: Integrations) : PartProvider {
    private val status = mutableStateOf<SyncStatus?>(null)

    override fun getRanking(context: Context): Flow<Int> = integrations.syncStatus().map {
        status.value = (it as? Answer.Ready)?.value
        if (status.value?.troubled != null) 40 else 0
    }.onStart { emit(0) } // the other parts are not shown until each has answered

    @Composable
    override fun Component(compactLayout: Boolean) {
        val context = LocalContext.current
        val status by status
        val folder = status?.troubled ?: return
        TextButton(
            onClick = { context.tryStartActivity(integrations.openFolder(folder)) },
            colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
        ) {
            Icon(
                painterResource(R.drawable.sync_problem_24px),
                contentDescription = null,
                modifier = if (compactLayout) Modifier.padding(end = 8.dp).size(32.dp) else Modifier,
            )
            Text(
                if (folder.failed) stringResource(R.string.sync_needs_attention, folder.name)
                else status!!.conflicts.let { pluralStringResource(R.plurals.sync_conflicts, it, it) },
                modifier = Modifier.padding(start = 12.dp),
                style = if (compactLayout) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
