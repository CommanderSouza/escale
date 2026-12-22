package local.escale.localsend.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

/** This device's key and self-signed certificate, whose hash is its name to the others. */
class Identity private constructor(private val key: PrivateKey, val certificate: X509Certificate) {
    val fingerprint = fingerprintOf(certificate)

    /**
     * A TLS context that shows this certificate. With [expected], only the device with that
     * fingerprint is spoken to; without, any is, and the caller looks at who it was.
     */
    fun context(expected: String? = null): SSLContext =
        SSLContext.getInstance("TLS").apply { init(arrayOf(Keys()), arrayOf(Pin(expected)), null) }

    private inner class Keys : X509KeyManager {
        override fun chooseClientAlias(types: Array<String>?, issuers: Array<Principal>?, socket: Socket?) = "localsend"
        override fun chooseServerAlias(type: String?, issuers: Array<Principal>?, socket: Socket?) =
            if (type == null || type.contains("RSA")) "localsend" else null

        override fun getClientAliases(type: String?, issuers: Array<Principal>?) = arrayOf("localsend")
        override fun getServerAliases(type: String?, issuers: Array<Principal>?) = arrayOf("localsend")
        override fun getCertificateChain(alias: String?) = arrayOf(certificate)
        override fun getPrivateKey(alias: String?) = key
    }

    /** No authority signs these certificates: the handshake proves the key, the hash says whose it is. */
    private class Pin(private val expected: String?) : X509TrustManager {
        private fun check(chain: Array<X509Certificate>?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("No certificate")
            if (expected != null && !fingerprintOf(leaf).equals(expected, ignoreCase = true))
                throw CertificateException("Another device answered")
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>?, type: String?) = check(chain)
        override fun checkServerTrusted(chain: Array<X509Certificate>?, type: String?) = check(chain)
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }

    private fun save(file: File) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run {
            for (part in listOf(key.encoded, certificate.encoded)) { writeInt(part.size); write(part) }
        }
        val temp = File(file.path + ".tmp")
        temp.writeBytes(bytes.toByteArray())
        if (!temp.renameTo(file)) throw java.io.IOException("Could not save the key")
    }

    companion object {
        /** The identity kept in [file], made on first use. A new one makes this a new device to the others. */
        fun load(file: File): Identity {
            if (file.exists()) runCatching {
                DataInputStream(ByteArrayInputStream(file.readBytes())).run {
                    val (key, certificate) = List(2) { ByteArray(readInt()).also(::readFully) }
                    return Identity(KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(key)), parse(certificate))
                }
            }
            return generate().also { it.save(file) }
        }

        fun generate(): Identity {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            // The smallest X.509 certificate there is, as LocalSend's own: a name nobody reads, no extensions.
            val algorithm = sequence(oid(0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01, 0x01, 0x0b), der(0x05)) // sha256WithRSA
            val name = sequence(der(0x31, sequence(oid(0x55, 0x04, 0x03), der(0x0c, "LocalSend User".toByteArray()))))
            val body = sequence(
                der(0xa0, der(0x02, byteArrayOf(2))), // version 3
                der(0x02, BigInteger(120, SecureRandom()).setBit(120).toByteArray()),
                algorithm,
                name,
                sequence(der(0x17, "750101000000Z".toByteArray()), der(0x18, "40960101000000Z".toByteArray())),
                name,
                pair.public.encoded,
            )
            val signature = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(body); sign() }
            return Identity(pair.private, parse(sequence(body, algorithm, der(0x03, byteArrayOf(0) + signature))))
        }

        fun fingerprintOf(certificate: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02X".format(it) }

        private fun parse(der: ByteArray) =
            CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate

        private fun der(tag: Int, content: ByteArray = ByteArray(0)): ByteArray {
            val length = when {
                content.size < 0x80 -> byteArrayOf(content.size.toByte())
                content.size < 0x100 -> byteArrayOf(0x81.toByte(), content.size.toByte())
                else -> byteArrayOf(0x82.toByte(), (content.size shr 8).toByte(), content.size.toByte())
            }
            return byteArrayOf(tag.toByte()) + length + content
        }

        private fun sequence(vararg parts: ByteArray) = der(0x30, parts.fold(ByteArray(0), ByteArray::plus))
        private fun oid(vararg bytes: Int) = der(0x06, ByteArray(bytes.size) { bytes[it].toByte() })
    }
}
