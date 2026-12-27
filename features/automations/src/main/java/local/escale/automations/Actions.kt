// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.automations

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaScannerConnection
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.TelephonyManager
import android.view.KeyEvent
import android.widget.Toast
import androidx.core.location.LocationManagerCompat
import androidx.core.net.toUri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import local.escale.automations.core.Fit
import local.escale.automations.core.Step
import local.escale.automations.core.Template
import local.escale.automations.core.entries
import local.escale.network.Network
import local.escale.ntfy.Ntfy
import local.escale.ntfy.Problem
import local.escale.ntfy.core.isSafeLink
import local.escale.secrets.Secrets
import local.escale.shizuku.IHelper
import local.escale.shizuku.PhoneApps
import local.escale.shizuku.ShizukuAccess
import local.escale.shizuku.ShizukuState
import local.escale.sync.FolderSync
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.exp
import kotlin.math.roundToInt

/** Why a step did not work, for the user to read. */
internal class Failed(message: String) : Exception(message)

/** The run that a step is a part of. */
internal interface Here {
    /** The name of the automation, for what has no title of its own. */
    val name: String
    val id: String

    /** Puts the values into a text. */
    fun fill(text: String, fit: Fit = Fit.Plain): String

    /** Keeps a value; an empty one is none. */
    fun set(variable: String, value: String)
    fun note(text: String)
    suspend fun wait(millis: Long)

    /** What the step for another automation does. */
    fun other(id: String, what: String)
}

internal fun interface Doer {
    /** Throws [Failed] when it did not work. */
    suspend fun run(step: Step, here: Here)
}

/** Does what the steps say, but for those about the automation itself. */
internal class Actions(
    private val context: Context, private val needs: Needs, private val shizuku: ShizukuAccess, private val apps: PhoneApps, private val network: Network, private val ntfy: Ntfy,
    private val sync: FolderSync, private val notices: Notices,
) : Doer {
    private val main = Handler(Looper.getMainLooper())
    private val audio get() = context.getSystemService(AudioManager::class.java)

    override suspend fun run(step: Step, here: Here) {
        val kind = StepKind.of(step) ?: fail(R.string.auto_fail_unknown)
        if (step.isIncomplete()) fail(R.string.auto_fail_incomplete)
        fun text(key: String, fit: Fit = Fit.Plain) = here.fill(step[key], fit)

        /** For what must not lose its end without a word. */
        fun whole(key: String, fit: Fit = Fit.Plain) = text(key, fit).also { if (it.length >= Template.LONGEST) fail(R.string.auto_fail_big) }
        when (kind) {
            StepKind.Notify -> {
                need(Need.Notify)
                notices.show(here.id, text("title").ifBlank { here.name }, text("text"))
            }
            StepKind.Toast -> text("text").let { withContext(Dispatchers.Main) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
            StepKind.Speak -> speak(text("text"))
            StepKind.Ring -> play(step["sound"])
            StepKind.Vibrate -> vibrate((step["times"].toIntOrNull() ?: 1).coerceIn(1, 10))
            StepKind.Send -> send(step["topic"], text("text"))
            StepKind.Message -> open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", text("number").trim(), null)).putExtra("sms_body", text("text")))

            StepKind.Volume -> volume(step["of"], step["level"].toIntOrNull() ?: fail(R.string.auto_fail_incomplete))
            StepKind.Ringer -> guarded(Need.DoNotDisturb) {
                audio.ringerMode = when (step["mode"]) {
                    "silent" -> AudioManager.RINGER_MODE_SILENT
                    "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
                    else -> AudioManager.RINGER_MODE_NORMAL
                }
            }
            StepKind.Quiet -> {
                need(Need.DoNotDisturb)
                context.getSystemService(NotificationManager::class.java).setInterruptionFilter(
                    when (step["state"]) {
                        "off" -> NotificationManager.INTERRUPTION_FILTER_ALL
                        "alarms" -> NotificationManager.INTERRUPTION_FILTER_ALARMS
                        "all" -> NotificationManager.INTERRUPTION_FILTER_NONE
                        else -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    }
                )
            }
            StepKind.Media -> media(step["key"])

            StepKind.Brightness -> {
                val auto = step["auto"] == "true"
                setting(Settings.System.SCREEN_BRIGHTNESS_MODE, if (auto) 1 else 0)
                if (!auto) setting(Settings.System.SCREEN_BRIGHTNESS, brightness(step["level"].toIntOrNull() ?: 50))
            }
            StepKind.Timeout -> setting(Settings.System.SCREEN_OFF_TIMEOUT, (step["seconds"].toIntOrNull() ?: 60) * 1000)
            StepKind.Rotate -> setting(Settings.System.ACCELEROMETER_ROTATION, if (wanted(step) { Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1 }) 1 else 0)
            StepKind.Night -> helper { turn("night", step["state"] != "off") }
            StepKind.Light -> torch(step)
            // The key for it is the one that also turns the screen on.
            StepKind.Lock -> if (context.getSystemService(PowerManager::class.java).isInteractive) helper { lockScreen() }
            StepKind.Wake -> helper { wake() }
            StepKind.Shot -> {
                val name = "Escale_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                val file = "/storage/emulated/${Process.myUid() / 100_000}/Pictures/Screenshots/$name.png"
                helper { screenshot(file) }
                MediaScannerConnection.scanFile(context, arrayOf(file), null, null)
            }

            StepKind.Wifi -> turn("wifi", step) { context.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }
            StepKind.Mobile -> turn("mobile", step) { mobileIsOn() }
            StepKind.Bluetooth -> turn("bluetooth", step) { context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true }
            StepKind.Airplane -> turn("airplane", step) { Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1 }
            StepKind.Nfc -> turn("nfc", step) { NfcAdapter.getDefaultAdapter(context)?.isEnabled == true }
            StepKind.Location -> turn("location", step) { LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java)) }
            StepKind.Saver -> turn("saver", step) { context.getSystemService(PowerManager::class.java).isPowerSaveMode }
            StepKind.Restart -> {
                if (SystemClock.elapsedRealtime() < TimeUnit.MINUTES.toMillis(10)) fail(R.string.auto_fail_restart)
                helper { restart(step["how"] == "off") }
            }

            StepKind.Open -> open(context.packageManager.getLaunchIntentForPackage(step["app"]) ?: fail(R.string.auto_fail_no_app))
            StepKind.Close -> {
                awaitShizuku()
                apps.stop(step["app"])?.let { throw Failed(it) }
            }
            StepKind.Freeze -> {
                awaitShizuku()
                apps.freeze(step["app"], step["state"] != "off")?.let { throw Failed(it) }
            }
            StepKind.Link -> open(Intent(Intent.ACTION_VIEW, link(text("link", Fit.Link)).toUri()))
            StepKind.Home -> open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            StepKind.Intent -> intent(step, here)

            StepKind.Protection -> {
                val on = wanted(step) { network.enabled.value }
                if (on) need(Need.Vpn)
                network.setEnabled(on)
            }
            StepKind.Tunnel -> {
                val tunnel = network.config.value.tunnels.find { it.id.toString() == step["tunnel"] } ?: fail(R.string.auto_fail_no_tunnel)
                val on = wanted(step) { tunnel.enabled }
                if (on) need(Need.Vpn)
                network.changeTunnel(tunnel.id) { it.copy(enabled = on) }
                if (on && !network.enabled.value) network.setEnabled(true)
            }
            StepKind.Sync -> {
                val folder = step["folder"]
                if (folder.isNotEmpty() && sync.config.value.pairs.none { it.name == folder }) fail(R.string.auto_fail_no_folder)
                sync.start()
                if (folder.isEmpty()) sync.syncAll() else sync.syncNow(folder)
            }
            StepKind.Other -> here.other(step["automation"], step["do"])

            StepKind.Web -> {
                val answer = ask(step, link(text("link", Fit.Link)), whole("body", Fit.of(step["body"])))
                if (step["into"].isNotEmpty()) here.set(step["into"], answer)
            }
            StepKind.Read -> onFile(text("file")) { file ->
                if (!file.isFile) fail(R.string.auto_fail_no_file)
                if (file.length() > MOST) fail(R.string.auto_fail_big)
                here.set(step["into"], file.readText().trimEnd('\n'))
            }
            StepKind.Write -> onFile(text("file")) { file ->
                val line = whole("text") + "\n"
                file.parentFile?.mkdirs()
                if (step["how"] == "replace") file.writeText(line) else file.appendText(line)
            }
            StepKind.Copy -> text("text").let { withContext(Dispatchers.Main) { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(here.name, it)) } }

            StepKind.Wait -> here.wait((step["minutes"].toLongOrNull() ?: 0) * 60_000 + (step["seconds"].toLongOrNull() ?: 0) * 1000)
            StepKind.Set -> here.set(step["name"], text("value"))
            StepKind.Log -> here.note(text("text").take(LONGEST_LINE))
            StepKind.Stop -> Unit // the run itself ends
        }
    }

    private fun fail(message: Int, vararg values: Any): Nothing = throw Failed(context.getString(message, *values))

    private fun need(need: Need) {
        if (!needs.has(need)) fail(R.string.auto_fail_need, context.getString(need.label))
    }

    /** For what only needs a permission at times. */
    private inline fun guarded(need: Need, action: () -> Unit) = try {
        action()
    } catch (_: SecurityException) {
        fail(R.string.auto_fail_need, context.getString(need.label))
    }

    private inline fun wanted(step: Step, isOn: () -> Boolean) = when (step["state"]) {
        "off" -> false
        "toggle" -> !isOn()
        else -> true
    }

    // ---- Shizuku ----

    /** Right after Escale starts, it takes Shizuku a moment to say that it is there. */
    private suspend fun awaitShizuku() {
        shizuku.refresh()
        withTimeoutOrNull(3_000) { shizuku.state.first { it == ShizukuState.Ready } } ?: when (shizuku.state.value) {
            ShizukuState.NotInstalled -> fail(R.string.auto_fail_no_shizuku)
            ShizukuState.NotAllowed -> fail(R.string.shizuku_not_allowed)
            else -> fail(R.string.shizuku_not_running)
        }
    }

    private suspend fun helper(action: IHelper.() -> String?) {
        awaitShizuku()
        shizuku.use(action)?.let { throw Failed(it) }
    }

    private suspend inline fun turn(part: String, step: Step, isOn: () -> Boolean) {
        val on = wanted(step, isOn)
        helper { turn(part, on) }
        // Some of the commands say nothing when they do nothing, as without a SIM or while the phone charges.
        repeat(20) {
            if (isOn() == on) return
            delay(250)
        }
        fail(R.string.auto_fail_kept)
    }

    @SuppressLint("MissingPermission") // ACCESS_NETWORK_STATE is enough
    private fun mobileIsOn() = context.getSystemService(TelephonyManager::class.java).isDataEnabled

    // ---- Sound ----

    private suspend fun speak(text: String) {
        val ready = CompletableDeferred<Boolean>()
        val done = CompletableDeferred<Boolean>()
        val speech = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
        try {
            if (withTimeoutOrNull(10_000) { ready.await() } != true) fail(R.string.auto_fail_no_voice)
            speech.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    done.complete(true)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    done.complete(false)
                }
            })
            if (speech.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, "automation") != TextToSpeech.SUCCESS) fail(R.string.auto_fail_no_voice)
            if (withTimeoutOrNull(120_000) { done.await() } == false) fail(R.string.auto_fail_no_voice)
        } finally {
            speech.shutdown()
        }
    }

    /** Until its end, but no longer than half a minute: some ringtones never end. */
    private suspend fun play(sound: String) {
        val done = CompletableDeferred<Unit>()
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            player.setOnCompletionListener { done.complete(Unit) }
            withContext(Dispatchers.IO) {
                player.setDataSource(context, if (sound.isEmpty()) Settings.System.DEFAULT_NOTIFICATION_URI else sound.toUri())
                player.prepare()
            }
            player.start()
            withTimeoutOrNull(30_000) { done.await() }
        } catch (_: IOException) {
            fail(R.string.auto_fail_no_sound)
        } catch (_: SecurityException) { // a sound of an app that is gone
            fail(R.string.auto_fail_no_sound)
        } finally {
            player.release()
        }
    }

    private fun vibrate(times: Int) {
        val vibrator = context.getSystemService(Vibrator::class.java)
        val effect = VibrationEffect.createWaveform(LongArray(times * 2) { if (it % 2 == 0) 200 else 400 }.also { it[0] = 0 }, -1)
        // Android only lets an app in the background vibrate for something it wants to tell.
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
        else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
    }

    private fun volume(of: String, percent: Int) {
        val stream = when (of) {
            "ring" -> AudioManager.STREAM_RING
            "notification" -> AudioManager.STREAM_NOTIFICATION
            "alarm" -> AudioManager.STREAM_ALARM
            "call" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val least = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
        // Silent ringtones mean Do Not Disturb to some phones.
        guarded(Need.DoNotDisturb) { audio.setStreamVolume(stream, least + ((audio.getStreamMaxVolume(stream) - least) * percent.coerceIn(0, 100) / 100.0).roundToInt(), 0) }
    }

    private fun media(key: String) {
        val code = when (key) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "toggle" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PAUSE
        }
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) audio.dispatchMediaKeyEvent(KeyEvent(action, code))
    }

    // ---- Screen ----

    private fun setting(name: String, value: Int) {
        need(Need.Settings)
        if (!Settings.System.putInt(context.contentResolver, name, value)) fail(R.string.auto_fail_refused)
    }

    private suspend fun torch(step: Step) {
        val cameras = context.getSystemService(CameraManager::class.java)
        val camera = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: fail(R.string.auto_fail_no_torch)
        val now = CompletableDeferred<Boolean>()
        val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, on: Boolean) {
                if (id == camera) now.complete(on)
            }

            override fun onTorchModeUnavailable(id: String) {
                if (id == camera) now.complete(false)
            }
        }
        // Android tells at once how it is.
        cameras.registerTorchCallback(callback, main)
        try {
            val on = wanted(step) { withTimeoutOrNull(2_000) { now.await() } == true }
            cameras.setTorchMode(camera, on)
        } catch (_: android.hardware.camera2.CameraAccessException) {
            fail(R.string.auto_fail_torch_used)
        } finally {
            cameras.unregisterTorchCallback(callback)
        }
    }

    // ---- Apps ----

    private fun open(intent: Intent) {
        if (!needs.mayOpen()) fail(R.string.auto_fail_not_home)
        start(intent)
    }

    private fun start(intent: Intent) = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        fail(R.string.auto_fail_no_app)
    } catch (_: SecurityException) {
        fail(R.string.auto_fail_refused)
    }

    /** One that Android itself or a browser could be given; nothing that reaches into Escale's own files. */
    private fun link(text: String): String {
        val link = text.trim().let { if ("://" in it || it.substringBefore(':', "").matches(Regex("[a-z][a-z0-9+.-]*"))) it else "https://$it" }
        return if (isSafeLink(link)) link else fail(R.string.auto_fail_link)
    }

    /** Only to one app that was chosen, and never to Escale, whose own parts take no orders. */
    private fun intent(step: Step, here: Here) {
        val app = step["app"]
        if (app == context.packageName) fail(R.string.auto_fail_refused)
        val intent = Intent().setPackage(app)
        step["action"].trim().takeIf { it.isNotEmpty() }?.let(intent::setAction)
        step["class"].trim().takeIf { it.isNotEmpty() }?.let { intent.setClassName(app, if (it.startsWith('.')) app + it else it) }
        here.fill(step["data"], Fit.Link).takeIf { it.isNotBlank() }?.let { intent.data = link(it).toUri() }
        // Filled in one by one, so that a value from outside cannot bring another extra along.
        for (line in step["extras"].entries()) if ('=' in line) intent.putExtra(line.substringBefore('=').trim(), here.fill(line.substringAfter('=').trim()))
        if (step["to"] == "activity") return open(intent)
        try {
            context.sendBroadcast(intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
        } catch (_: SecurityException) {
            fail(R.string.auto_fail_refused)
        }
    }

    // ---- Web and files ----

    private suspend fun send(topic: String, text: String) {
        val to = ntfy.settings.first { it != null }?.topics?.find { it.id == topic } ?: fail(R.string.auto_fail_no_topic)
        when (ntfy.send(to, text)) {
            null -> Unit
            Problem.NoConnection -> fail(R.string.ntfy_problem_connection)
            Problem.Login -> fail(R.string.ntfy_problem_login)
            else -> fail(R.string.ntfy_problem_refused)
        }
    }

    private val client by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build() }

    private suspend fun ask(step: Step, link: String, body: String): String = withContext(Dispatchers.IO) {
        if (isLocal(link)) need(Need.LocalNetwork)
        val request = try {
            Request.Builder().url(link)
        } catch (_: IllegalArgumentException) {
            fail(R.string.auto_fail_link)
        }
        val method = step["method"].ifEmpty { "GET" }
        val isJson = body.trimStart().firstOrNull()?.let { it == '{' || it == '[' } == true
        request.method(method, if (method == "GET") null else body.toRequestBody((if (isJson) "application/json" else "text/plain; charset=utf-8").toMediaType()))
        if (step["token"].isNotEmpty()) request.header("Authorization", "Bearer " + (Secrets.decrypt(step["token"]) ?: fail(R.string.auto_fail_token)))
        try {
            client.newCall(request.build()).execute().use { answer ->
                if (!answer.isSuccessful) fail(R.string.auto_fail_status, answer.code)
                val source = answer.body.source()
                if (source.request(MOST + 1)) fail(R.string.auto_fail_big)
                source.readUtf8()
            }
        } catch (_: IOException) {
            fail(R.string.auto_fail_connection)
        }
    }

    /** Only in the storage that everyone can see, wherever a ".." may lead. */
    private suspend fun onFile(path: String, action: (File) -> Unit) = withContext(Dispatchers.IO) {
        need(Need.Files)
        val root = Environment.getExternalStorageDirectory().canonicalFile
        val name = path.trim().removePrefix(root.path).removePrefix("/sdcard/").trimStart('/')
        try {
            val file = File(root, name).canonicalFile
            if (name.isEmpty() || !file.startsWith(root) || file == root) fail(R.string.auto_fail_path)
            action(file)
        } catch (_: IOException) {
            fail(R.string.auto_fail_file)
        }
    }

    internal companion object {
        /** The largest file or answer that is read, in bytes. */
        const val MOST = 256 * 1024L

        /** Of a line in the log, in characters. */
        private const val LONGEST_LINE = 20_000

        /**
         * From a place on Android's slider to the value behind it, which is not in proportion: the eye is not either. The
         * same curve as Android's own BrightnessUtils, the Hybrid Log-Gamma one.
         */
        fun brightness(percent: Int): Int {
            val at = percent.coerceIn(0, 100) / 100.0
            val light = if (at <= 0.5) (at / 0.5) * (at / 0.5) else exp((at - 0.55991073) / 0.17883277) + 0.28466892
            return (1 + light / 12 * 254).roundToInt().coerceIn(1, 255)
        }
    }
}
