package de.mm20.launcher2.themes.colors

import android.content.Context
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import dynamiccolor.ColorSpec
import hct.Hct
import scheme.SchemeTonalSpot

/** The palette Android derives from the wallpaper (Material You). */
@RequiresApi(31)
fun systemCorePalette(context: Context) = CorePalette(
    primary = ContextCompat.getColor(context, android.R.color.system_accent1_500),
    secondary = ContextCompat.getColor(context, android.R.color.system_accent2_500),
    tertiary = ContextCompat.getColor(context, android.R.color.system_accent3_500),
    neutral = ContextCompat.getColor(context, android.R.color.system_neutral1_500),
    neutralVariant = ContextCompat.getColor(context, android.R.color.system_neutral2_500),
    error = 0xFFB3261E.toInt(),
)

/** A palette made from one [seed] colour. */
fun corePaletteOf(seed: Int, dark: Boolean): CorePalette {
    val scheme = SchemeTonalSpot(Hct.fromInt(seed), dark, 0.0, ColorSpec.SpecVersion.SPEC_2026)
    return CorePalette(
        primary = scheme.primaryPaletteKeyColor,
        secondary = scheme.secondaryPaletteKeyColor,
        tertiary = scheme.tertiaryPaletteKeyColor,
        neutral = scheme.neutralPaletteKeyColor,
        neutralVariant = scheme.neutralVariantPaletteKeyColor,
        error = scheme.errorPalette.keyColor.toInt(),
    )
}
