// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.syncthing

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.nutomic.syncthingandroid.model.CachedFolderStatus
import com.nutomic.syncthingandroid.model.Connection
import com.nutomic.syncthingandroid.model.Device
import com.nutomic.syncthingandroid.model.Folder
import com.nutomic.syncthingandroid.model.FolderStatus
import com.nutomic.syncthingandroid.model.SystemStatus
import com.nutomic.syncthingandroid.service.Constants
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.sync.SaveSheet
import de.mm20.launcher2.ui.sync.SyncthingShareActivity
import local.escale.syncthing.EngineOptions
import local.escale.syncthing.RunMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Syncthing's screens with sample values. */
class SyncthingScreensTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun page(file: String, content: @Composable () -> Unit) = shoot(file) {
        CompositionLocalProvider(LocalBackStack provides NavBackStack<NavKey>(SyncthingRoute), content = content)
    }

    /** What a sheet holds, on a sheet of its height. */
    private fun sheet(file: String, content: @Composable () -> Unit) = page(file) {
        Surface(Modifier.fillMaxWidth(), shape = BottomSheetDefaults.ExpandedShape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BottomSheetDefaults.DragHandle()
                content()
            }
        }
    }

    private fun main(file: String, state: MainState, tab: Tab) = page(file) { SyncthingMain(state, MainActions(), tab) {} }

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
    fun folder() = page("folder") {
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
    fun newFolder() = page("folder_new") {
        FolderScreen(FolderForm(id = "abcde-fghij", versioning = "staggered"), isNew = true, changed = false, saving = false, devices = emptyList(),
            canWrite = true, {}, {}, {}, {}, {}, {})
    }

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun device() = page("device") {
        DeviceScreen(
            DeviceForm(id = Samples.PHONE, name = "Laptop", introducer = true, folders = mapOf("photos" to "")),
            isNew = false, changed = false, saving = false, folders = listOf(Choice("photos", "Camera"), Choice("notes", "Notes")),
            seen = null, connection = "192.168.1.20:22000" to "v2.2.0", {}, {}, {}, {}, {},
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h1300dp-xhdpi")
    fun newDevice() = page("device_new") {
        DeviceScreen(
            DeviceForm(), isNew = true, changed = false, saving = false, folders = emptyList(),
            seen = listOf(Seen(Samples.PHONE, "192.168.1.20:22000")), connection = null, {}, {}, {}, {}, {},
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun runConditions() = page("run_conditions") {
        RunConditionsScreen(RunConditions(chosenWifi = false, mobile = true, minimumBattery = 20, schedule = true)) {}
    }

    @Test
    @Config(qualifiers = "w360dp-h1100dp-xhdpi")
    fun conditions() = page("conditions") {
        SyncConditionsScreen(
            "Camera",
            SyncConditions(whitelistAllowed = true, whitelist = true, networks = listOf("\"Home\"", "\"Office\""),
                chosen = setOf("\"Home\""), meteredAllowed = true, power = Constants.PowerSource.CHARGER_BATTERY),
        ) {}
    }

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun options() = page("options") { OptionsScreen(EngineOptions(deviceName = "Phone", localDiscovery = true, globalDiscovery = true)) { _, _ -> } }

    @Test
    fun recentChanges() = page("changes") {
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
    @Config(qualifiers = "w360dp-h1400dp-xhdpi")
    fun advanced() = advanced("advanced", Advanced(), EngineInfo("v2.2.0", "key", 38_400_000))

    @Test
    @Config(qualifiers = "w360dp-h1400dp-xhdpi")
    fun advancedInUse() = advanced(
        "advanced_used",
        Advanced(socks = "socks5://192.168.0.1:1080", verbose = true, facilities = setOf("model", "connections", "scanner"), environment = "GOMAXPROCS=2 STHASHING=minio"),
        EngineInfo(), bundling = true,
    )

    private fun advanced(file: String, now: Advanced, info: EngineInfo, bundling: Boolean = false) =
        page(file) { AdvancedScreen(now, info, setOf("model"), bundling, {}, {}, {}, {}) }

    @Test
    fun traceChoice() = page("advanced_trace") {
        ChooseDialog("STTRACE Options", listOf("connections", "db", "model", "scanner").map { it to it }, setOf("model"), onDismiss = {}) {}
    }

    @Test
    fun webLoading() = page("web_loading") { WebScreen(WebState.Loading, {}, {}) {} }

    @Test
    fun webFailed() = page("web_failed") { WebScreen(WebState.Failed("net::ERR_CONNECTION_REFUSED (-6)"), {}, {}) {} }

    @Test
    fun webStopped() = page("web_stopped") { WebScreen(WebState.Stopped, {}, {}) {} }

    private val targets = listOf(
        SyncthingShareActivity.Target("photos", "Camera", "/storage/emulated/0/DCIM/Camera", ""),
        SyncthingShareActivity.Target("notes", "Notes", "/storage/emulated/0/Notes", "Inbox/2026"),
    )

    private fun save(file: String, files: List<String>?, targets: List<SyncthingShareActivity.Target>?) =
        sheet(file) { SaveSheet(files, targets, "notes", {}, {}, {}) { _, _, _ -> } }

    @Test
    fun saveOne() = save("save_one", listOf("Invoice December 2026.pdf"), targets)

    @Test
    fun saveMany() = save("save_many", List(5) { "IMG_20261223_10150$it.jpg" }, targets)

    @Test
    fun saveWithoutFolder() = save("save_no_folder", listOf("Invoice.pdf"), emptyList())

    @Test
    fun saveLoading() = save("save_loading", null, null)

    @Test
    fun pickSubfolder() {
        val root = File(context.cacheDir, "Notes")
        for (name in listOf("Archive", "Inbox", "Projects")) File(root, name).mkdirs()
        page("save_subfolder") { LocalFolderDialog(File(root, "").path, root = root.path, onPick = {}) {} }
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
