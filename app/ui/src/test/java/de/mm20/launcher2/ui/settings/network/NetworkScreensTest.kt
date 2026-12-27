// SPDX-License-Identifier: GPL-3.0-or-later
package de.mm20.launcher2.ui.settings.network

import android.app.Application
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.ui.launcher.widgets.companion.NetworkStats
import org.junit.Assert.assertEquals
import com.github.takahirom.roborazzi.captureRoboImage
import de.mm20.launcher2.preferences.preferencesModule
import de.mm20.launcher2.themes.DefaultThemeId
import de.mm20.launcher2.themes.colors.DefaultDarkColorScheme
import de.mm20.launcher2.themes.colors.DefaultLightColorScheme
import de.mm20.launcher2.themes.colors.EmptyCorePalette
import de.mm20.launcher2.themes.shapes.CornerStyle
import de.mm20.launcher2.themes.shapes.Shape
import de.mm20.launcher2.ui.locals.LocalBackStack
import de.mm20.launcher2.ui.theme.colorscheme.darkColorSchemeOf
import de.mm20.launcher2.ui.theme.colorscheme.lightColorSchemeOf
import de.mm20.launcher2.ui.theme.shapes.shapesOf
import local.escale.network.AppRule
import local.escale.network.Event
import local.escale.network.KnownLists
import local.escale.network.ListSource
import local.escale.network.ListState
import local.escale.network.NetworkConfig
import local.escale.network.NetworkState
import local.escale.network.Phase
import local.escale.network.Problem
import local.escale.network.Reason
import local.escale.network.Tunnel
import local.escale.network.TunnelState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Base64
import java.util.TimeZone

/**
 * The network screens with sample values, drawn on the JVM in light and dark and with Escale's square
 * and round corners. `gradle :app:ui:recordRoborazziDebug` draws them into build/screenshots.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
class NetworkScreensTest(private val dark: Boolean, private val corner: Int) {
    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        // The colours ask Escale's settings whether to use the device's palette.
        startKoin {
            androidContext(RuntimeEnvironment.getApplication())
            modules(preferencesModule)
        }
    }

    @After
    fun tearDown() = stopKoin()

    private fun shoot(file: String, content: @Composable () -> Unit) =
        captureRoboImage("build/screenshots/network_${file}_${if (dark) "dark" else "light"}_r$corner.png") { Themed(content) }

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val colors = de.mm20.launcher2.themes.colors.Colors(
            id = DefaultThemeId, builtIn = true, name = "", corePalette = EmptyCorePalette,
            lightColorScheme = DefaultLightColorScheme, darkColorScheme = DefaultDarkColorScheme,
        )
        val shapes = de.mm20.launcher2.themes.shapes.Shapes(
            id = DefaultThemeId, builtIn = true, name = "",
            baseShape = Shape(corners = CornerStyle.Rounded, radii = intArrayOf(corner, corner, corner, corner)),
        )
        CompositionLocalProvider(LocalBackStack provides NavBackStack<NavKey>(NetworkRoute)) {
            MaterialExpressiveTheme(
                if (isSystemInDarkTheme()) darkColorSchemeOf(colors) else lightColorSchemeOf(colors), shapes = shapesOf(shapes), content = content,
            )
        }
    }

    private val now = System.currentTimeMillis()
    private val key = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })
    private val home = Tunnel(
        1, "Home", "[Interface]\nPrivateKey = $key\nAddress = 10.0.0.2/32\n\n[Peer]\nPublicKey = $key\n" +
            "Endpoint = home.example.net:51820\nAllowedIPs = 10.0.0.1/32, 192.168.77.0/24\nPersistentKeepalive = 25", enabled = true,
    )
    private val travel = Tunnel(
        2, "Travel", "[Interface]\nPrivateKey = $key\nAddress = 10.9.0.2/32\nDNS = 10.9.0.1\n\n[Peer]\nPublicKey = $key\n" +
            "Endpoint = vpn.example.com:51820\nAllowedIPs = 0.0.0.0/0, ::/0",
    )
    private val config = NetworkConfig(
        dns = "https://dns.adguard-dns.com/dns-query",
        lists = listOf(KnownLists[0], ListSource("own", "lists.example.org · trackers.txt", "https://lists.example.org/trackers.txt")),
        apps = mapOf("org.example.game" to AppRule.Blocked, "org.example.podcasts" to AppRule.WifiOnly, "org.example.bank" to AppRule.LeftOut),
        domains = mapOf("ads.example.com" to false, "shop.example.net" to true),
        tunnels = listOf(home, travel),
    )
    private val lists = mapOf(
        "hagezi-light" to ListState(KnownLists[0].url, 104_512, now - 5 * 3_600_000),
        "own" to ListState("", 0, 0, failed = true),
    )
    private val state = NetworkState(
        Phase.On, questions = 5_312, blocked = 1_207, dnsWorks = true,
        tunnels = listOf(TunnelState(1, up = true, lastAnswer = now - 40_000, received = 48_300_000, sent = 2_100_000)),
    )

    private fun main(file: String, now: NetworkOverview) = shoot(file) { NetworkMain(now, {}, {}, {}, {}, {}) }

    @Test
    @Config(qualifiers = "w360dp-h1100dp-xhdpi")
    fun on() = main("on", NetworkOverview(true, config, state, lists))

    @Test
    @Config(qualifiers = "w360dp-h1100dp-xhdpi")
    fun off() = main("off", NetworkOverview(problem = Problem.Revoked))

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun warnings() = main(
        "warnings", NetworkOverview(true, config, state.copy(dnsWorks = false, privateDns = true, lockdown = true), lists, localNetwork = false),
    )

    @Test
    @Config(qualifiers = "w360dp-h900dp-xhdpi")
    fun dns() = shoot("dns") { DnsChoice("tls://dns.example.org") {} }

    @Test
    @Config(qualifiers = "w360dp-h1000dp-xhdpi")
    fun blocklists() = shoot("lists") { Blocklists(config.lists, lists, emptySet(), {}, {}) }

    @Test
    fun apps() = shoot("apps") {
        AppRules(
            listOf(
                NetworkApp("org.example.browser", "Browser", false), NetworkApp("org.example.game", "Game", false),
                NetworkApp("org.example.bank", "Bank", false), NetworkApp("org.example.podcasts", "Podcasts", false), NetworkApp("org.example.mail", "Mail", false),
            ),
            config.apps,
        ) { _, _ -> }
    }

    @Test
    fun appRule() = shoot("app_rule") { AppRuleDialog("Podcasts", AppRule.WifiOnly, {}, {}) }

    @Test
    fun domains() = shoot("domains") { DomainRules(config.domains) {} }

    @Test
    fun domain() = shoot("domain") { DomainDialog("ads.example.com", false, {}) { _, _ -> } }

    @Test
    fun widget() = shoot("widget") {
        Surface { Column(Modifier.padding(8.dp)) {
            NetworkStats(true, config.copy(tunnels = listOf(home, travel.copy(enabled = true))), state.copy(since = now - 7_500_000, tunnels = state.tunnels + TunnelState(2, paused = true)), {}, {})
            NetworkStats(false, config, NetworkState(), {}, {})
        } }
    }

    @Test
    fun tile() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(TileText(true, "Home", "DNS: AdGuard DNS"), networkTile(context, true, config, state))
        assertEquals(TileText(true, "Protection", "DNS: Automatic"), networkTile(context, true, NetworkConfig(), NetworkState(Phase.On)))
        assertEquals(TileText(false, "Protection", "Off"), networkTile(context, false, config, NetworkState()))
    }

    @Test
    fun tunnels() = shoot("tunnels") { WireGuardTunnels(config.tunnels, true, state, null, { _, _ -> }, {}, {}, {}, {}) }

    @Test
    fun noTunnels() = shoot("tunnels_empty") {
        WireGuardTunnels(emptyList(), false, NetworkState(), "Escale does not know this line: jc", { _, _ -> }, {}, {}, {}, {})
    }

    @Test
    fun tunnel() = shoot("tunnel") { TunnelPage(home, true, state, true, {}, {}, {}) }

    @Test
    fun fullTunnel() = shoot("tunnel_full") { TunnelPage(travel, false, NetworkState(), false, {}, {}, {}) }

    @Test
    fun tunnelText() = shoot("tunnel_text") { TunnelText("Home", home.config, {}) { _, _ -> null } }

    @Test
    fun activity() = shoot("activity") {
        ActivityLog(
            listOf(
                Event(1_766_700_000_000, target = "tracker.example.com", blocked = Reason.List, list = "HaGeZi Light", count = 14, dns = true),
                Event(1_766_699_990_000, "org.example.browser", "www.example.org"),
                Event(1_766_699_980_000, "org.example.mail", "192.168.77.12", tunnel = "Home"),
                Event(1_766_699_970_000, "org.example.game", "play.example.com", Reason.App, count = 3),
                Event(1_766_699_960_000, "", "203.0.113.9"),
            ),
            mapOf("org.example.browser" to "Browser", "org.example.mail" to "Mail", "org.example.game" to "Game"), emptyMap(), { _, _ -> }, {}, {},
        )
    }

    @Test
    fun noActivity() = shoot("activity_empty") { ActivityLog(emptyList(), emptyMap(), emptyMap(), { _, _ -> }, {}, {}) }

    @Test
    fun aWrongConfigurationSaysWhatIsWrong() {
        val context = RuntimeEnvironment.getApplication()
        assertNull(problem(context, home.config))
        assertEquals("Escale does not know this line: jc", problem(context, home.config.replace("[Peer]", "Jc = 4\n[Peer]")))
        assertEquals("A key is not complete", problem(context, home.config.replace(key, "abc")))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} corner={1}")
        fun looks() = listOf(arrayOf<Any>(false, 24), arrayOf<Any>(true, 0))
    }
}
