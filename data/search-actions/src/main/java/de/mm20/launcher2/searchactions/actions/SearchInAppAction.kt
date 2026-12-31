// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.searchactions.actions

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Apps that can be opened on the results of a search. All but Store and Files do not take Android's own search intent. */
enum class SearchableApp(val label: String, val packageName: String, val icon: SearchActionIcon) {
    PipePipe("PipePipe", "InfinityLoop1309.NewPipeEnhanced", SearchActionIcon.Movie) {
        // The extras are those of NewPipe, which it is made from. It only looks at them while it is running, and
        // leaves out the ones it is started with. So it is started first, which does nothing when it runs already.
        override fun intents(context: Context, query: String): List<Intent>? {
            val start = context.packageManager.getLaunchIntentForPackage(packageName) ?: return null
            val search = Intent().setClassName(packageName, "org.schabi.newpipe.MainActivity")
                .putExtra("key_open_search", true)
                .putExtra("key_search_string", query)
                .putExtra("key_service_id", 0) // YouTube
            return listOf(start, search)
        }
    },
    Metrolist("Metrolist", "com.metrolist.music", SearchActionIcon.Music) {
        override fun intents(context: Context, query: String): List<Intent>? {
            if (!isInstalled(context)) return null
            val address = Uri.parse("https://music.youtube.com/search").buildUpon().appendQueryParameter("q", query).build()
            return listOf(Intent(Intent.ACTION_VIEW, address).setPackage(packageName))
        }
    },

    /** The family's own app store, Echoppe. */
    Store("Store", "local.echoppe.android", SearchActionIcon.Shopping) {
        override fun intents(context: Context, query: String) = androidSearch(context, query)
    },

    /** The family's own file manager, which looks in every folder, also of clouds and shares. */
    Files("Files", "local.files.android", SearchActionIcon.Folder) {
        override fun intents(context: Context, query: String) = androidSearch(context, query)
    };

    protected fun androidSearch(context: Context, query: String): List<Intent>? {
        if (!isInstalled(context)) return null
        return listOf(Intent(Intent.ACTION_SEARCH).setClassName(packageName, "$packageName.MainActivity").putExtra(SearchManager.QUERY, query))
    }

    fun isInstalled(context: Context) = context.packageManager.getLaunchIntentForPackage(packageName) != null

    /** What to start, one after the other, to search for [query]; null when the app is not here. */
    abstract fun intents(context: Context, query: String): List<Intent>?
}

/** Searches in [app]. */
data class SearchInAppAction(
    val app: SearchableApp,
    val query: String,
) : SearchAction {
    override val label: String = app.label
    override val icon: SearchActionIcon = app.icon
    override val iconColor: Int = 0
    override val customIcon: String? = null

    override fun start(context: Context) {
        val intents = app.intents(context, query) ?: return
        intents.first().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivities(intents.toTypedArray())
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
}
