package de.mm20.launcher2.ui.launcher.search.vault

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import kotlinx.coroutines.launch
import local.escale.integrations.CopyResult
import local.escale.integrations.Integrations
import local.escale.integrations.VaultEntry
import local.escale.integrations.VaultEntry.Part
import org.koin.compose.koinInject

/** Items of the vault in Coffret. A tap has Coffret copy the password; Escale never sees it. */
fun LazyListScope.VaultResults(entries: List<VaultEntry>, reverse: Boolean) {
    itemsIndexed(entries, key = { _, entry -> "vault-${entry.id}" }, contentType = { _, _ -> "vault" }) { i, entry ->
        ListItemSurface(isFirst = i == 0, isLast = i == entries.lastIndex, reverse = reverse) { VaultRow(entry) }
    }
}

@Composable
private fun VaultRow(entry: VaultEntry) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    val scope = rememberCoroutineScope()

    fun open() = context.tryStartActivity(integrations.openVault(entry))
    fun copy(part: Part) {
        scope.launch {
            when (val result = integrations.copyFromVault(entry, part)) {
                // Newer systems show themselves that something was copied
                CopyResult.Copied -> if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.vault_copied, Toast.LENGTH_SHORT).show()
                is CopyResult.Ask -> context.show(result.page)
                CopyResult.Failed -> Toast.makeText(context, R.string.vault_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val copies = Part.Password in entry.offers
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClickLabel = stringResource(if (copies) R.string.vault_copy_password else R.string.vault_open),
                onLongClickLabel = stringResource(R.string.vault_open),
                onLongClick = { open() },
            ) { if (copies) copy(Part.Password) else open() }
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(
                when (entry.kind) {
                    VaultEntry.Kind.Login -> R.drawable.password_24px
                    VaultEntry.Kind.Note -> R.drawable.notes_24px
                    VaultEntry.Kind.Card -> R.drawable.credit_card_24px
                    VaultEntry.Kind.Identity -> R.drawable.person_24px
                    VaultEntry.Kind.SshKey, VaultEntry.Kind.Other -> R.drawable.key_24px
                }
            ),
            contentDescription = null, tint = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.detail.isNotEmpty()) Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (Part.Code in entry.offers) IconButton({ copy(Part.Code) }) { Icon(painterResource(R.drawable.timer_24px), stringResource(R.string.vault_copy_code)) }
        if (Part.User in entry.offers) IconButton({ copy(Part.User) }) { Icon(painterResource(R.drawable.person_24px), stringResource(R.string.vault_copy_user)) }
    }
}

/** Coffret's page may open because Escale, which is in front, allows it for this once. */
private fun Context.show(page: PendingIntent) {
    val options = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
    try {
        startIntentSender(page.intentSender, null, 0, 0, 0, options)
    } catch (_: IntentSender.SendIntentException) {
        Toast.makeText(this, R.string.vault_failed, Toast.LENGTH_SHORT).show()
    }
}
