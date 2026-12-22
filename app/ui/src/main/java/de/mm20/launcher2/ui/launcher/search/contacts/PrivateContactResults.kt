package de.mm20.launcher2.ui.launcher.search.contacts

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.preferences.search.ContactSearchSettings
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.search.common.list.ListItemSurface
import local.escale.integrations.Integrations
import local.escale.integrations.PrivateContact
import org.koin.compose.koinInject

/** Contacts that only the app Contacts has. A tap opens them there. */
fun LazyListScope.PrivateContactResults(contacts: List<PrivateContact>, reverse: Boolean) {
    itemsIndexed(contacts, key = { _, contact -> "private-contact-${contact.id}" }, contentType = { _, _ -> "private-contact" }) { i, contact ->
        ListItemSurface(isFirst = i == 0, isLast = i == contacts.lastIndex, reverse = reverse) { PrivateContactRow(contact) }
    }
}

@Composable
private fun PrivateContactRow(contact: PrivateContact) {
    val context = LocalContext.current
    val integrations: Integrations = koinInject()
    val callOnTap by koinInject<ContactSearchSettings>().callOnTap.collectAsStateWithLifecycle(false)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { context.tryStartActivity(integrations.openPrivateContact(contact)) }
            .padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ContactAvatar(contact.name, Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Text(contact.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                contact.number.ifEmpty { stringResource(R.string.contact_private) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (contact.number.isNotEmpty()) IconButton(onClick = { context.tryStartActivity(integrations.call(contact.number, now = callOnTap)) }) {
            Icon(painterResource(R.drawable.call_24px), stringResource(R.string.contact_call, contact.name), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The [photo] of a person, or the letter of their [name] in the colors that Contacts and Phone give it too. */
@Composable
fun ContactAvatar(name: String, modifier: Modifier = Modifier, photo: Uri? = null) {
    val colors = MaterialTheme.colorScheme
    val (background, content) = when (Math.floorMod(name.hashCode(), 3)) {
        0 -> colors.primaryContainer to colors.onPrimaryContainer
        1 -> colors.secondaryContainer to colors.onSecondaryContainer
        else -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    Box(modifier.clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = content)
        if (photo != null) AsyncImage(photo, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}
