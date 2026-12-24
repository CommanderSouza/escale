// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.app.Application
import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.robolectric.RuntimeEnvironment
import com.github.takahirom.roborazzi.captureRoboImage
import com.nutomic.syncthingandroid.model.CachedFolderStatus
import com.nutomic.syncthingandroid.model.Connection
import com.nutomic.syncthingandroid.model.Device
import com.nutomic.syncthingandroid.model.Folder
import com.nutomic.syncthingandroid.model.FolderStatus
import com.nutomic.syncthingandroid.model.SystemStatus
import com.nutomic.syncthingandroid.service.Constants
import de.mm20.launcher2.preferences.preferencesModule
import de.mm20.launcher2.themes.DefaultThemeId
import de.mm20.launcher2.themes.colors.DefaultDarkColorScheme
import de.mm20.launcher2.themes.colors.DefaultLightColorScheme
import de.mm20.launcher2.themes.colors.EmptyCorePalette
import de.mm20.launcher2.themes.shapes.CornerStyle
import de.mm20.launcher2.themes.shapes.Shape
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.theme.colorscheme.darkColorSchemeOf
import de.mm20.launcher2.ui.theme.colorscheme.lightColorSchemeOf
import de.mm20.launcher2.ui.theme.shapes.shapesOf
import local.escale.syncthing.EngineOptions
import local.escale.syncthing.RunMode
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * Syncthing's screens with sample values, drawn on the JVM in light and dark and with Escale's
 * square and round corners. `gradle :app:ui:recordRoborazziDebug` draws them into
 * build/screenshots.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
class SyncthingScreensTest(private val dark: Boolean, private val corner: Int) {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        // The colours ask Escale's settings whether to use the device's palette.
        startKoin {
            androidContext(context)
            modules(preferencesModule)
        }
    }

    @After
    fun tearDown() = stopKoin()

    private fun shoot(file: String, content: @Composable () -> Unit) =
        captureRoboImage("build/screenshots/${file}_${if (dark) "dark" else "light"}_r$corner.png") { Themed(content) }

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val colors = de.mm20.launcher2.themes.colors.Colors(
            id = DefaultThemeId, builtIn = true, name = "", corePalette = EmptyCorePalette,
            lightColorScheme = DefaultLightColorScheme, darkColorScheme = DefaultDarkColorScheme,
        )
        val shapes = de.mm20.launcher2.themes.shapes.Shapes(
            id = DefaultThemeId, builtIn = true, name = "",
            baseShape = Shape(corners = CornerStyle.Rounded, radii = intArrayOf(corner, corner, corner, corner)),
        )
        CompositionLocalProvider(LocalBackStack provides NavBackStack<NavKey>(SyncthingRoute)) {
            MaterialExpressiveTheme(
                if (isSystemInDarkTheme()) darkColorSchemeOf(colors) else lightColorSchemeOf(colors), shapes = shapesOf(shapes), content = content,
            )
        }
    }

    private fun main(file: String, state: MainState, tab: Tab) = shoot(file) { SyncthingMain(state, MainActions(), tab) {} }

    @Test
    fun folders() = main("folders", Samples.state(context), Tab.Folders)

    @Test
    fun devices() = main("devices", Samples.state(context), Tab.Devices)

    @Test
    fun status() = main("status", Samples.state(context), Tab.Status)

    @Test
    fun statusPaused() = main("status_paused", Samples.paused(context), Tab.Status)

    @Test
    fun noFolders() = main("folders_empty", Samples.state(context).copy(folders = emptyList()), Tab.Folders)

    @Test
    fun noDevices() = main("devices_empty", Samples.state(context).copy(devices = emptyList()), Tab.Devices)

    @Test
    @Config(qualifiers = "w360dp-h1900dp-xhdpi")
    fun folder() = shoot("folder") {
        FolderScreen(
            FolderForm(
                id = "photos-7k2wq", label = "Camera", path = "/storage/emulated/0/DCIM/Camera", shared = mapOf("AAA" to "", "BBB" to "secret"),
                ignore = "(?d).thumbnails\n*.tmp", conditions = true,
            ),
            isNew = false, changed = true, saving = false, devices = listOf(Choice("AAA", "Laptop"), Choice("BBB", "Home server"), Choice("CCC", "Steam Deck")),
            canWrite = true, {}, {}, {}, {}, {}, {},
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun newFolder() = shoot("folder_new") {
        FolderScreen(FolderForm(id = "abcde-fghij", versioning = "staggered"), isNew = true, changed = false, saving = false, devices = emptyList(),
            canWrite = true, {}, {}, {}, {}, {}, {})
    }

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun device() = shoot("device") {
        DeviceScreen(
            DeviceForm(id = Samples.PHONE, name = "Laptop", introducer = true, folders = mapOf("photos" to "")),
            isNew = false, changed = false, saving = false, folders = listOf(Choice("photos", "Camera"), Choice("notes", "Notes")),
            seen = null, connection = "192.168.1.20:22000" to "v2.2.0", {}, {}, {}, {}, {},
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h1300dp-xhdpi")
    fun newDevice() = shoot("device_new") {
        DeviceScreen(
            DeviceForm(), isNew = true, changed = false, saving = false, folders = emptyList(),
            seen = listOf(Seen(Samples.PHONE, "192.168.1.20:22000")), connection = null, {}, {}, {}, {}, {},
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun runConditions() = shoot("run_conditions") {
        RunConditionsScreen(RunConditions(chosenWifi = false, mobile = true, minimumBattery = 20, schedule = true)) {}
    }

    @Test
    @Config(qualifiers = "w360dp-h1100dp-xhdpi")
    fun conditions() = shoot("conditions") {
        SyncConditionsScreen(
            "Camera",
            SyncConditions(whitelistAllowed = true, whitelist = true, networks = listOf("\"Home\"", "\"Office\""),
                chosen = setOf("\"Home\""), meteredAllowed = true, power = Constants.PowerSource.CHARGER_BATTERY),
        ) {}
    }

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun options() = shoot("options") { OptionsScreen(EngineOptions(deviceName = "Phone", localDiscovery = true, globalDiscovery = true)) { _, _ -> } }

    @Test
    fun recentChanges() = shoot("changes") {
        val now = System.currentTimeMillis()
        ChangesScreen(
            listOf(
                Change("IMG_20261223_101500.jpg", "Camera", "Phone", now - 60_000, directory = false, deleted = false, added = true, path = "/a"),
                Change("Tasks.md", "Notes › ToDo Lists", "Laptop", now - 4 * 3_600_000, directory = false, deleted = false, added = false, path = "/b"),
                Change("Old drafts", "Notes", "Laptop", now - 26 * 3_600_000, directory = true, deleted = true, added = false, path = ""),
            ),
        ) {}
    }

    @Test
    fun foldersMapToTheirStates() {
        val folders = Samples.state(context).folders!!
        assertEquals(listOf(Tone.Busy, Tone.Good, Tone.Problem, Tone.Paused, Tone.Waiting), folders.map { it.tone })
        assertEquals(0.42f, folders[0].progress)
        assertNull(folders[1].progress)
        assertEquals(true, folders[2].canOverride)
        assertEquals(2, folders[1].conflicts)
    }

    @Test
    fun aFormKeepsWhatItDoesNotShow() {
        val folder = Folder().apply { id = "x"; markerName = ".marker"; rescanIntervalS = 77 }
        FolderForm(id = "x", label = " Notes ", path = "/p", type = Constants.FOLDER_TYPE_SEND_ONLY).applyTo(folder)
        assertEquals(listOf("Notes", "/p", ".marker", 77), listOf(folder.label, folder.path, folder.markerName, folder.rescanIntervalS))
        assertEquals(listOf("tcp://10.0.0.1:22000", "dynamic"), parseAddresses("tcp://10.0.0.1:22000, dynamic"))
        assertEquals(listOf("dynamic"), parseAddresses(" "))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} corner={1}")
        fun parameters() = listOf(arrayOf<Any>(false, 12), arrayOf<Any>(true, 0))
    }
}

/** Folders and devices in every state the cards show, made through [Cards] like the real ones. */
internal object Samples {
    private const val NOW = 1_766_500_000_000L // 2025-12-23, 14:26 UTC
    const val PHONE = "MFZWI3D-BONSGYC-YLTMRWG-C43ENR5-QXGZDMM-FZWI3DP-BONSGYY-LTMRWAD"

    private fun time(minutesAgo: Long) = java.time.Instant.ofEpochMilli(NOW - minutesAgo * 60_000).toString()

    private fun folder(id: String, label: String, path: String, type: String = Constants.FOLDER_TYPE_SEND_RECEIVE,
                       paused: Boolean = false, devices: Int = 2) = Folder().apply {
        this.id = id
        this.label = label
        this.path = path
        this.type = type
        this.paused = paused
        repeat(devices) { n -> addDevice(Device().apply { deviceID = "device-$n" }) }
    }

    private fun status(state: String, files: Long, bytes: Long, changedMinutesAgo: Long = 5) = FolderStatus().apply {
        this.state = state
        globalFiles = files
        inSyncFiles = files
        globalBytes = bytes
        inSyncBytes = bytes
        stateChanged = time(changedMinutesAgo)
    }

    fun folders(context: Context): List<FolderCard> = listOf(
        Cards.folder(context, folder("photos", "Camera", "/storage/emulated/0/DCIM/Camera"),
            status("syncing", 1840, 6_420_000_000).apply { inSyncFiles = 1620; inSyncBytes = 4_100_000_000 },
            CachedFolderStatus().apply { completion = 42.0; lastItemFinishedTime = time(1) }),
        Cards.folder(context, folder("notes", "Notes", "/storage/emulated/0/Notes"),
            status("idle", 312, 48_000_000, 12),
            CachedFolderStatus().apply { discoveredConflictFiles = arrayOf("Tasks.sync-conflict-1.md", "Shop.sync-conflict-2.md") }),
        Cards.folder(context, folder("backup", "Backups", "/storage/emulated/0/Backup", Constants.FOLDER_TYPE_SEND_ONLY),
            status("idle", 96, 2_300_000_000, 180).apply { needFiles = 3 },
            CachedFolderStatus()),
        Cards.folder(context, folder("music", "Music", "/storage/emulated/0/Music", Constants.FOLDER_TYPE_RECEIVE_ONLY, paused = true),
            status("idle", 2210, 14_800_000_000), CachedFolderStatus()),
        Cards.folder(context, folder("docs", "Documents", "/storage/emulated/0/Documents", devices = 1),
            status("idle", 58, 12_000_000, 60 * 26), CachedFolderStatus()),
    )

    fun devices(context: Context): List<DeviceCard> = listOf(
        Cards.device(context, Device().apply { deviceID = "AAA"; name = "Laptop" }, listOf("Camera", "Notes", "Backups"), time(0),
            Connection().apply { connected = true; inBits = 18_400_000; outBits = 240_000 }, 64, 2_350_000_000.0),
        Cards.device(context, Device().apply { deviceID = "BBB"; name = "Home server" }, listOf("Backups", "Music"), time(0),
            Connection().apply { connected = true; inBits = 8_000; outBits = 4_000 }, 100, 0.0),
        Cards.device(context, Device().apply { deviceID = "CCC"; name = "Steam Deck" }, listOf("Music"), time(60 * 50),
            Connection(), 100, 120_000_000.0),
        Cards.device(context, Device().apply { deviceID = "DDD"; name = "Work laptop"; paused = true }, emptyList(), time(60 * 24 * 9),
            null, 100, 0.0),
    )

    fun state(context: Context) = MainState(
        service = Service.Running,
        runMode = RunMode.Follow,
        folders = folders(context),
        devices = devices(context),
        status = Cards.status(
            context,
            "Syncthing is allowed to run on WiFi and WiFi is currently connected.\n" +
                "Syncthing is allowed to run on non-metered WiFi connections. The active WiFi connection is non-metered.",
            SystemStatus().apply { uptime = 3 * 3600 + 39 * 60; sys = 96_000_000; discoveryMethods = 5; discoveryErrors = mapOf("a" to "x", "b" to "y") },
            Connection().apply { inBits = 18_400_000; outBits = 240_000; inBytesTotal = 4_100_000_000; outBytesTotal = 820_000_000 },
            PHONE,
        ),
        totalProgress = 42,
        now = NOW,
    )

    fun paused(context: Context) = state(context).copy(
        service = Service.Stopped,
        runMode = RunMode.Stop,
        totalProgress = null,
        status = Cards.status(context, "Syncthing is not running because you forced it to stop regardless of the run conditions.", null, null, PHONE),
    )
}
