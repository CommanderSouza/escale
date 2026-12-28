package local.escale.integrations

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.flow.Flow

/** An alarm in Clock, [time] as `HH:MM`. [next] is when it rings, or since when if it is [ringing], in ms; 0 when it is off. */
data class ClockAlarm(val id: Int, val time: String, val label: String, val next: Long, val ringing: Boolean, val snoozed: Boolean) {
    val on get() = next != 0L
}

/**
 * A timer that was started. While it is [going], [end] is when it runs out by [SystemClock.elapsedRealtime], which no change
 * of the clock moves; else [left] is what stays.
 */
data class ClockTimer(val id: Int, val label: String, val left: Long, val all: Long, val going: Boolean, val end: Long) {
    fun left(now: Long) = if (going) end - now else left
}

/** The stopwatch: [time] on it, or while it is [going], [start] by [SystemClock.elapsedRealtime]. */
data class ClockStopwatch(val going: Boolean, val time: Long, val start: Long)

data class Clock(val alarms: List<ClockAlarm>, val timers: List<ClockTimer>, val stopwatch: ClockStopwatch?)

enum class TimerDeed(internal val word: String) { Start("start"), Pause("pause"), More("more"), Stop("stop") }

/** The next alarms, then those that are off, and what runs. Clock answers in docs/integrations.md's words. */
fun Integrations.clock(limit: Int): Flow<Answer<Clock>> = follow(CompanionApp.Clock, "now", extras = Bundle().apply { putInt("limit", limit) }, read = ::readClock)

suspend fun Integrations.setAlarm(id: Int, on: Boolean) {
    companions.ask(CompanionApp.Clock, "alarm", id.toString(), Bundle().apply { putBoolean("on", on) })
}

suspend fun Integrations.setTimer(id: Int, deed: TimerDeed) {
    companions.ask(CompanionApp.Clock, "timer", id.toString(), Bundle().apply { putString("do", deed.word) })
}

fun Integrations.openAlarms(): Intent = companions.intent(CompanionApp.Clock, "local.clock.action.ALARMS")
fun Integrations.openTimers(): Intent = companions.intent(CompanionApp.Clock, "local.clock.action.TIMERS")
fun Integrations.openStopwatch(): Intent = companions.intent(CompanionApp.Clock, "local.clock.action.STOPWATCH")
fun Integrations.newAlarm(): Intent = companions.intent(CompanionApp.Clock, "local.clock.action.NEW_ALARM")

private fun readClock(b: Bundle): Clock {
    val now = SystemClock.elapsedRealtime()
    val times = b.getStringArray("alarmTimes")!!
    val labels = b.getStringArray("alarmLabels")!!
    val next = b.getLongArray("alarmNext")!!
    val ringing = b.getBooleanArray("alarmRinging")!!
    val snoozed = b.getBooleanArray("alarmSnoozed")!!
    val timerLabels = b.getStringArray("timerLabels")!!
    val left = b.getLongArray("timerLeft")!!
    val all = b.getLongArray("timerAll")!!
    val going = b.getBooleanArray("timerGoing")!!
    val time = b.getLong("stopwatchTime")
    val watching = b.getBoolean("stopwatchGoing")
    return Clock(
        b.getIntArray("alarmIds")!!.mapIndexed { i, id -> ClockAlarm(id, times[i], labels[i], next[i], ringing[i], snoozed[i]) },
        b.getIntArray("timerIds")!!.mapIndexed { i, id -> ClockTimer(id, timerLabels[i], left[i], all[i], going[i], now + left[i]) },
        if (watching || time > 0) ClockStopwatch(watching, time, now - time) else null,
    )
}
