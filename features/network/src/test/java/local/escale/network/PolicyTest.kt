// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PolicyTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val website = parseAddress("93.184.216.34")!!
    private val allowed = Verdict.Allow()

    private fun list(name: String, text: String): ActiveList {
        val file = folder.newFile()
        BlockList.compile(text.reader().buffered(), file)
        return ActiveList(name, BlockList.open(file)!!)
    }

    private fun Policy.open(app: String, to: String, wifi: Boolean = true, names: List<String> = emptyList()) =
        connection(listOf(app), parseAddress(to)!!, names, wifi)

    @Test
    fun appRules() {
        val policy = Policy(NetworkConfig(apps = mapOf("a" to AppRule.Blocked, "b" to AppRule.WifiOnly, "c" to AppRule.LeftOut)), tunnels = listOf(Samples.active(1, Samples.FULL)))
        assertEquals(Verdict.Block(Reason.App), policy.open("a", "1.1.1.1"))
        assertEquals(Verdict.Block(Reason.Mobile), policy.open("b", "1.1.1.1", wifi = false))
        assertEquals(Verdict.Allow(1), policy.open("b", "1.1.1.1"))
        assertEquals(allowed, policy.open("c", "1.1.1.1"))
        assertEquals("An ID shared by two apps follows the strictest", Verdict.Block(Reason.App), policy.connection(listOf("x", "a"), website, emptyList(), true))
    }

    @Test
    fun theUsersDomainsComeBeforeTheLists() {
        val policy = Policy(
            NetworkConfig(domains = mapOf("ads.example" to true, "bad.org" to false, "ok.bad.org" to true)),
            lists = listOf(list("L", "||example^\n||ads.example^\n||tracker.net^")),
        )
        assertEquals(allowed, policy.question("ads.example"))
        assertEquals(allowed, policy.question("x.ads.example"))
        assertEquals(Verdict.Block(Reason.Domain), policy.question("www.bad.org"))
        assertEquals(allowed, policy.question("ok.bad.org"))
        assertEquals(Verdict.Block(Reason.List, "L"), policy.question("a.tracker.net"))
        assertEquals(allowed, policy.question("nottracker.net"))
    }

    @Test
    fun trackersBehindAnAliasAreFound() {
        val policy = Policy(NetworkConfig(domains = mapOf("fine.shop" to true)), lists = listOf(list("L", "||tracker.net^")))
        assertEquals(Verdict.Block(Reason.List, "L"), policy.aliases("metrics.shop.com", listOf("shop.tracker.net", "cdn.net")))
        assertEquals(allowed, policy.aliases("metrics.shop.com", listOf("cdn.net")))
        assertEquals(allowed, policy.aliases("fine.shop", listOf("shop.tracker.net")))
    }

    @Test
    fun anAddressSharedWithAnotherSiteStaysOpen() {
        val policy = Policy(NetworkConfig(domains = mapOf("bad.org" to false)))
        assertEquals(Verdict.Block(Reason.Domain), policy.open("a", "1.2.3.4", names = listOf("bad.org")))
        assertEquals(allowed, policy.open("a", "1.2.3.4", names = listOf("bad.org", "good.org")))
    }

    @Test
    fun aSplitTunnelOnlyTakesItsNetworks() {
        val policy = Policy(NetworkConfig(), tunnels = listOf(Samples.active(1, Samples.SPLIT)))
        assertEquals(Verdict.Allow(1), policy.open("a", "192.168.77.7"))
        assertEquals(Verdict.Allow(1), policy.open("a", "10.20.0.1"))
        assertEquals(allowed, policy.open("a", "192.168.1.7"))
        assertEquals(allowed, policy.open("a", "1.1.1.1"))
        assertEquals(allowed, policy.open("a", "2606:4700::1111"))
        assertNull(policy.tunnelWithDns)
        assertNull(policy.tunnelForDns)
    }

    @Test
    fun homeAndAProviderAtOnce() {
        val policy = Policy(NetworkConfig(), tunnels = listOf(Samples.active(1, Samples.FULL), Samples.active(2, Samples.SPLIT)))
        assertEquals("The narrower network wins", Verdict.Allow(2), policy.open("a", "192.168.77.7"))
        assertEquals(Verdict.Allow(1), policy.open("a", "1.1.1.1"))
        assertEquals(1, policy.tunnelWithDns?.id)
    }

    @Test
    fun nothingGoesAroundAFullTunnel() {
        val v4 = Samples.FULL.replace("0.0.0.0/0, ::/0", "0.0.0.0/0")
        val policy = Policy(NetworkConfig(), tunnels = listOf(Samples.active(1, v4)))
        assertEquals(Verdict.Allow(1), policy.open("a", "1.1.1.1"))
        assertEquals(Verdict.Block(Reason.Tunnel), policy.open("a", "2606:4700::1111"))
        assertEquals("The local network is no way out", allowed, policy.open("a", "fe80::1"))
        // Unless the file leaves the app out of the tunnel.
        val some = Policy(NetworkConfig(), tunnels = listOf(Samples.active(1, v4.replace("[Interface]", "[Interface]\nExcludedApplications = a"))))
        assertEquals(allowed, some.open("a", "2606:4700::1111"))
        assertEquals(Verdict.Block(Reason.Tunnel), some.open("b", "2606:4700::1111"))
    }

    @Test
    fun whichWayDnsGoes() {
        val full = Samples.active(1, Samples.FULL)
        val split = Samples.active(2, Samples.SPLIT)
        val splitWithDns = Samples.active(3, Samples.SPLIT.replace("[Interface]", "[Interface]\nDNS = 192.168.77.1"))
        val chosen = NetworkConfig(dns = "https://dns.adguard-dns.com/dns-query")
        assertEquals("the user's server, through the tunnel", listOf(null, 1), Policy(chosen, tunnels = listOf(full, split)).let { listOf(it.tunnelWithDns?.id, it.tunnelForDns?.id) })
        assertEquals("the user's server, directly", listOf(null, null), Policy(chosen, tunnels = listOf(splitWithDns)).let { listOf(it.tunnelWithDns?.id, it.tunnelForDns?.id) })
        assertEquals("the tunnel's server", listOf(3, null), Policy(NetworkConfig(), tunnels = listOf(split, splitWithDns)).let { listOf(it.tunnelWithDns?.id, it.tunnelForDns?.id) })
    }
}
