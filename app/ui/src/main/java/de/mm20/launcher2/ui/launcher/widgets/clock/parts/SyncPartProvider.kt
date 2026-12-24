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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import local.escale.sync.FolderSync
import local.escale.sync.FolderSyncScreens
import local.escale.sync.SyncStatus
import local.escale.syncthing.Syncthing
import local.escale.syncthing.SyncthingScreens

/**
 * Under the clock while a synced folder failed or has conflicts to settle, or one of Syncthing's
 * folders failed; a tap opens it.
 */
class SyncPartProvider(private val folderSync: FolderSync, private val syncthing: Syncthing) : PartProvider {
    private val status = mutableStateOf<SyncStatus?>(null)
    private val failedInSyncthing = mutableStateOf<String?>(null)

    override fun getRanking(context: Context): Flow<Int> =
        combine(folderSync.overview(), syncthing.status) { folders, syncthing ->
            status.value = folders
            failedInSyncthing.value = syncthing.folders.firstOrNull { it.failed }?.name
            if (folders.troubled != null || failedInSyncthing.value != null) 40 else 0
        }.onStart { emit(0) } // the other parts are not shown until each has answered

    @Composable
    override fun Component(compactLayout: Boolean) {
        val context = LocalContext.current
        val status by status
        val failedInSyncthing by failedInSyncthing
        val folder = status?.troubled
        if (folder != null) Problem(
            if (folder.failed) stringResource(R.string.sync_needs_attention, folder.name)
            else status!!.conflicts.let { pluralStringResource(R.plurals.sync_conflicts, it, it) },
            compactLayout,
        ) { context.tryStartActivity(FolderSyncScreens.intent(context, folder.name)) }
        else failedInSyncthing?.let { name ->
            Problem(stringResource(R.string.sync_needs_attention, name), compactLayout) {
                context.tryStartActivity(SyncthingScreens.intent(context))
            }
        }
    }

    @Composable
    private fun Problem(text: String, compactLayout: Boolean, onClick: () -> Unit) {
        TextButton(
            onClick = onClick,
            colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
        ) {
            Icon(
                painterResource(R.drawable.sync_problem_24px),
                contentDescription = null,
                modifier = if (compactLayout) Modifier.padding(end = 8.dp).size(32.dp) else Modifier,
            )
            Text(
                text,
                modifier = Modifier.padding(start = 12.dp),
                style = if (compactLayout) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
