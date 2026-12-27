// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** All keys, names and addresses are made up. */
class WireGuardConfigTest {
    private fun lines(config: WireGuardConfig, name: String) =
        config.toEngine().lines().filter { it.startsWith("$name=") }.map { it.substringAfter('=') }

    private fun reason(text: String): WireGuardError.Reason {
        try {
            WireGuardConfig.parse(text)
        } catch (e: WireGuardError) {
            return e.reason
        }
        fail("Read: $text")
        throw AssertionError()
    }

    @Test
    fun aSplitTunnelWithoutDnsGetsItsOwnAddressAsServer() {
        val home = WireGuardConfig.parse(Samples.SPLIT)
        assertFalse(home.isFull)
        assertTrue(home.dns.isEmpty())
        // The engine's "proxy: invalid config" comes from a missing server.
        assertEquals(listOf("10.20.0.2"), lines(home, "dns"))
        assertEquals(listOf("10.20.0.2/32"), lines(home, "address"))
        assertEquals(listOf("10.20.0.1/32", "192.168.77.0/24"), lines(home, "allowed_ip"))
        assertEquals(listOf("home.example.org:51820"), lines(home, "endpoint"))
        assertEquals(listOf("auto"), lines(home, "mtu"))
    }

    @Test
    fun knowsTheNetworkItLeadsTo() {
        fun at(vararg addresses: String) = addresses.map { parseAddress(it)!! }
        val home = WireGuardConfig.parse(Samples.SPLIT)
        assertTrue(home.leadsTo(at("fd00::5", "192.168.77.30")))
        assertFalse(home.leadsTo(at("192.168.1.30")))
        assertFalse(home.leadsTo(emptyList()))
        // Their traffic must never go out another way.
        assertFalse(WireGuardConfig.parse(Samples.FULL).leadsTo(at("192.168.77.30")))
        for (more in listOf("0.0.0.0/1, 128.0.0.0/1", "203.0.113.0/24"))
            assertFalse(WireGuardConfig.parse(Samples.SPLIT.replace("192.168.77.0/24", "192.168.77.0/24, $more")).leadsTo(at("192.168.77.30")))
    }

    @Test
    fun aSummaryNamesWhatIsInUse() {
        val config = NetworkConfig(tunnels = listOf(Tunnel(1, "Home", Samples.SPLIT, true), Tunnel(2, "VPN", Samples.FULL, true)))
        val paused = NetworkState(Phase.On, questions = 200, blocked = 50, tunnels = listOf(TunnelState(1, paused = true)))
        assertEquals(listOf("VPN"), Summary(config, paused).tunnels.map { it.name })
        assertEquals("VPN", Summary(config, paused).dns)
        assertEquals(25, Summary(config, paused).blockedShare)
        assertEquals("Quad9", Summary(config.copy(dns = "https://dns.quad9.net/dns-query"), paused).dns)
        assertEquals("dns.example.org", Summary(config.copy(dns = "tls://dns.example.org"), paused).dns)
        assertEquals(null, Summary(NetworkConfig(), NetworkState()).dns)
    }

    @Test
    fun aFullTunnelKeepsWhatItsFileSays() {
        val vpn = WireGuardConfig.parse(Samples.FULL)
        assertTrue(vpn.isFull && vpn.takesAll(false) && vpn.takesAll(true))
        assertEquals(listOf("10.2.0.1,internal.example"), lines(vpn, "dns"))
        assertEquals(listOf("1380"), lines(vpn, "mtu"))
        assertEquals(listOf("25"), lines(vpn, "persistent_keepalive_interval"))
        assertEquals(listOf("[2001:db8::1]:51820"), lines(vpn, "endpoint"))
        assertEquals(64, lines(vpn, "preshared_key").single().length)
        assertEquals(64, lines(vpn, "private_key").single().length)
    }

    @Test
    fun everyPeerStartsWithItsKey() {
        val two = WireGuardConfig.parse(Samples.SPLIT + "\n[Peer]\nPublicKey = ${Samples.KEY_C}\nAllowedIPs = 10.9.0.0/16\n")
        val names = two.toEngine().lines().map { it.substringBefore('=') }
        assertEquals(2, names.count { it == "public_key" })
        assertTrue(names.indexOf("allowed_ip") > names.indexOf("public_key"))
        assertTrue(names.indexOf("private_key") < names.indexOf("public_key"))
    }

    @Test
    fun theFormIsForgiving() {
        val config = WireGuardConfig.parse(
            "\uFEFF# from the router\r\n[interface]\r\nprivatekey=${Samples.KEY_A}\r\nADDRESS = 10.20.0.2/24 , fd00::2\r\nPostUp = echo hi\r\n\r\n" +
                "[PEER]\r\npublickey = ${Samples.KEY_B} # home\r\nAllowedIPs=\r\nPersistentKeepalive = off\r\n",
        )
        assertEquals(listOf("10.20.0.2/32,fd00:0:0:0:0:0:0:2/128"), lines(config, "address"))
        assertTrue(config.allowedIps.isEmpty())
        assertTrue(lines(config, "persistent_keepalive_interval").isEmpty())
    }

    @Test
    fun appsOfTheOfficialAppAreKept() {
        val only = WireGuardConfig.parse(Samples.SPLIT.replace("[Interface]", "[Interface]\nIncludedApplications = org.a, org.b"))
        assertTrue(only.forSomeApps && only.isFor(listOf("org.b")))
        assertFalse(only.isFor(listOf("org.c")))
        val without = WireGuardConfig.parse(Samples.SPLIT.replace("[Interface]", "[Interface]\nExcludedApplications = org.a"))
        assertTrue(without.isFor(emptyList()) && without.isFor(listOf("org.c")))
        assertFalse(without.isFor(listOf("org.a")))
    }

    @Test
    fun errorsSayWhatIsWrong() {
        assertEquals(WireGuardError.Reason.NotWireGuard, reason("hello"))
        assertEquals(WireGuardError.Reason.NotWireGuard, reason(""))
        assertEquals(WireGuardError.Reason.NoPrivateKey, reason("[Interface]\nAddress = 10.0.0.1\n[Peer]\nPublicKey = ${Samples.KEY_B}"))
        assertEquals(WireGuardError.Reason.NoPeer, reason("[Interface]\nPrivateKey = ${Samples.KEY_A}\nAddress = 10.0.0.1"))
        assertEquals(WireGuardError.Reason.NoAddress, reason("[Interface]\nPrivateKey = ${Samples.KEY_A}\n[Peer]\nPublicKey = ${Samples.KEY_B}"))
        assertEquals(WireGuardError.Reason.BadKey, reason(Samples.SPLIT.replace(Samples.KEY_B, "AAAA")))
        assertEquals(WireGuardError.Reason.BadAddress, reason(Samples.SPLIT.replace("192.168.77.0/24", "192.168.77.0/33")))
        assertEquals(WireGuardError.Reason.BadEndpoint, reason(Samples.SPLIT.replace("home.example.org:51820", "home.example.org")))
        // What it cannot do must not be left out in silence: this one would never connect.
        assertEquals(WireGuardError.Reason.UnknownLine, reason(Samples.SPLIT.replace("[Interface]", "[Interface]\nJc = 4")))
    }

    @Test
    fun anErrorNeverShowsAKey() = try {
        WireGuardConfig.parse(Samples.SPLIT.replace(Samples.KEY_A, "x" + Samples.KEY_A))
        fail()
    } catch (e: WireGuardError) {
        assertFalse(Samples.KEY_A.take(12) in e.message.orEmpty())
    }
}

internal object Samples {
    const val KEY_A = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
    const val KEY_B = "ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8="
    const val KEY_C = "QEFCQ0RFRkdISUpLTE1OT1BRUlNUVVZXWFlaW1xdXl8="

    /** A home network behind a router, as its phone has it: no DNS line. */
    const val SPLIT = """[Interface]
PrivateKey = $KEY_A
Address = 10.20.0.2/32

[Peer]
PublicKey = $KEY_B
AllowedIPs = 10.20.0.1/32, 192.168.77.0/24
Endpoint = home.example.org:51820
"""

    /** A VPN provider. */
    const val FULL = """[Interface]
PrivateKey = $KEY_A
Address = 10.2.0.2/32, fd00:2::2/128
DNS = 10.2.0.1, internal.example
MTU = 1380

[Peer]
PublicKey = $KEY_B
PresharedKey = $KEY_C
AllowedIPs = 0.0.0.0/0, ::/0
Endpoint = [2001:db8::1]:51820
PersistentKeepalive = 25
"""

    fun active(id: Int, text: String) = ActiveTunnel(id, "t$id", WireGuardConfig.parse(text))
}
