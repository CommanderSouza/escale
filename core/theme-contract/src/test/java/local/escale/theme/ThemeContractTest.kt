package local.escale.theme

import de.mm20.launcher2.themes.colors.CorePalette
import de.mm20.launcher2.themes.colors.DefaultDarkColorScheme
import de.mm20.launcher2.themes.colors.DefaultLightColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContractTest {
    private val palette = CorePalette(
        primary = 0xFF3C6089.toInt(), secondary = 0xFF535F70.toInt(), tertiary = 0xFF6B5778.toInt(),
        neutral = 0xFF77777A.toInt(), neutralVariant = 0xFF73777F.toInt(), error = 0xFFB3261E.toInt(),
    )

    @Test
    fun everyRoleIsAnOpaqueColour() {
        for (scheme in listOf(DefaultLightColorScheme, DefaultDarkColorScheme)) {
            val roles = scheme.resolve(palette)
            assertEquals(36, roles.size)
            for ((role, color) in roles) assertEquals("$role is not opaque", 0xFF, color ushr 24)
        }
    }

    @Test
    fun lightAndDarkDiffer() {
        assertTrue(DefaultLightColorScheme.resolve(palette)["surface"] != DefaultDarkColorScheme.resolve(palette)["surface"])
    }

    @Test
    fun debugEscaleTellsDebugApps() {
        assertTrue(ThemeContract.clientsOf("local.escale.android").none { it.endsWith(".debug") })
        assertTrue(ThemeContract.clientsOf("local.escale.android.debug").all { it.endsWith(".debug") })
    }
}
