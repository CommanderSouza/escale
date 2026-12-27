// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.search

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import de.mm20.launcher2.ui.utils.openWallpaperPicker
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class WallpaperPickerTest {
    private val app = RuntimeEnvironment.getApplication()
    private val home = Robolectric.buildActivity(android.app.Activity::class.java).get()

    @Before
    fun strict() = shadowOf(app).checkActivities(true)

    private fun install(name: ComponentName) = shadowOf(app.packageManager).run {
        addActivityIfNotPresent(name)
        addIntentFilterForActivity(name, IntentFilter(Intent.ACTION_SET_WALLPAPER).apply { addCategory(Intent.CATEGORY_DEFAULT) })
    }

    @Test
    fun `the system's wallpaper app opens without asking`() {
        install(ComponentName("local.gallery.android", "SetWallpaper"))
        install(ComponentName("com.android.wallpaper", "Picker"))
        home.openWallpaperPicker()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_SET_WALLPAPER, started.action)
        assertEquals("com.android.wallpaper", started.`package`)
    }

    @Test
    fun `without it, the apps that set a wallpaper are offered`() {
        install(ComponentName("local.gallery.android", "SetWallpaper"))
        // The chooser belongs to the system, which Robolectric does not have.
        shadowOf(app.packageManager).run {
            val chooser = ComponentName("android", "Chooser")
            addActivityIfNotPresent(chooser)
            addIntentFilterForActivity(chooser, IntentFilter(Intent.ACTION_CHOOSER).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        }
        home.openWallpaperPicker()
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(app).nextStartedActivity.action)
    }
}
