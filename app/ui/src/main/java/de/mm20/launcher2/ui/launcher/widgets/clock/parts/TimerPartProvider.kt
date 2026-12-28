package de.mm20.launcher2.ui.launcher.widgets.clock.parts

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.launcher.widgets.companion.rememberElapsed
import de.mm20.launcher2.ui.launcher.widgets.companion.timerText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import local.escale.integrations.Answer
import local.escale.integrations.ClockTimer
import local.escale.integrations.Integrations
import local.escale.integrations.clock
import local.escale.integrations.openTimers

/** Under the clock while a timer runs in the Clock app: the one that ends first. A tap opens the timers. */
class TimerPartProvider(private val integrations: Integrations) : PartProvider {
    private val timer = mutableStateOf<ClockTimer?>(null)

    override fun getRanking(context: Context): Flow<Int> = integrations.clock(0).map { answer ->
        timer.value = (answer as? Answer.Ready)?.value?.timers?.firstOrNull { it.going }
        // Above an alarm that is hours away, below the music, which has buttons
        if (timer.value != null) 70 else 0
    }.onStart { emit(0) }

    @Composable
    override fun Component(compactLayout: Boolean) {
        val context = LocalContext.current
        val timer by timer
        val shown = timer ?: return
        val now = rememberElapsed(true)
        TextButton({ context.tryStartActivity(integrations.openTimers()) }, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) {
            Icon(painterResource(R.drawable.timer_24px), null, if (compactLayout) Modifier.padding(end = 8.dp).size(32.dp) else Modifier)
            Text(
                timerText(shown.left(now)), Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = (if (compactLayout) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge).copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}
