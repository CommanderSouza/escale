// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.search

import android.app.Application
import android.app.SearchManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import de.mm20.launcher2.searchactions.actions.SearchInAppAction
import de.mm20.launcher2.searchactions.actions.SearchableApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class SearchInAppsTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun install(name: ComponentName) = shadowOf(app.packageManager).run {
        addActivityIfNotPresent(name)
        addIntentFilterForActivity(name, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    /** In the order they were given; Robolectric notes activities started together from the last to the first. */
    private fun started() = generateSequence { shadowOf(app).nextStartedActivity }.toList().reversed()

    @Test
    fun `PipePipe is started, and then asked to search`() {
        val main = ComponentName("InfinityLoop1309.NewPipeEnhanced", "org.schabi.newpipe.MainActivity")
        install(main)
        SearchInAppAction(SearchableApp.PipePipe, "lo-fi & chill").start(app)
        val (start, search) = started()
        assertTrue(start.hasCategory(Intent.CATEGORY_LAUNCHER))
        assertEquals(main, search.component)
        assertTrue(search.getBooleanExtra("key_open_search", false))
        assertEquals("lo-fi & chill", search.getStringExtra("key_search_string"))
        assertEquals(0, search.getIntExtra("key_service_id", -1))
        assertNull(search.action)
    }

    @Test
    fun `Metrolist gets the address of a search`() {
        install(ComponentName("com.metrolist.music", "com.metrolist.android.MainActivity"))
        SearchInAppAction(SearchableApp.Metrolist, "lo-fi & chill").start(app)
        val search = started().single()
        assertEquals("com.metrolist.music", search.`package`)
        assertEquals("/search", search.data!!.path)
        assertEquals("lo-fi & chill", search.data!!.getQueryParameter("q"))
    }

    @Test
    fun `Store gets Android's own search`() {
        install(ComponentName("local.echoppe.android", "local.echoppe.android.MainActivity"))
        SearchInAppAction(SearchableApp.Store, "maps & more").start(app)
        val search = started().single()
        assertEquals(Intent.ACTION_SEARCH, search.action)
        assertEquals("local.echoppe.android.MainActivity", search.component!!.className)
        assertEquals("maps & more", search.getStringExtra(SearchManager.QUERY))
    }

    @Test
    fun `Weather gets it too, to look for a place`() {
        install(ComponentName("local.weather.android", "local.weather.android.MainActivity"))
        SearchInAppAction(SearchableApp.Weather, "Lisbon").start(app)
        val search = started().single()
        assertEquals(Intent.ACTION_SEARCH, search.action)
        assertEquals("local.weather.android.MainActivity", search.component!!.className)
        assertEquals("Lisbon", search.getStringExtra(SearchManager.QUERY))
    }

    @Test
    fun `an app that is not here is not started`() {
        for (it in SearchableApp.entries) SearchInAppAction(it, "x").start(app)
        assertTrue(started().isEmpty())
    }
}
