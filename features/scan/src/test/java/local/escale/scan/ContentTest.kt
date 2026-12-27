package local.escale.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ContentTest {
    private inline fun <reified T : Content> read(text: String): T {
        val content = Content.of(text)
        assertTrue("$text was read as $content", content is T)
        return content as T
    }

    @Test fun `web addresses`() {
        val plain = read<Content.Web>("https://example.org/a?id=4")
        assertNull(plain.clean)
        assertTrue(plain.check.warnings.isEmpty())
        assertEquals("https://example.org/a?id=4#x", read<Content.Web>("https://example.org/a?utm_source=qr&id=4&fbclid=1#x").clean)
        assertEquals("https://example.org/", read<Content.Web>("https://example.org/?utm_source=qr").clean)
        assertEquals("https://example.org/path", read<Content.Web>("example.org/path").url)
        assertEquals("HTTPS://EXAMPLE.ORG", read<Content.Web>("HTTPS://EXAMPLE.ORG").url)
        assertEquals("https://example.org", read<Content.Web>("URL:https://example.org").url)
    }

    @Test fun `web addresses that mislead`() {
        assertEquals("evil.example", read<Content.Web>("https://bank.example@evil.example/").check.host)
        assertEquals(listOf(UrlWarning.USER_INFO), read<Content.Web>("https://bank.example@evil.example/").check.warnings)
        assertEquals(listOf(UrlWarning.INTERNATIONAL_DOMAIN), read<Content.Web>("https://exаmple.org").check.warnings)
        assertEquals(listOf(UrlWarning.IP_ADDRESS, UrlWarning.INSECURE), read<Content.Web>("http://192.168.1.1/").check.warnings)
        assertEquals(listOf(UrlWarning.SHORTENER), read<Content.Web>("https://bit.ly/x").check.warnings)
    }

    @Test fun `links and plain text`() {
        read<Content.Link>("bitcoin:abc?amount=1")
        read<Content.Link>("market://details?id=org.example")
        read<Content.Text>("javascript:alert(1)")
        read<Content.Text>("intent:#Intent;component=a/b;end")
        read<Content.Text>("Hello: this is text")
        read<Content.Text>("")
        read<Content.Text>("12345")
    }

    @Test fun mail() {
        val mail = read<Content.Email>("mailto:me@example.org?subject=Ol%C3%A1%20you&body=a+b")
        assertEquals("me@example.org", mail.to)
        assertEquals("Olá you", mail.subject)
        assertEquals("a+b", mail.body)
        assertEquals("Hi; you", read<Content.Email>("""MATMSG:TO:me@example.org;SUB:Hi\; you;BODY:x;;""").subject)
    }

    @Test fun `phones and messages`() {
        assertEquals("+55 35 99999-0000", read<Content.Phone>("tel:+55 35 99999-0000").number)
        val message = read<Content.Message>("SMSTO:+5535999990000:Hello: you")
        assertEquals("+5535999990000", message.number)
        assertEquals("Hello: you", message.body)
        assertNull(read<Content.Message>("sms:123").body)
        assertEquals("a b", read<Content.Message>("sms:123?body=a%20b").body)
    }

    @Test fun places() {
        assertEquals("geo:-22.25,-45.7?q=-22.25,-45.7", read<Content.Place>("geo:-22.25,-45.7").uri)
        assertEquals("geo:0,0?q=Home", read<Content.Place>("geo:0,0?q=Home").uri)
        read<Content.Link>("geo:123,0")
    }

    @Test fun wifi() {
        val wifi = read<Content.Wifi>("""WIFI:T:WPA;S:My\;Net;P:a\:b:c\\d;H:true;;""")
        assertEquals("My;Net", wifi.ssid)
        assertEquals("""a:b:c\d""", wifi.password)
        assertTrue(wifi.hidden)
        assertTrue(wifi.isSecret)
        assertEquals(Content.Wifi.Security.Wpa3, read<Content.Wifi>("WIFI:S:x;T:SAE;P:12345678").security)
        val open = read<Content.Wifi>("WIFI:S:Cafe;T:nopass;P:;;")
        assertEquals(Content.Wifi.Security.Open, open.security)
        assertFalse(open.isSecret)
        assertEquals(Content.Wifi.Security.Enterprise, read<Content.Wifi>("WIFI:S:x;T:WPA2-EAP;E:PEAP;I:me;P:y;;").security)
    }

    @Test fun `what is made reads back`() {
        val wifi = read<Content.Wifi>(Compose.wifi("""A;b:"c\""", "p,w;1", true))
        assertEquals("""A;b:"c\""", wifi.ssid)
        assertEquals("p,w;1", wifi.password)
        val contact = read<Content.Contact>(Compose.contact("Ana, de Souza", "+55 35", "a@b.org", "A;B", "https://b.org"))
        assertEquals("Ana, de Souza", contact.name)
        assertEquals("A;B", contact.company)
        assertEquals("https://b.org", contact.website)
        val mail = read<Content.Email>(Compose.email("a@b.org", "Olá & you", "1+1"))
        assertEquals("Olá & you", mail.subject)
        assertEquals("1+1", mail.body)
        assertEquals("x: y", read<Content.Message>(Compose.message("+55 1", "x: y")).body)
        assertEquals(-45.7, read<Content.Place>(Compose.place("-22,25", "-45.7")).longitude, 0.0)
        assertEquals("", Compose.place("91", "0"))
    }

    @Test fun contacts() {
        val card = read<Content.Contact>(
            "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Souza;Ana;Maria;Dr.;\r\nitem1.TEL;TYPE=CELL:+55 35 1\r\nTEL;VALUE=uri:tel:+55-2\r\n" +
                "ORG:Example;Lab\r\nADR;TYPE=HOME:;;Rua A\\, 1;Santa Rita;MG;37540;Brasil\r\nNOTE:one\\ntwo thr\r\n ee\r\nEND:VCARD\r\n",
        )
        assertEquals("Dr. Ana Maria Souza", card.name)
        assertEquals(listOf("+55 35 1", "+55-2"), card.phones)
        assertEquals("Example, Lab", card.company)
        assertEquals("Rua A, 1\nSanta Rita\nMG\n37540\nBrasil", card.address)
        assertEquals("one\ntwo three", card.note)
        val short = read<Content.Contact>("MECARD:N:Souza,Ana;TEL:1;TEL:2;EMAIL:a@b.org;URL:https\\://b.org;;")
        assertEquals("Ana Souza", short.name)
        assertEquals(listOf("1", "2"), short.phones)
        assertEquals("https://b.org", short.website)
    }

    @Test fun events() {
        val event = read<Content.Event>(
            "BEGIN:VCALENDAR\nBEGIN:VTIMEZONE\nDTSTART:19700101T000000\nEND:VTIMEZONE\nBEGIN:VEVENT\nSUMMARY:Party\n" +
                "DTSTART;TZID=America/Sao_Paulo:20261222T200000\nDTEND:20261223T010000Z\nBEGIN:VALARM\nDESCRIPTION:Alarm\nEND:VALARM\n" +
                "DESCRIPTION:Bring\\, cake\nEND:VEVENT\nEND:VCALENDAR",
        )
        assertEquals("Party", event.title)
        assertEquals("Bring, cake", event.description)
        assertEquals(Moment(1_797_980_400_000, false), event.start)
        assertEquals(Moment(1_797_987_600_000, false), event.end)
        assertEquals(Moment(1_797_897_600_000, true), moment("20261222"))
        assertNull(moment("soon"))
    }

    @Test fun `one-time codes`() {
        val code = read<Content.OneTimeCode>("otpauth://totp/Example:me%40example.org?secret=ABC&issuer=Example")
        assertEquals("Example:me@example.org", code.account)
        assertTrue(code.isSecret)
    }

    @Test fun pix() {
        assertEquals("29B1", checksum("123456789"))
        val code = pixCode("a@b.org", "José da Conceição", "Santa Rita do Sapucaí", BigDecimal("12.5"))
        val pix = read<Content.Payment>(code)
        assertEquals("JOSE DA CONCEICAO", pix.name)
        assertEquals(BigDecimal("12.50"), pix.amount)
        assertFalse(pix.damaged)
        assertTrue(read<Content.Payment>(code.replace("12.50", "92.50")).damaged)
        assertNull(read<Content.Payment>(pixCode("a@b.org", "A", "B", null)).amount)
    }

    @Test fun sepa() {
        val transfer = read<Content.Payment>("BCD\n002\n1\nSCT\nBPOTBEB1\nRed Cross\nBE72000000001616\nEUR1.5\n\n\nThanks")
        assertEquals("BE72000000001616", transfer.iban)
        assertEquals(BigDecimal("1.5"), transfer.amount)
        assertEquals("Thanks", transfer.reference)
    }

    @Test fun products() {
        assertTrue((Content.of("9788535902778", true) as Content.Product).isBook)
        assertFalse((Content.of("7891000100103", true) as Content.Product).isBook)
    }

    @Test fun making() {
        for (kind in listOf(Kind.Qr, Kind.Aztec, Kind.DataMatrix, Kind.Pdf417, Kind.Code128)) {
            val made = make("Hello 123", kind)
            assertTrue("$kind", made != null && made.width > 8)
        }
        assertEquals(1f, make("Olá", Kind.Qr)!!.ratio)
        assertEquals(1, make("7891000100103", Kind.Ean13)!!.height)
        assertNull(make("abc", Kind.Ean13))
        assertNull(make("7891000100104", Kind.Ean13))
        assertNull(make("", Kind.Qr))
        assertNull(make("x".repeat(9000), Kind.Qr))
    }

    @Test fun `history keeps one of each`() {
        val a = Code("a", "QR_CODE")
        val b = Code("b", "QR_CODE")
        val merged = ScanHistory.merge(listOf(Scanned(a, 3)), listOf(Scanned(b, 2), Scanned(a, 1)))
        assertEquals(listOf(Scanned(a, 3), Scanned(b, 2)), merged)
    }

    @Test fun `large pictures are halved`() {
        assertEquals(1, sampleSize(4000, 3000))
        assertEquals(2, sampleSize(8000, 6000))
    }

    @Test
    fun aWireGuardKeyIsNotKept() {
        assertTrue(Content.of("[Interface]\nPrivateKey = abc=\nAddress = 10.0.0.2/32\n\n[Peer]\nPublicKey = def=").isSecret)
        assertFalse(Content.of("[Peer]\nPublicKey = def=").isSecret)
    }
}
