package de.mm20.launcher2.searchactions.actions

import android.content.Context
import android.content.Intent
import de.mm20.launcher2.ktx.tryStartActivity

/** Opens Escale's page for making codes with what was typed. */
data class MakeCodeAction(
    override val label: String,
    val text: String,
) : SearchAction {
    override val icon: SearchActionIcon = SearchActionIcon.Code
    override val iconColor: Int = 0
    override val customIcon: String? = null

    override fun start(context: Context) {
        context.tryStartActivity(
            Intent("local.escale.action.MAKE_CODE").setPackage(context.packageName).putExtra(Intent.EXTRA_TEXT, text)
        )
    }
}
