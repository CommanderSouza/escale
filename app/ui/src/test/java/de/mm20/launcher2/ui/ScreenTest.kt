// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import de.mm20.launcher2.preferences.preferencesModule
import de.mm20.launcher2.themes.DefaultThemeId
import de.mm20.launcher2.themes.colors.Colors
import de.mm20.launcher2.themes.colors.DefaultDarkColorScheme
import de.mm20.launcher2.themes.colors.DefaultLightColorScheme
import de.mm20.launcher2.themes.colors.EmptyCorePalette
import de.mm20.launcher2.themes.shapes.CornerStyle
import de.mm20.launcher2.themes.shapes.Shape
import de.mm20.launcher2.themes.shapes.Shapes
import de.mm20.launcher2.ui.theme.colorscheme.darkColorSchemeOf
import de.mm20.launcher2.ui.theme.colorscheme.lightColorSchemeOf
import de.mm20.launcher2.ui.theme.shapes.shapesOf
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.Module
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * Draws screens on the JVM in light and dark, and with Escale's square and round corners.
 * `gradle :app:ui:recordRoborazziDebug` puts the pictures into build/screenshots.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
abstract class ScreenTest(private val dark: Boolean, private val corner: Int) {
    /** What the screens ask Koin for, besides the preferences. */
    protected open val modules: List<Module> = emptyList()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        startKoin {
            androidContext(RuntimeEnvironment.getApplication())
            modules(listOf(preferencesModule) + modules)
        }
    }

    @After
    fun tearDown() = stopKoin()

    protected fun shoot(file: String, content: @Composable () -> Unit) =
        captureRoboImage("build/screenshots/${file}_${if (dark) "dark" else "light"}_r$corner.png") {
            val colors = Colors(
                id = DefaultThemeId, builtIn = true, name = "", corePalette = EmptyCorePalette,
                lightColorScheme = DefaultLightColorScheme, darkColorScheme = DefaultDarkColorScheme,
            )
            val shapes = Shapes(
                id = DefaultThemeId, builtIn = true, name = "",
                baseShape = Shape(corners = CornerStyle.Rounded, radii = IntArray(4) { corner }),
            )
            MaterialExpressiveTheme(
                if (isSystemInDarkTheme()) darkColorSchemeOf(colors) else lightColorSchemeOf(colors), shapes = shapesOf(shapes),
            ) {
                Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainer)) { content() }
            }
        }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0}, corners={1}")
        fun looks() = listOf(false, true).flatMap { dark -> listOf(0, 24).map { arrayOf<Any>(dark, it) } }
    }
}
