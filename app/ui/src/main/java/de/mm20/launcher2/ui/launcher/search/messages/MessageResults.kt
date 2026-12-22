package de.mm20.launcher2.ui.launcher.search.messages

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Badge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import de.mm20.launcher2.ui.launcher.search.contacts.ContactAvatar
import local.escale.integrations.Conversation
import local.escale.integrations.Integrations
import org.koin.compose.koinInject

/** Conversations and messages in Messages. A tap opens them there. */
fun LazyListScope.MessageResults(messages: List<Conversation>, reverse: Boolean) {
    itemsIndexed(messages, key = { _, it -> "message-${it.id}-${it.message}" }, contentType = { _, _ -> "message" }) { i, message ->
        ListItemSurface(isFirst = i == 0, isLast = i == messages.lastIndex, reverse = reverse) { MessageRow(message) }
    }
}

@Composable
fun MessageRow(conversation: Conversation, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    val unread = conversation.unread > 0
    Row(
        modifier
            .fillMaxWidth()
            .clickable { context.tryStartActivity(integrations.openConversation(conversation)) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ContactAvatar(conversation.title, Modifier.size(40.dp), conversation.photo)
        Column(Modifier.weight(1f)) {
            Text(
                conversation.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (unread) FontWeight.Bold else null,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                conversation.text.replace('\n', ' ').ifBlank { stringResource(R.string.messages_attachment) },
                style = MaterialTheme.typography.bodySmall,
                color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (conversation.message >= 0) 2 else 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                DateUtils.getRelativeTimeSpanString(conversation.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL).toString(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (unread) Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Text(conversation.unread.toString())
            }
        }
    }
}
