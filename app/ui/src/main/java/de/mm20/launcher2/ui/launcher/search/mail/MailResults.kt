package de.mm20.launcher2.ui.launcher.search.mail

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import de.mm20.launcher2.ui.launcher.search.contacts.ContactAvatar
import local.escale.integrations.Integrations
import local.escale.integrations.Mail
import org.koin.compose.koinInject

/** Mail in Courrier. A tap opens it there. */
fun LazyListScope.MailResults(mail: List<Mail>, reverse: Boolean) {
    itemsIndexed(mail, key = { _, it -> "mail-${it.id}" }, contentType = { _, _ -> "mail" }) { i, item ->
        ListItemSurface(isFirst = i == 0, isLast = i == mail.lastIndex, reverse = reverse) { MailRow(item) }
    }
}

/** One mail: the sender, the subject and the start of the text; a dot in the account's colour when unread. */
@Composable
fun MailRow(mail: Mail, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    Row(
        modifier
            .fillMaxWidth()
            .clickable { context.tryStartActivity(integrations.openMail(mail)) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ContactAvatar(mail.sender, Modifier.size(40.dp), null)
        Column(Modifier.weight(1f)) {
            Text(
                mail.sender,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (mail.unread) FontWeight.Bold else null,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                mail.subject.ifBlank { stringResource(R.string.mail_no_subject) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (mail.unread) FontWeight.Medium else null,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (mail.preview.isNotBlank()) Text(
                mail.preview.replace('\n', ' '),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                DateUtils.getRelativeTimeSpanString(mail.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL).toString(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (mail.unread) Box(Modifier.size(8.dp).background(Color(mail.color), CircleShape))
        }
    }
}
