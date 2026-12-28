// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.ScreenTest
import de.mm20.launcher2.ui.launcher.widgets.companion.Header
import de.mm20.launcher2.ui.launcher.widgets.companion.RecordingActions
import de.mm20.launcher2.ui.launcher.widgets.companion.RecordingsTiles
import local.escale.integrations.Recordings
import local.escale.integrations.SoundRecording
import org.junit.Test

class RecordingsWidgetTest(dark: Boolean, corner: Int) : ScreenTest(dark, corner) {
    private val time = System.currentTimeMillis() - 7_300_000
    private val recent = listOf(
        SoundRecording(3, "Standup", time, 754_000), SoundRecording(2, "Interview with the neighbour about the old station", time - 86_400_000, 4_210_000), SoundRecording(1, "Guitar idea", time - 172_800_000, 0),
    )

    @Composable
    private fun Widget(recordings: Recordings) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(8.dp)) {
            Header("Recordings") { RecordingActions(recordings.now, {}, {}, {}) }
            RecordingsTiles(recordings, {}, {})
        }
    }

    @Test
    fun idle() = shoot("widget_recordings") { Widget(Recordings(recent, null)) }

    @Test
    fun paused() = shoot("widget_recordings_paused") { Widget(Recordings(recent, Recordings.Now(runs = false, wanted = true, saving = false, elapsed = 83_000, since = 0))) }

    @Test
    fun none() = shoot("widget_recordings_none") { Widget(Recordings(emptyList(), null)) }
}
