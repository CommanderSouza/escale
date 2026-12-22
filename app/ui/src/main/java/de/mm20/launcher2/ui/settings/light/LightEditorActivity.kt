package de.mm20.launcher2.ui.settings.light

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.base.BaseActivity
import de.mm20.launcher2.ui.base.ProvideCompositionLocals
import de.mm20.launcher2.ui.theme.LauncherTheme
import local.escale.light.Animation
import local.escale.light.LINE_SCALE_MAX
import local.escale.light.LINE_SCALE_MIN
import local.escale.light.LightConfig
import local.escale.light.LightRepository
import local.escale.light.LightScreen
import local.escale.light.Style
import local.escale.light.circle
import local.escale.light.circleLineScale
import local.escale.light.render.LightView
import local.escale.light.render.effectiveAnimation
import local.escale.light.resetPlacement
import local.escale.light.withCircle
import local.escale.theme.ThemePublisher
import org.koin.android.ext.android.inject

/** Places the light on a black screen, drawn just as on the always-on display. */
@RequiresApi(31)
class LightEditorActivity : BaseActivity() {
    private val repository: LightRepository by inject()
    private val themes: ThemePublisher by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        WindowInsetsControllerCompat(window, window.decorView).run {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val screen = LightScreen(this)
        setContent {
            ProvideCompositionLocals {
                LauncherTheme {
                    // Only the position and size are changed here, and only on "Done"
                    var config by remember { mutableStateOf(screen.placed(repository.config.value)) }
                    val theme by themes.theme.collectAsState(null)
                    Editor(screen, config, theme?.dark?.get(config.colour.role), { config = it }, onCancel = ::finish) {
                        repository.update { config }
                        finish()
                    }
                }
            }
        }
    }
}

@RequiresApi(31)
@Composable
private fun Editor(screen: LightScreen, config: LightConfig, colour: Int?, onChange: (LightConfig) -> Unit, onCancel: () -> Unit, onDone: () -> Unit) {
    var view by remember { mutableStateOf<LightView?>(null) }
    var top by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(config)

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { LightView(it).also { made -> view = made } },
            update = { it.state = screen.state(config, colour) },
            modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    var changed = current
                    if (zoom != 1f) changed = screen.pinched(changed, zoom) else changed = screen.moved(changed, pan.x, pan.y)
                    onChange(changed)
                }
            },
        )
        if (effectiveAnimation(config.style, config.animation) != Animation.OFF) LaunchedEffect(view) {
            while (true) withFrameNanos { view?.invalidate() }
        }
        Surface(
            Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(if (config.style == Style.EDGES) R.string.light_editor_hint_edges else R.string.light_editor_hint),
                        Modifier.weight(1f).padding(start = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Step(if (top) R.drawable.arrow_downward_24px else R.drawable.arrow_upward_24px, R.string.light_panel) { top = !top }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (config.style != Style.EDGES) {
                        Step(R.drawable.arrow_back_24px, R.string.light_move_left) { onChange(screen.moved(config, -1f, 0f)) }
                        Step(R.drawable.arrow_forward_24px, R.string.light_move_right) { onChange(screen.moved(config, 1f, 0f)) }
                        Step(R.drawable.arrow_upward_24px, R.string.light_move_up) { onChange(screen.moved(config, 0f, -1f)) }
                        Step(R.drawable.arrow_downward_24px, R.string.light_move_down) { onChange(screen.moved(config, 0f, 1f)) }
                    }
                    Step(R.drawable.remove_24px, R.string.light_smaller) { onChange(screen.resized(config, -1f)) }
                    Step(R.drawable.add_24px, R.string.light_bigger) { onChange(screen.resized(config, 1f)) }
                }
                // A dot is filled, and the edges have only their thickness
                if (config.style != Style.DOT && config.style != Style.EDGES) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.light_thickness), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = if (config.style == Style.CUTOUT) config.cutoutLineScale else config.circleLineScale(),
                        onValueChange = { onChange(if (config.style == Style.CUTOUT) config.copy(cutoutLineScale = it) else config.withCircle(config.circle(), it)) },
                        valueRange = LINE_SCALE_MIN..LINE_SCALE_MAX,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ onChange(screen.placed(config.resetPlacement())) }) { Text(stringResource(R.string.light_reset)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onCancel) { Text(stringResource(android.R.string.cancel)) }
                    Button(onDone, Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.action_done)) }
                }
            }
        }
    }
}

@Composable
private fun Step(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(icon), stringResource(label)) }
}
