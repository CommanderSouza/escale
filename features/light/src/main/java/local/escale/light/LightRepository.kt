package local.escale.light

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.annotation.RequiresApi
import de.mm20.launcher2.backup.Backupable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import local.escale.theme.ThemePublisher
import java.io.File
import java.io.IOException

/** The settings of the notification light. */
class LightRepository internal constructor(private val context: Context, internal val themes: ThemePublisher) : Backupable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val file = AtomicFile(File(context.filesDir, "light.json"))

    private val _config = MutableStateFlow(runCatching { json.decodeFromString<LightConfig>(file.readFully().decodeToString()).checked() }.getOrDefault(LightConfig()))
    val config: StateFlow<LightConfig> = _config.asStateFlow()

    // Sliders change it many times a second; only the newest needs to reach the disk
    private val unsaved = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch { for (change in unsaved) save(config.value) }
    }

    fun update(block: (LightConfig) -> LightConfig) {
        _config.update { block(it).checked() }
        unsaved.trySend(Unit)
    }

    private fun save(config: LightConfig) {
        val stream = file.startWrite()
        try {
            stream.write(json.encodeToString(config).toByteArray())
            file.finishWrite(stream)
        } catch (e: IOException) {
            file.failWrite(stream)
            Log.e("Escale", "Could not save the notification light", e)
        }
    }

    /** Posts a notification that lights up under any setting, to check that everything works. */
    @RequiresApi(31)
    fun test() {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(TEST_CHANNEL_ID, context.getString(R.string.light_name), NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(
            TEST_CHANNEL_ID, 1,
            Notification.Builder(context, TEST_CHANNEL_ID)
                .setSmallIcon(R.drawable.wb_incandescent_24px)
                .setContentTitle(context.getString(R.string.light_test_title))
                .setContentText(context.getString(R.string.light_test_text))
                .setColor(themes.accent)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** Without the positions: they are pixels of this phone's screen. */
    override suspend fun backup(toDir: File) = withContext(Dispatchers.IO) {
        File(toDir, BACKUP).writeText(json.encodeToString(config.value.copy(ring = null, ripple = null, radar = null, dot = null, cutout = null)))
    }

    override suspend fun restore(fromDir: File) = withContext(Dispatchers.IO) {
        val saved = File(fromDir, BACKUP).takeIf { it.exists() } ?: return@withContext
        val restored = runCatching { json.decodeFromString<LightConfig>(saved.readText()) }.getOrNull() ?: return@withContext
        update { restored.copy(ring = it.ring, ripple = it.ripple, radar = it.radar, dot = it.dot, cutout = it.cutout) }
    }

    private companion object {
        const val BACKUP = "light.0000"
    }
}

/** A file from elsewhere can hold a pulse that would divide by zero or flash dangerously fast. */
private fun LightConfig.checked() = copy(
    pulse = Pulse(pulse.periodMs.coerceIn(PULSE_PERIODS.first(), PULSE_PERIODS.last()), pulse.blinks.coerceIn(1, 10), pulse.pauseMs.coerceIn(0, PULSE_PAUSES.last())),
    edgeThickness = edgeThickness.coerceIn(EDGE_MIN, EDGE_MAX),
    ringLineScale = ringLineScale.coerceIn(LINE_SCALE_MIN, LINE_SCALE_MAX),
    rippleLineScale = rippleLineScale.coerceIn(LINE_SCALE_MIN, LINE_SCALE_MAX),
    radarLineScale = radarLineScale.coerceIn(LINE_SCALE_MIN, LINE_SCALE_MAX),
    cutoutLineScale = cutoutLineScale.coerceIn(LINE_SCALE_MIN, LINE_SCALE_MAX),
)
