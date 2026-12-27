// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class RoutesTest {
    private fun routes(skipLocal: Boolean, tunnel: String? = null, v6: Boolean = false) =
        Routes.of(skipLocal, tunnel?.let { WireGuardConfig.parse(it).allowedIps }.orEmpty(), v6)

    private fun List<Cidr>.take(address: String) = any { parseAddress(address)!! in it }

    @Test
    fun everythingWithoutTheLocalNetwork() {
        val routes = routes(skipLocal = true, v6 = true)
        for (outside in listOf("1.1.1.1", "9.255.255.255", "11.0.0.0", "172.15.0.1", "172.32.0.1", "192.167.0.1", "192.169.0.1", "223.255.255.255", "100.64.0.1", "2001:db8::1"))
            assertTrue(outside, routes.take(outside))
        for (local in listOf("10.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.0.1", "169.254.1.1", "224.0.0.251", "255.255.255.255", "fe80::1", "fd00::1", "ff02::fb"))
            assertFalse(local, routes.take(local))
        assertEquals("no block twice", routes.size, routes.distinct().size)
        assertTrue("${routes.size} routes", routes.size < 80)
    }

    @Test
    fun aTunnelsLocalNetworkComesBack() {
        val routes = routes(skipLocal = true, tunnel = Samples.SPLIT)
        assertTrue(routes.take("192.168.77.20") && routes.take("10.20.0.1"))
        assertFalse(routes.take("192.168.51.1") || routes.take("10.20.0.3"))
    }

    @Test
    fun aFullTunnelLeavesTheLocalNetworkAlone() = assertFalse(routes(skipLocal = true, tunnel = Samples.FULL, v6 = true).take("192.168.1.1"))

    @Test
    fun withoutIpv6ThereIsNoRouteForIt() {
        assertTrue(routes(skipLocal = true, tunnel = Samples.FULL).none { it.isV6 })
        assertEquals(listOf(Cidr.ALL_V4), routes(skipLocal = false))
    }

    @Test
    fun blocksAreReadStrictly() {
        assertEquals("192.168.77.0/24", Cidr.parse("192.168.77.7/24").toString())
        assertEquals(Cidr.parse("1.2.3.4/32"), Cidr.parse("1.2.3.4"))
        for (wrong in listOf("1.2.3", "1.2.3.4/33", "example.org", "1.2.3.256", "::/129", "", "1.2.3.4/x")) assertNull(wrong, Cidr.parse(wrong))
    }
}

class DnsServerTest {
    @Test
    fun theThreeForms() {
        assertEquals(DnsServer.Https("https://dns.adguard-dns.com/dns-query"), DnsServer.parse(" https://dns.adguard-dns.com/dns-query "))
        assertEquals(DnsServer.Https("https://1.1.1.1/dns-query"), DnsServer.parse("https://1.1.1.1/dns-query"))
        assertEquals(DnsServer.Https("https://d.adguard-dns.com/dns-query/ab12cd34"), DnsServer.parse("https://d.adguard-dns.com/dns-query/ab12cd34"))
        assertEquals(DnsServer.Tls("dns.quad9.net"), DnsServer.parse("tls://dns.quad9.net"))
        assertEquals(DnsServer.Tls("dns.quad9.net:853"), DnsServer.parse("tls://dns.quad9.net:853"))
        assertEquals(DnsServer.Plain(listOf("9.9.9.9", "149.112.112.112")), DnsServer.parse("9.9.9.9, 149.112.112.112"))
    }

    @Test
    fun whatIsNoServer() {
        for (wrong in listOf("", "http://dns.example.com/dns-query", "https://", "dns.example.com", "tls://", "tls://x", "1.2.3.4.5", "https://user@evil.example/", "9.9.9.9 dns"))
            assertNull(wrong, DnsServer.parse(wrong))
    }

    @Test
    fun allOfTheKnownOnesCanBeRead() = KnownDnsServers.forEach { assertNotNull(it.name, DnsServer.parse(it.address)) }
}

class ListsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun compile(text: String): BlockList {
        val file = folder.newFile()
        BlockList.compile(text.reader().buffered(), file)
        return BlockList.open(file)!!
    }

    @Test
    fun adblockRules() {
        val list = compile("[Adblock Plus]\n! note\n||ads.example.com^\n@@||fine.ads.example.com^\n||big.net^\$important\n||narrow.net^\$third-party\n/banner[0-9]/\n||UPPER.org^")
        assertTrue(list.blocks("ads.example.com") && list.blocks("a.b.ads.example.com") && list.blocks("big.net") && list.blocks("upper.org"))
        assertFalse(list.blocks("fine.ads.example.com") || list.blocks("x.fine.ads.example.com") || list.blocks("example.com") || list.blocks("narrow.net") || list.blocks("badads.example.com"))
        assertEquals(3, list.size)
    }

    @Test
    fun hostsAndPlainNamesAreThatNameAlone() {
        val list = compile("# hosts\n127.0.0.1 localhost\n0.0.0.0 ads.example.com # comment\n0.0.0.0 0.0.0.0\n::1 ip6-localhost\nplain.example.org\n*.wild.example.org\n")
        assertTrue(list.blocks("ads.example.com") && list.blocks("plain.example.org") && list.blocks("a.wild.example.org"))
        assertFalse(list.blocks("x.ads.example.com") || list.blocks("x.plain.example.org") || list.blocks("localhost") || list.blocks("0.0.0.0"))
        assertEquals(3, list.size)
    }

    @Test
    fun anEmptyOrBrokenFileBlocksNothing() {
        assertFalse(compile("<html>Please log in</html>").blocks("example.com"))
        assertNull(BlockList.open(folder.newFile().apply { writeText("rubbish") }))
        assertNull(BlockList.open(java.io.File(folder.root, "missing")))
    }

    @Test
    fun aListIsFetchedOnceAndKeptWhenTheNetFails() = runBlocking {
        val store = NetworkStore(folder.newFolder())
        val source = ListSource("a", "A", "https://lists.example/a")
        var answer: () -> Fetched = { Fetched("||ads.example.com^".byteInputStream(), "v1") }
        var asked = 0
        val seen = mutableListOf<String?>()
        val lists = Lists(store) { _, etag -> asked++; seen += etag; answer() }

        assertTrue(lists.refresh(listOf(source), all = false))
        assertFalse(lists.refresh(listOf(source), all = false))
        assertEquals(1, asked)
        assertTrue(BlockList.open(store.listFile("a"))!!.blocks("ads.example.com"))

        answer = { Fetched(null, "v1") }
        assertFalse(lists.refresh(listOf(source), all = true))
        assertEquals("v1", seen.last())

        answer = { throw IOException("offline") }
        assertFalse(lists.refresh(listOf(source), all = true))
        assertTrue(lists.states.value["a"]!!.failed)
        assertEquals(1, lists.states.value["a"]!!.names)
        assertTrue(BlockList.open(store.listFile("a"))!!.blocks("ads.example.com"))

        lists.refresh(emptyList(), all = false)
        assertFalse(store.listFile("a").exists())
        assertTrue(Lists(store) { _, _ -> throw IOException() }.states.value.isEmpty())
    }

    @Test
    fun domainsAreCleaned() {
        assertEquals("ads.example.com", Domains.clean(" https://Ads.Example.com/path?q "))
        assertEquals("example.com", Domains.clean("*.example.com."))
        assertEquals("xn--bcher-kva.example", Domains.clean("bücher.example"))
        for (wrong in listOf("", "localhost", "1.2.3.4", "a b.com", "-", "..")) assertNull(wrong, Domains.clean(wrong))
    }
}

class StoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun theConfigSurvives() {
        val store = NetworkStore(java.io.File(folder.root, "new"))
        assertEquals(NetworkConfig(), store.read())
        val config = NetworkConfig("tls://dns.quad9.net", apps = mapOf("a" to AppRule.Blocked), domains = mapOf("b.c" to true), tunnels = listOf(Tunnel(3, "Home", Samples.SPLIT, true)), skipLocal = false)
        store.write(config)
        assertEquals(config, NetworkStore(java.io.File(folder.root, "new")).read())
    }

    @Test
    fun bothProcessesSeeTheSwitchAndTheProblem() {
        val one = NetworkStore(folder.root)
        val other = NetworkStore(folder.root)
        one.enabled = true
        assertTrue(other.enabled)
        other.enabled = false
        assertFalse(one.enabled)
        other.problem = Problem.Revoked
        assertEquals(Problem.Revoked, one.problem)
        one.problem = null
        assertNull(other.problem)
    }

    @Test
    fun threeQuickBreakdownsAreEnough() {
        var time = 1_000_000L
        val guard = StartGuard(folder.newFile()) { time }
        repeat(StartGuard.LIMIT) { assertTrue(guard.starting()); time += 10_000 }
        assertFalse(guard.starting())
        assertTrue("the user may try again", guard.starting())
        guard.settled()
        repeat(10) { assertTrue(guard.starting()); time += StartGuard.WINDOW }
    }

    @Test
    fun theJournalCountsRepeats() {
        val journal = Journal(limit = 3)
        repeat(4) { journal.add(Event(it.toLong(), "a", "x.org", Reason.App)) }
        journal.add(Event(9, "b", "x.org"))
        assertEquals(listOf(1, 4), journal.all().map { it.count })
        assertEquals(3L, journal.all()[1].time)
        repeat(5) { journal.add(Event(1, "a", "$it.org")) }
        assertEquals(3, journal.all().size)
    }
}
