package local.escale.theme

import android.app.WallpaperManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.mm20.launcher2.preferences.ui.UiSettings
import de.mm20.launcher2.themes.ThemeRepository
import de.mm20.launcher2.themes.colors.Colors
import de.mm20.launcher2.themes.colors.CorePalette
import de.mm20.launcher2.themes.colors.DefaultDarkColorScheme
import de.mm20.launcher2.themes.colors.DefaultLightColorScheme
import de.mm20.launcher2.themes.colors.corePaletteOf
import de.mm20.launcher2.themes.colors.merge
import de.mm20.launcher2.themes.colors.systemCorePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

/** Resolves the launcher's theme, and tells the family's apps when it changes. */
class ThemePublisher(
    private val context: Context,
    private val uiSettings: UiSettings,
    private val themes: ThemeRepository,
) {
    /** Counts changes of the device's own colours, which no setting of ours reports. */
    private val deviceColors = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val theme: Flow<ThemeSnapshot> = combine(
        uiSettings.colorsId.flatMapLatest { themes.colors.getOrDefault(it) },
        uiSettings.shapesId.flatMapLatest { themes.shapes.getOrDefault(it) },
        uiSettings.compatModeColors,
        deviceColors,
    ) { colors, shapes, wallpaperOnly, _ ->
        ThemeSnapshot(
            corner = shapes.baseShape.radii?.firstOrNull() ?: 12,
            light = colors.lightColorScheme.merge(DefaultLightColorScheme).resolve(paletteOf(colors, wallpaperOnly, false)),
            dark = colors.darkColorScheme.merge(DefaultDarkColorScheme).resolve(paletteOf(colors, wallpaperOnly, true)),
        )
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    @Volatile private var latest: ThemeSnapshot? = null

    /** The primary colour for the notifications Escale posts; 0, Android's own choice, until the theme is known. */
    val accent: Int
        get() {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            return latest?.let { if (night) it.dark else it.light }?.get("primary") ?: 0
        }

    private fun paletteOf(colors: Colors, wallpaperOnly: Boolean, dark: Boolean): CorePalette {
        val device = if (Build.VERSION.SDK_INT >= 31 && !wallpaperOnly) systemCorePalette(context)
        else corePaletteOf(wallpaperColor(), dark)
        return colors.corePalette.merge(device)
    }

    private fun wallpaperColor(): Int {
        val color = if (Build.VERSION.SDK_INT >= 27) {
            WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()
        } else null
        return color ?: 0xFF3C6089.toInt()
    }

    /** Watches for the life of the process. A theme the apps were already told about is not sent again. */
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        context.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = deviceColors.update { it + 1 }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
        if (Build.VERSION.SDK_INT >= 27) {
            WallpaperManager.getInstance(context).addOnColorsChangedListener(
                { _, _ -> deviceColors.update { it + 1 } }, Handler(Looper.getMainLooper()),
            )
        }
        val sent = context.getSharedPreferences("theme_contract", Context.MODE_PRIVATE)
        theme.onEach { latest = it }.debounce(300).onEach {
            val hash = it.hashCode()
            if (sent.contains("hash") && sent.getInt("hash", 0) == hash) return@onEach
            for (client in ThemeContract.clientsOf(context.packageName)) {
                context.sendBroadcast(Intent(ThemeContract.ACTION_CHANGED).setPackage(client))
            }
            sent.edit().putInt("hash", hash).apply()
        }.launchIn(scope)
    }
}
