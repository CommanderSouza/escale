package de.mm20.launcher2.searchactions.builders

import android.content.Context
import de.mm20.launcher2.searchactions.R
import de.mm20.launcher2.searchactions.TextClassificationResult
import de.mm20.launcher2.searchactions.actions.MakeCodeAction
import de.mm20.launcher2.searchactions.actions.SearchAction
import de.mm20.launcher2.searchactions.actions.SearchActionIcon

class MakeCodeActionBuilder(
    override val label: String,
) : SearchActionBuilder {

    constructor(context: Context) : this(context.getString(R.string.scan_make))

    override val key: String
        get() = "code"

    override val icon: SearchActionIcon = SearchActionIcon.Code

    override fun build(context: Context, classifiedQuery: TextClassificationResult): SearchAction =
        MakeCodeAction(context.getString(R.string.scan_make), classifiedQuery.text)
}
