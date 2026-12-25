// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.searchactions.builders

import android.content.Context
import de.mm20.launcher2.searchactions.TextClassificationResult
import de.mm20.launcher2.searchactions.actions.SearchAction
import de.mm20.launcher2.searchactions.actions.SearchActionIcon
import de.mm20.launcher2.searchactions.actions.SearchInAppAction
import de.mm20.launcher2.searchactions.actions.SearchableApp

/** Offers to search in [app] while it is installed. */
class SearchInAppActionBuilder(private val app: SearchableApp) : SearchActionBuilder {
    override val label: String = app.label
    override val icon: SearchActionIcon = app.icon
    override val key: String = keyOf(app)

    override fun build(context: Context, classifiedQuery: TextClassificationResult): SearchAction? =
        if (app.isInstalled(context)) SearchInAppAction(app, classifiedQuery.text) else null

    companion object {
        private fun keyOf(app: SearchableApp) = app.name.lowercase()

        /** The builder saved as [key], if it is one of these. */
        internal fun from(key: String) = SearchableApp.entries.find { keyOf(it) == key }?.let(::SearchInAppActionBuilder)
    }
}
