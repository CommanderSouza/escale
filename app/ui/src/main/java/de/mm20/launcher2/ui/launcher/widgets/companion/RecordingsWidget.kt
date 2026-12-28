// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.launcher.widgets.companion

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.text.format.DateUtils
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import local.escale.integrations.Answer
import local.escale.integrations.CompanionApp
import local.escale.integrations.Integrations
import local.escale.integrations.Recordings
import local.escale.integrations.SoundRecording
import org.koin.compose.koinInject

@Composable
internal fun RecordingsContent() {
    val integrations: Integrations = koinInject()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val answer by remember { integrations.recordings(4) }.collectAsStateWithLifecycle(null)
    val now = (answer as? Answer.Ready)?.value?.now
    Header(stringResource(R.string.widget_name_recordings)) {
        if (answer is Answer.Ready) RecordingActions(
            now, onStart = { scope.launch { if (!context.begin(integrations.record())) Toast.makeText(context, R.string.recordings_failed, Toast.LENGTH_SHORT).show() } },
            onPause = { scope.launch { integrations.pauseRecording(it) } }, onStop = { scope.launch { integrations.stopRecording() } },
        )
        OpenApp(CompanionApp.Recorder)
    }
    WhenReady(answer, CompanionApp.Recorder) { recordings ->
        RecordingsTiles(recordings, { context.tryStartActivity(integrations.open(CompanionApp.Recorder)) }) { context.tryStartActivity(integrations.playRecording(it)) }
    }
}

/** Recorder's page may open because Escale, which is in front, allows it for this once. */
private fun Context.begin(page: PendingIntent?): Boolean = try {
    val options = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
    page?.send(this, 0, null, null, null, null, options) != null
} catch (_: PendingIntent.CanceledException) {
    false
}

@Composable
internal fun RecordingActions(now: Recordings.Now?, onStart: () -> Unit, onPause: (Boolean) -> Unit, onStop: () -> Unit) {
    if (now == null) Button(R.drawable.mic_24px, stringResource(R.string.recordings_start), true, onStart)
    else {
        if (now.wanted) Button(R.drawable.pause_24px, stringResource(R.string.recordings_pause), !now.saving) { onPause(true) }
        else Button(R.drawable.mic_24px, stringResource(R.string.recordings_resume), !now.saving) { onPause(false) }
        Button(R.drawable.stop_24px, stringResource(R.string.recordings_stop), !now.saving, onStop)
    }
}

@Composable
private fun Button(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) = IconButton(onClick, enabled = enabled) { Icon(painterResource(icon), label) }

/** The recording that is being made, and the last ones; a tap plays one in Recorder. */
@Composable
internal fun RecordingsTiles(recordings: Recordings, onOpen: () -> Unit, onPlay: (SoundRecording) -> Unit) = Column {
    recordings.now?.let { now ->
        Tile(color = if (now.runs) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer, onClick = onOpen) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(
                        when {
                            now.saving -> R.string.recordings_saving
                            now.runs -> R.string.recordings_running
                            now.wanted -> R.string.recordings_call
                            else -> R.string.recordings_paused
                        }
                    ),
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(DateUtils.formatElapsedTime(elapsed(now) / 1000), style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            }
        }
    }
    Tile {
        if (recordings.recent.isEmpty()) Hint(stringResource(R.string.recordings_none))
        for (recording in recordings.recent) Row(
            Modifier.fillMaxWidth().clickable { onPlay(recording) }.padding(horizontal = 12.dp, vertical = 8.dp),
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.play_arrow_24px), null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(recording.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    DateUtils.getRelativeTimeSpanString(recording.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (recording.length > 0) Text(DateUtils.formatElapsedTime(recording.length / 1000), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Counts here, so that Recorder does not have to tell every second. */
@Composable
private fun elapsed(now: Recordings.Now): Long {
    val ms by produceState(now.elapsed, now) {
        value = now.elapsed
        while (now.runs) {
            value = now.elapsed + (SystemClock.elapsedRealtime() - now.since).coerceAtLeast(0)
            delay(1000 - value % 1000)
        }
    }
    return ms
}
