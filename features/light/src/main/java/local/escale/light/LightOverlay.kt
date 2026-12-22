package local.escale.light

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import local.escale.light.render.FRAME_MS
import local.escale.light.render.LightView
import local.escale.light.render.effectiveAnimation
import local.escale.light.render.lineThickness
import local.escale.light.render.pulseFor
import local.escale.light.render.pulseFrameDelay
import kotlin.random.Random
import local.escale.theme.ThemeSnapshot

/**
 * Covers the always-on display with black and draws the light on it, in a window that only an accessibility
 * service may open. While the light is turned off, nothing of this runs. [OverlayController] decides when to
 * draw. Screen broadcasts can arrive late in doze, so they only trigger a re-check.
 */
@RequiresApi(31)
class LightOverlay(private val service: AccessibilityService, private val repository: LightRepository, private val notifications: LightNotifications) {
    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())
    private val windows = service.getSystemService(WindowManager::class.java)
    private val displays = service.getSystemService(DisplayManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val wake = DozeWake(service)

    private var config = repository.config.value
    private var theme: ThemeSnapshot? = null
    private var watching: Job? = null
    private var view: LightView? = null
    private var lastDisplayState = -1

    // Pulse bursts count from here (uptime): the cover going up, the display coming back from OFF, a new alert
    private var pulseStart = 0L
    private var lastAlert: Long? = null
    private var charge: Charge? = null
    private var batteryStart = 0L

    private val scheduler = object : Scheduler {
        override fun post(task: Runnable, delayMs: Long) {
            handler.postDelayed(task, delayMs)
        }

        override fun cancel(task: Runnable) = handler.removeCallbacks(task)
    }

    private val host = object : OverlayController.Host {
        override fun coverUp() {
            notifications.rebuild()
            pulseStart = SystemClock.uptimeMillis()
            batteryStart = SystemClock.uptimeMillis() // each showing fills from empty
            val cover = LightView(service)
            if (config.keepSystemAod) cover.background = null
            try {
                windows.addView(cover, layoutParams())
                view = cover
            } catch (e: WindowManager.BadTokenException) {
                Log.w("Escale", "Could not show the notification light", e)
            }
        }

        override fun coverDown() {
            wake.releaseCpu() // a pulse pause may be holding it
            view?.let { windows.removeView(it) }
            view = null
        }

        override fun draw(offset: Offset): Light = this@LightOverlay.draw(offset)

        override fun frame(): Long {
            wake.poke(100)
            view?.invalidate()
            // Own timing: a pulse pause mustn't stretch these frames, which keep the CPU up anyway
            if (batteryAnimates() || effectiveAnimation(config.style, config.animation) != Animation.PULSE) return FRAME_MS
            // In a pause nothing is drawn, but the CPU is held awake for it: asleep, this uptime timer would stand
            // still and the next burst never come. The saving is the drawing, not the CPU.
            val delay = pulseFrameDelay(SystemClock.uptimeMillis() - pulseStart, pulseFor(config))
            if (delay > FRAME_MS) wake.holdCpu(delay + 1000)
            return delay
        }
    }

    private val controller = OverlayController(host, scheduler, SystemClock::elapsedRealtime) {
        // At least the battery outline's width, so it moves off its pixels
        val state = LightScreen(service).state(config, null, charge = charge)
        BurnIn.next(Random, BurnIn.shift(maxOf(state.lineThickness(), state.battery?.stroke ?: 0f)))
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val state = displays.getDisplay(displayId)?.state ?: return
            if (state == lastDisplayState) return // ignore brightness / refresh-rate changes
            if (lastDisplayState == Display.STATE_OFF) pulseStart = SystemClock.uptimeMillis()
            lastDisplayState = state
            evaluate()
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) notifications.seen()
            evaluate()
        }
    }

    private val tickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = controller.tick()
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val next = chargeState(
                intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0),
                intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
                // Tells the 80% limit apart
                if (Build.VERSION.SDK_INT >= 34) intent.getIntExtra(BatteryManager.EXTRA_CHARGING_STATUS, -1) else -1,
            )
            // Also sent on voltage and temperature changes
            if (next == charge) return
            if (charge == null) batteryStart = SystemClock.uptimeMillis() // plugged in: fill from empty
            charge = next
            controller.refresh()
        }
    }

    init {
        scope.launch { repository.config.map { it.enabled }.distinctUntilChanged().collect { if (it) start() else stop() } }
    }

    fun close() {
        scope.cancel()
        stop()
    }

    private fun start() {
        displays.registerDisplayListener(displayListener, handler)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            // Android Auto keeps its own displays awake, so SCREEN_OFF/ON stop coming. The always-on display's
            // dream still starts and stops with the phone's own screen.
            addAction(Intent.ACTION_DREAMING_STARTED)
            addAction(Intent.ACTION_DREAMING_STOPPED)
        }
        // Exported: USER_PRESENT comes from SystemUI, an app uid, so a not-exported receiver never gets it.
        // Safe, all five actions are protected and only the system can send them. Android 12 has no flag.
        if (Build.VERSION.SDK_INT >= 33) service.registerReceiver(screenReceiver, filter, Context.RECEIVER_EXPORTED)
        else service.registerReceiver(screenReceiver, filter)
        service.registerReceiver(tickReceiver, IntentFilter(Intent.ACTION_TIME_TICK))
        service.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        lastDisplayState = displays.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: -1
        watching = scope.launch {
            launch { notifications.changes.drop(1).collect { controller.refresh() } }
            launch { repository.themes.theme.collect { theme = it; controller.refresh() } }
            launch {
                repository.config.collect {
                    val before = config
                    config = it
                    if (it.placementDiffers(before)) controller.placementChanged()
                    controller.refresh()
                }
            }
        }
        evaluate()
    }

    private fun stop() {
        if (watching == null) return
        watching?.cancel()
        watching = null
        displays.unregisterDisplayListener(displayListener)
        service.unregisterReceiver(screenReceiver)
        service.unregisterReceiver(tickReceiver)
        service.unregisterReceiver(batteryReceiver)
        controller.stop()
        charge = null
    }

    private fun evaluate() = controller.screen(power.isInteractive)

    private fun layoutParams(): WindowManager.LayoutParams {
        val bounds = windows.maximumWindowMetrics.bounds
        @Suppress("DEPRECATION") // FLAG_FULLSCREEN: the window setup AODLed found to work in doze
        return WindowManager.LayoutParams(
            bounds.width(),
            bounds.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
            // See-through only over the system's display: an opaque cover lets the system skip what's under it
            if (config.keepSystemAod) PixelFormat.TRANSLUCENT else PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            title = "Escale light"
        }
    }

    /** Recomputes what to draw at [offset] and hands it to the view. */
    private fun draw(offset: Offset): Light {
        val view = view ?: return Light.OFF
        // Display fully off (no always-on display): stop the loops; the display listener redraws later
        if (lastDisplayState == Display.STATE_OFF) {
            wake.releaseCpu() // a pulse pause may be holding it
            return Light.OFF
        }
        val colour = notifications.tracker.current(config.lightOff)?.let { theme?.dark?.get(config.colour.role) ?: Color.WHITE }
        val alert = notifications.tracker.latestAlert(config.lightOff)
        if (alert != lastAlert) {
            lastAlert = alert
            pulseStart = SystemClock.uptimeMillis()
        }
        val state = LightScreen(service).state(config, colour, offset, charge)
            .copy(aod = true, pulseStart = pulseStart, batteryStart = batteryStart, batteryAnimates = true)
        wake.poke()
        view.state = state
        return lightFor(colour, effectiveAnimation(config.style, config.animation) != Animation.OFF, state.battery != null, batteryAnimates())
    }

    private fun batteryAnimates() = config.batteryIcon && charge?.full == false
}
