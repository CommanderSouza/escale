// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.widgets.companion.ClockTiles
import de.mm20.launcher2.ui.launcher.widgets.companion.timerText
import local.escale.integrations.Clock
import local.escale.integrations.ClockAlarm
import local.escale.integrations.ClockStopwatch
import local.escale.integrations.ClockTimer
import org.junit.Assert.assertEquals
import org.junit.Test

class ClockWidgetTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private fun show(name: String, clock: Clock) = shoot(name) { Column(Modifier.padding(8.dp)) { ClockTiles(clock, 1_000_000, {}, {}, {}, { _, _ -> }, { _, _ -> }) } }

    @Test
    fun some() = show("widget_clock", System.currentTimeMillis().let { now ->
        Clock(
            listOf(
                ClockAlarm(1, "06:30", "Work", now + 9 * 3_600_000 + 30_000, ringing = false, snoozed = false), ClockAlarm(2, "07:00", "", now + 300_000, ringing = false, snoozed = true),
                ClockAlarm(3, "14:15", "A label that is much longer than there is room for in one row of a widget", 0, ringing = false, snoozed = false),
            ),
            listOf(ClockTimer(1, "Bread", 0, 1_500_000, going = true, end = 1_754_000), ClockTimer(2, "Laundry", 5_400_000, 5_400_000, going = false, end = 0), ClockTimer(3, "Tea", 0, 300_000, going = true, end = 988_000)),
            ClockStopwatch(true, 0, 940_000),
        )
    })

    @Test
    fun none() = show("widget_clock_none", Clock(emptyList(), emptyList(), null))

    @Test
    fun texts() {
        assertEquals("5:00", timerText(300_000))
        assertEquals("0:01", timerText(1))
        assertEquals("0:00", timerText(0))
        assertEquals("−0:12", timerText(-12_500))
        assertEquals("1:02:03", timerText(3_723_000))
        assertEquals("0:59", timerText(59_900, up = true))
    }
}
