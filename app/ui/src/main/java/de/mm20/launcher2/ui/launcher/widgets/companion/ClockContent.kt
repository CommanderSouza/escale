// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.companion

import android.content.Context
import android.os.SystemClock
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import local.escale.integrations.Clock
import local.escale.integrations.ClockAlarm
import local.escale.integrations.ClockTimer
import local.escale.integrations.CompanionApp
import local.escale.integrations.Integrations
import local.escale.integrations.TimerDeed
import local.escale.integrations.clock
import local.escale.integrations.newAlarm
import local.escale.integrations.openAlarms
import local.escale.integrations.openStopwatch
import local.escale.integrations.openTimers
import local.escale.integrations.setAlarm
import local.escale.integrations.setTimer
import org.koin.compose.koinInject
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Clock's next alarms, which can be turned on and off here, and what runs. */
@Composable
internal fun ClockContent() {
    val integrations: Integrations = koinInject()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val answer by remember { integrations.clock(3) }.collectAsStateWithLifecycle(null)
    Header(stringResource(R.string.widget_name_clock_app)) {
        Action(R.drawable.add_24px, stringResource(R.string.clock_new_alarm), integrations.newAlarm())
        OpenApp(CompanionApp.Clock)
    }
    WhenReady(answer, CompanionApp.Clock) { clock ->
        ClockTiles(
            clock, rememberElapsed(clock.timers.any { it.going } || clock.stopwatch?.going == true),
            onAlarms = { context.tryStartActivity(integrations.openAlarms()) }, onTimers = { context.tryStartActivity(integrations.openTimers()) }, onStopwatch = { context.tryStartActivity(integrations.openStopwatch()) },
            onAlarm = { alarm, on -> scope.launch { integrations.setAlarm(alarm.id, on) } }, onTimer = { timer, deed -> scope.launch { integrations.setTimer(timer.id, deed) } },
        )
    }
}

@Composable
internal fun ClockTiles(
    clock: Clock, now: Long, onAlarms: () -> Unit, onTimers: () -> Unit, onStopwatch: () -> Unit, onAlarm: (ClockAlarm, Boolean) -> Unit, onTimer: (ClockTimer, TimerDeed) -> Unit,
) {
    val watch = clock.stopwatch
    if (clock.timers.isNotEmpty() || watch != null) Tile {
        for (timer in clock.timers) RunningRow(R.drawable.timer_24px, timerText(timer.left(now)), timer.label, onTimers) {
            val ended = timer.going && timer.left(now) <= 0
            if (!ended) IconButton({ onTimer(timer, if (timer.going) TimerDeed.Pause else TimerDeed.Start) }) {
                if (timer.going) Icon(painterResource(R.drawable.pause_24px), stringResource(R.string.clock_pause)) else Icon(painterResource(R.drawable.play_arrow_24px), stringResource(R.string.clock_resume))
            }
            IconButton({ onTimer(timer, TimerDeed.Stop) }) { Icon(painterResource(R.drawable.close_24px), stringResource(R.string.clock_stop)) }
        }
        if (watch != null) RunningRow(R.drawable.schedule_24px, timerText(if (watch.going) now - watch.start else watch.time, up = true), stringResource(R.string.clock_stopwatch), onStopwatch) {}
    }
    Tile {
        if (clock.alarms.isEmpty()) Hint(stringResource(R.string.clock_no_alarms))
        for (alarm in clock.alarms) AlarmRow(alarm, onAlarms) { onAlarm(alarm, it) }
    }
}

@Composable
private fun RunningRow(icon: Int, time: String, label: String, onClick: () -> Unit, buttons: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(start = 12.dp, end = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f)) {
        Text(time, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Row { buttons() }
}

@Composable
private fun AlarmRow(alarm: ClockAlarm, onClick: () -> Unit, onTurn: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    val context = LocalContext.current
    val time = alarmTime(context, alarm.time)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.weight(1f)) {
        Text(time, style = MaterialTheme.typography.titleMedium, color = if (alarm.on) MaterialTheme.colorScheme.onSurface else muted, maxLines = 1)
        val state = when {
            alarm.ringing -> stringResource(R.string.clock_ringing)
            alarm.snoozed -> stringResource(R.string.clock_snoozed)
            alarm.on -> DateUtils.getRelativeTimeSpanString(alarm.next, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            else -> ""
        }
        val detail = listOf(alarm.label, state).filter { it.isNotEmpty() }.joinToString(" · ")
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Switch(alarm.on, onTurn, Modifier.semantics { contentDescription = time })
}

/** `07:00` as the phone writes it, with 12 or 24 hours. */
private fun alarmTime(context: Context, time: String): String =
    LocalTime.parse(time).format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(context.resources.configuration.locales[0], if (DateFormat.is24HourFormat(context)) "Hm" else "hm")))

/** `1:02:03` or `4:59`. What is left counts whole seconds, so that `0:00` comes only at the end; below zero it counts on. */
internal fun timerText(time: Long, up: Boolean = false): String {
    val seconds = if (up || time <= 0) time / 1000 else (time + 999) / 1000
    return (if (seconds < 0) "−" else "") + DateUtils.formatElapsedTime(kotlin.math.abs(seconds)).removePrefix("0")
}

/** [SystemClock.elapsedRealtime], every second while [runs] and Escale is in front. */
@Composable
internal fun rememberElapsed(runs: Boolean): Long {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LifecycleResumeEffect(runs) {
        now = SystemClock.elapsedRealtime()
        val job = if (runs) lifecycleScope.launch {
            while (true) {
                delay(250)
                now = SystemClock.elapsedRealtime()
            }
        } else null
        onPauseOrDispose { job?.cancel() }
    }
    return now
}
