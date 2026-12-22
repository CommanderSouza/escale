package de.mm20.launcher2.ui.launcher.scaffold.components

import android.annotation.SuppressLint
import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.app.ActivityOptionsCompat
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.ktx.toIntOffset
import de.mm20.launcher2.ui.launcher.scaffold.LauncherScaffoldState
import de.mm20.launcher2.ui.scan.ScanActivity
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/** A gesture that opens the code scanner. */
internal class ScanComponent(private val activity: Activity) : ScaffoldComponent() {
    override val showSearchBar = false
    override val isAtTop: State<Boolean?> = mutableStateOf(true)
    override val isAtBottom: State<Boolean?> = mutableStateOf(true)

    @Composable
    override fun Component(modifier: Modifier, insets: PaddingValues, state: LauncherScaffoldState) {
        Box(
            modifier
                .zIndex(10f)
                .fillMaxSize()
                .alpha((state.currentProgress * 2f).coerceAtMost(1f))
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.qr_code_scanner_24px), null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }

    override suspend fun onActivate(state: LauncherScaffoldState) {
        super.onActivate(state)
        val options = ActivityOptionsCompat.makeCustomAnimation(activity, android.R.anim.fade_in, android.R.anim.fade_out)
        activity.startActivity(ScanActivity.intent(activity), options.toBundle())
        delay(500.milliseconds)
        state.reset()
    }

    override fun homePageModifier(state: LauncherScaffoldState, defaultModifier: Modifier): Modifier =
        defaultModifier.alpha(1f - state.currentProgress)

    @SuppressLint("ModifierFactoryExtensionFunction")
    override fun searchBarModifier(state: LauncherScaffoldState, defaultModifier: Modifier): Modifier =
        defaultModifier.offset { state.currentOffset.toIntOffset() }.alpha(1f - state.currentProgress)
}
