package local.escale.dav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressTest {
    @Test
    fun servers() {
        fun address(text: String) = Discovery.address(text)?.toString()?.trimEnd('/')
        assertEquals("https://cloud.example.org", address(" cloud.example.org "))
        assertEquals("https://example.org", address("alex@example.org"))
        assertEquals("http://10.0.0.2:5232/alex", address("http://10.0.0.2:5232/alex/"))
        assertEquals("https://cloud.example.org/remote.php/dav", address("https://cloud.example.org/remote.php/dav"))
        assertNull(address(""))
        assertNull(address("two words"))
        assertNull(address("ftp://example.org"))
    }

    @Test
    fun subscriptions() {
        assertEquals("https://example.org/a.ics", SubscriptionSync.address("webcal://example.org/a.ics"))
        assertEquals("http://example.org/a.ics", SubscriptionSync.address("http://example.org/a.ics"))
        assertEquals("https://example.org/a.ics", SubscriptionSync.address(" example.org/a.ics"))
        assertNull(SubscriptionSync.address("file:///sdcard/a.ics"))
        assertNull(SubscriptionSync.address("https://"))
    }

    @Test
    fun colors() {
        assertEquals(0xFF2E7D32.toInt(), SubscriptionSync.color("#2e7d32"))
        assertEquals(0xFF2E7D32.toInt(), SubscriptionSync.color("#2e7d3280"))
        assertNull(SubscriptionSync.color("green"))
    }

    @Test
    fun `names of new files`() {
        assertEquals("abc-1.ics", DavUtils.fileNameFromUid("abc-1", "ics"))
        assert(DavUtils.fileNameFromUid("a/b c", "ics").matches(Regex("[0-9a-f-]{36}\\.ics")))
    }
}
