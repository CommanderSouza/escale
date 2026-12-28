package local.escale.theme

import android.os.Bundle
import de.mm20.launcher2.themes.colors.ColorScheme
import de.mm20.launcher2.themes.colors.CorePalette
import de.mm20.launcher2.themes.colors.get

/** What Escale tells the family's apps about its theme. Documented in docs/theme-contract.md. */
object ThemeContract {
    const val VERSION = 1
    const val METHOD = "theme"
    const val ACTION_CHANGED = "local.escale.THEME_CHANGED"

    /** The apps that follow the theme; a debug Escale tells their debug builds. */
    private val clients = listOf(
        "local.navette.android", "local.carnet.android", "local.tirelire.android", "local.coffret.android", "local.gallery.android",
        "local.contacts.android", "local.phone.android", "local.messages.android", "local.courrier.android", "local.calendar.android",
        "local.echoppe.android", "local.keyboard.android",
        "local.documents.android", "local.clock.android", "local.calculator.android", "local.music.android", "local.recorder.android",
        "local.video.android", "local.weather.android",
    )

    fun clientsOf(ownPackage: String): List<String> =
        if (ownPackage.endsWith(".debug")) clients.map { "$it.debug" } else clients
}

/** The resolved theme: a corner size in dp, and every colour role as ARGB. */
data class ThemeSnapshot(val corner: Int, val light: Map<String, Int>, val dark: Map<String, Int>) {
    fun toBundle() = Bundle().apply {
        putInt("version", ThemeContract.VERSION)
        putInt("corner", corner)
        putBundle("light", light.toBundle())
        putBundle("dark", dark.toBundle())
    }

    private fun Map<String, Int>.toBundle() = Bundle().also { for ((role, color) in this) it.putInt(role, color) }
}

/** Every role of this scheme, named as in Material's ColorScheme, resolved against [palette]. */
internal fun ColorScheme.resolve(palette: CorePalette): Map<String, Int> = mapOf(
    "primary" to primary,
    "onPrimary" to onPrimary,
    "primaryContainer" to primaryContainer,
    "onPrimaryContainer" to onPrimaryContainer,
    "secondary" to secondary,
    "onSecondary" to onSecondary,
    "secondaryContainer" to secondaryContainer,
    "onSecondaryContainer" to onSecondaryContainer,
    "tertiary" to tertiary,
    "onTertiary" to onTertiary,
    "tertiaryContainer" to tertiaryContainer,
    "onTertiaryContainer" to onTertiaryContainer,
    "error" to error,
    "onError" to onError,
    "errorContainer" to errorContainer,
    "onErrorContainer" to onErrorContainer,
    "surface" to surface,
    "onSurface" to onSurface,
    "onSurfaceVariant" to onSurfaceVariant,
    "outline" to outline,
    "outlineVariant" to outlineVariant,
    "inverseSurface" to inverseSurface,
    "inverseOnSurface" to inverseOnSurface,
    "inversePrimary" to inversePrimary,
    "surfaceDim" to surfaceDim,
    "surfaceBright" to surfaceBright,
    "surfaceContainerLowest" to surfaceContainerLowest,
    "surfaceContainerLow" to surfaceContainerLow,
    "surfaceContainer" to surfaceContainer,
    "surfaceContainerHigh" to surfaceContainerHigh,
    "surfaceContainerHighest" to surfaceContainerHighest,
    "background" to background,
    "onBackground" to onBackground,
    "surfaceTint" to surfaceTint,
    "scrim" to scrim,
    "surfaceVariant" to surfaceVariant,
).mapValues { (_, color) -> color.get(palette) }
