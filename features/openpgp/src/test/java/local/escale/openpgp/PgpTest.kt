package local.escale.openpgp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Date

class PgpTest {
    @get:Rule val folder = TemporaryFolder()
    private val pass = "correct horse".toCharArray()
    private val text = "Olá, Ada!\r\nA second line \r\n".toByteArray()

    private inner class Person(name: String) {
        val ring = Keyring(folder.newFolder(name))
        var locked = false
        val pgp = Pgp(ring) { if (locked) null else pass }
        val key = ring.create(name, "${name.lowercase()}@example.org", pass)
        fun knows(other: Person) = apply { ring.add(ring.parse(other.pgp.export(other.key))) }
        fun open(bytes: ByteArray, signature: ByteArray? = null): Pair<Opened, ByteArray> {
            val out = ByteArrayOutputStream()
            return pgp.open(bytes.inputStream(), out, signature) to out.toByteArray()
        }
    }

    private val ada by lazy { Person("Ada") }
    private val bob by lazy { Person("Bob") }

    @Test fun encryptedAndSigned() {
        ada.knows(bob); bob.knows(ada)
        val sent = ada.pgp.encrypt(text, listOf(ada.ring.recipient("BOB@example.org")!!, ada.key), ada.key)
        assertTrue(sent.decodeToString().startsWith("-----BEGIN PGP MESSAGE-----\n\n"))
        for (person in listOf(ada, bob)) {
            val (opened, plain) = person.open(sent)
            assertArrayEquals(text, plain)
            assertTrue(opened.encrypted)
            assertEquals(ada.key.fingerprint, (opened.signature as Signature.Good).key.fingerprint)
        }
    }

    @Test fun lockedKeySaysWhich() {
        bob.knows(ada)
        val sent = bob.pgp.encrypt(text, listOf(bob.ring.recipient("ada@example.org")!!))
        ada.locked = true
        assertEquals(ada.key.fingerprint, assertThrows(LockedException::class.java) { ada.open(sent) }.key.fingerprint)
        assertThrows(LockedException::class.java) { ada.pgp.sign(text.inputStream(), ada.key) }
    }

    @Test fun notForMe() {
        assertThrows(NotForMeException::class.java) { bob.open(ada.pgp.encrypt(text, listOf(ada.key))) }
    }

    @Test fun changedMessageFails() {
        val sent = ByteArrayOutputStream().also { ada.pgp.encrypt(text.inputStream(), it, listOf(ada.key), armor = false) }.toByteArray()
        sent[sent.size - 30] = (sent[sent.size - 30] + 1).toByte()
        assertThrows(Exception::class.java) { ada.open(sent) }
    }

    @Test fun signatureNextToTheText() {
        bob.knows(ada)
        val (signature, hash) = ada.pgp.sign(text.inputStream(), ada.key)
        assertEquals("pgp-sha512", hash)
        val opened = bob.open(text, signature).first
        assertEquals(ada.key.fingerprint, (opened.signature as Signature.Good).key.fingerprint)
        assertFalse(opened.encrypted)
        assertEquals(Signature.Bad, bob.open(text + 1, signature).first.signature)
        assertTrue(Person("Cyd").open(text, signature).first.signature is Signature.Unknown)
    }

    @Test fun signedText() {
        bob.knows(ada)
        val out = ByteArrayOutputStream()
        ada.pgp.signText("Hi\n- dash\n".toByteArray().inputStream(), out, ada.key)
        val (opened, plain) = bob.open(out.toByteArray())
        assertTrue(opened.signature is Signature.Good)
        assertEquals("Hi\n- dash", plain.decodeToString().replace("\r", "").trimEnd())
    }

    @Test fun keysSurviveARestart() {
        ada.knows(bob)
        ada.ring.confirm(ada.ring.recipient("bob@example.org")!!, true)
        val again = Keyring(File(folder.root, "Ada"))
        assertEquals(listOf(true to true, false to true), again.load().map { it.mine to it.confirmed })
        assertTrue(again.canSign(again.find(ada.key.fingerprint)!!))
        assertFalse(File(folder.root, "Ada").listFiles()!!.any { it.name.endsWith(".new") })
        again.delete(again.find(bob.key.fingerprint)!!)
        assertEquals(1, Keyring(File(folder.root, "Ada")).load().size)
    }

    @Test fun secretKeyNeedsItsPassphrase() {
        val secret = ada.ring.parse(ada.pgp.backup(ada.key)).single() as org.bouncycastle.openpgp.api.OpenPGPKey
        assertThrows(IllegalArgumentException::class.java) { bob.ring.addSecret(secret, "wrong".toCharArray()) }
        assertNull(bob.ring.find(ada.key.fingerprint))
        assertTrue(bob.ring.addSecret(secret, pass).mine)
    }

    /** A key from a mail serves only the address it came from, whatever names it carries. */
    @Test fun keysFromMail() {
        val now = Date()
        val data = bob.pgp.export(bob.key, armor = false)
        ada.ring.heard("mallory@example.org", data, now, mutual = true)
        assertNull(ada.ring.recipient("bob@example.org"))
        assertNotNull(ada.ring.recipient("mallory@example.org"))
        val cyd = Person("Cyd")
        ada.ring.heard("mallory@example.org", cyd.pgp.export(cyd.key, armor = false), Date(now.time - 1000), mutual = false)
        ada.ring.heard("mallory@example.org", cyd.pgp.export(cyd.key, armor = false), Date(now.time + 1000), mutual = false, gossip = true)
        assertEquals(bob.key.fingerprint, ada.ring.recipient("mallory@example.org")!!.fingerprint)
        ada.ring.heard("mallory@example.org", cyd.pgp.export(cyd.key, armor = false), Date(now.time + 1000), mutual = false)
        assertEquals(cyd.key.fingerprint, ada.ring.recipient("mallory@example.org")!!.fingerprint)
        // Added by hand afterwards, it counts for the names it carries
        ada.knows(bob)
        ada.ring.confirm(ada.ring.find(bob.key.fingerprint)!!, true)
        assertEquals(bob.key.fingerprint, ada.ring.recipient("bob@example.org")!!.fingerprint)
    }

    @Test fun smallKeyForAMailHeader() {
        val two = org.pgpainless.PGPainless.getInstance().run { modify(ada.ring.secret(ada.key)).addUserId("Ada <ada@work.example>",
            org.pgpainless.key.protection.SecretKeyRingProtector.unlockAnyKeyWith(org.pgpainless.util.Passphrase(pass.copyOf()))).done() }
        val key = bob.ring.addSecret(two, pass)
        assertEquals(2, key.userIds.size)
        val small = Keyring(folder.newFolder()).run { add(parse(bob.pgp.export(key, armor = false, address = "ada@work.example"))).single() }
        assertEquals(listOf("ada@work.example"), small.addresses)
        assertTrue(bob.ring.canEncrypt(small))
    }

    /** A key that ran out here and was renewed on the computer works again with only its new public part. */
    @Test fun renewedElsewhere() {
        assertNull(ada.key.expires)
        val api = org.pgpainless.PGPainless.getInstance()
        val open = org.pgpainless.key.protection.SecretKeyRingProtector.unlockAnyKeyWith(org.pgpainless.util.Passphrase(pass.copyOf()))
        val old = api.modify(ada.ring.secret(ada.key)).setExpirationDate(Date(System.currentTimeMillis() + 2000), open).done()
        val here = ada.ring.addSecret(old, pass)
        Thread.sleep(3000)
        assertEquals(Key.State.Expired, here.state)
        assertFalse(ada.ring.canSign(here))
        val renewed = api.modify(old).setExpirationDate(Date(System.currentTimeMillis() + 500_000_000), open).done()
        val again = ada.ring.add(listOf(renewed.toCertificate())).single()
        assertTrue(again.mine && ada.ring.canSign(again))
        ada.pgp.sign(text.inputStream(), again)
    }

    @Test fun whereKeysAreLookedFor() {
        assertEquals(
            listOf("https://openpgpkey.example.org/.well-known/openpgpkey/example.org/hu/iy9q119eutrkn8s1mk4r39qejnbu3n5q?l=Joe.Doe",
                "https://example.org/.well-known/openpgpkey/hu/iy9q119eutrkn8s1mk4r39qejnbu3n5q?l=Joe.Doe"),
            KeySearch.directory("Joe.Doe@Example.ORG"))
        assertTrue(KeySearch.directory("a@evil/path").isEmpty())
    }

    @Test fun addresses() {
        assertEquals("ada@example.org", address("Ada (work) <ada@example.org>"))
        assertEquals("ada@example.org", address("ada@example.org"))
        assertNull(address("Ada"))
        assertNull(address("evil@example.org <Ada>"))
    }

    /** With GnuPG, in a home of its own: its keys, its messages, and ours in it. */
    @Test fun gnuPg() {
        assumeTrue(File("/usr/bin/gpg").exists())
        val home = folder.newFolder("gnupg").apply { setReadable(false, false); setReadable(true); setExecutable(false, false); setExecutable(true) }
        fun gpg(vararg args: String, input: ByteArray = ByteArray(0)): ByteArray {
            val process = ProcessBuilder("gpg", "--homedir", home.path, "--batch", "--yes", "--trust-model", "always", "--pinentry-mode", "loopback", "--passphrase", String(pass), *args)
                .redirectError(File(folder.root, "gpg.log")).start()
            process.outputStream.use { it.write(input) }
            val out = process.inputStream.readBytes()
            check(process.waitFor() == 0) { File(folder.root, "gpg.log").readText() }
            return out
        }
        try {
            for (type in listOf("future-default", "rsa3072")) {
                val name = "$type@example.org"
                gpg("--quick-generate-key", "Gnu <$name>", type, "default", "2y")
                if (type == "rsa3072") {
                    val fingerprint = gpg("--with-colons", "--list-keys", name).decodeToString().lines().first { it.startsWith("fpr") }.split(':')[9]
                    gpg("--quick-add-key", fingerprint, "rsa3072", "encr")
                }
                val me = Person("My-$type")
                val secret = me.ring.parse(gpg("--armor", "--export-secret-keys", name)).single() as org.bouncycastle.openpgp.api.OpenPGPKey
                val key = me.ring.addSecret(secret, pass)
                assertNotNull(key.expires)
                assertTrue(me.ring.canSign(key))
                gpg("--import", input = me.pgp.export(me.key))
                // From GnuPG, signed, to a key it made and to one made here
                for (to in listOf(name, "my-$type@example.org")) {
                    val (opened, plain) = me.open(gpg("--armor", "--sign", "--local-user", name, "--encrypt", "-r", to, input = text))
                    assertArrayEquals(text, plain)
                    assertEquals(key.fingerprint, (opened.signature as Signature.Good).key.fingerprint)
                }
                // To GnuPG
                assertArrayEquals(text, gpg("--decrypt", input = me.pgp.encrypt(text, listOf(key), me.key)))
                assertTrue(File(folder.root, "gpg.log").readText().contains("Good signature"))
                val file = File(folder.root, "text").apply { writeBytes(text) }
                val signature = File(folder.root, "text.asc").apply { writeBytes(me.pgp.sign(text.inputStream(), key).first) }
                gpg("--verify", signature.path, file.path)
            }
        } finally {
            ProcessBuilder("gpgconf", "--homedir", home.path, "--kill", "all").start().waitFor()
        }
    }
}
