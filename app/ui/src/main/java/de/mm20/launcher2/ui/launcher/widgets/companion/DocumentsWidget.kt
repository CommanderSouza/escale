// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.companion

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import local.escale.integrations.CompanionApp
import local.escale.integrations.Integrations
import local.escale.integrations.RecentDocument
import org.koin.compose.koinInject

@Composable
internal fun DocumentsContent() {
    val integrations: Integrations = koinInject()
    val context = LocalContext.current
    val answer by remember { integrations.recentDocuments(5) }.collectAsStateWithLifecycle(null)
    Header(stringResource(R.string.widget_name_documents)) {
        Action(R.drawable.construction_24px, stringResource(R.string.documents_tools), integrations.pdfTools())
        Action(R.drawable.folder_open_24px, stringResource(R.string.documents_open), integrations.pickDocument())
        OpenApp(CompanionApp.Documents)
    }
    WhenReady(answer, CompanionApp.Documents) { documents -> DocumentsTile(documents) { context.tryStartActivity(integrations.openDocument(it)) } }
}

/** What was opened lately in Documents, the starred ones first; a tap opens one where it was left. */
@Composable
internal fun DocumentsTile(documents: List<RecentDocument>, onOpen: (RecentDocument) -> Unit) = Tile {
    if (documents.isEmpty()) Hint(stringResource(R.string.documents_none))
    for (document in documents) Row(
        Modifier.fillMaxWidth().clickable { onOpen(document) }.padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(
                when (document.kind) {
                    RecentDocument.Kind.Pdf -> R.drawable.picture_as_pdf_24px
                    RecentDocument.Kind.Words -> R.drawable.description_24px
                    RecentDocument.Kind.Sheet -> R.drawable.table_24px
                    RecentDocument.Kind.Slides -> R.drawable.slideshow_24px
                    RecentDocument.Kind.Text -> R.drawable.article_24px
                    RecentDocument.Kind.Web -> R.drawable.language_24px
                }
            ),
            null, tint = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(document.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val time = if (document.opened > 0) DateUtils.getRelativeTimeSpanString(document.opened, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() else ""
            Text(
                listOf(document.folder, time).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (document.star) Icon(painterResource(R.drawable.star_24px_filled), stringResource(R.string.documents_starred), Modifier.size(20.dp), MaterialTheme.colorScheme.tertiary)
    }
}
