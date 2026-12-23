// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.openpgp

import org.bouncycastle.bcpg.KeyIdentifier
import org.bouncycastle.openpgp.PGPPublicKey
import org.bouncycastle.openpgp.PGPPublicKeyRing
import org.bouncycastle.openpgp.api.OpenPGPKey
import org.pgpainless.PGPainless
import org.pgpainless.algorithm.CompressionAlgorithm
import org.pgpainless.algorithm.DocumentSignatureType
import org.pgpainless.algorithm.HashAlgorithm
import org.pgpainless.decryption_verification.ConsumerOptions
import org.pgpainless.decryption_verification.MissingKeyPassphraseStrategy
import org.pgpainless.encryption_signing.EncryptionOptions
import org.pgpainless.encryption_signing.ProducerOptions
import org.pgpainless.encryption_signing.SigningOptions
import org.pgpainless.exception.MissingDecryptionMethodException
import org.pgpainless.exception.MissingPassphraseException
import org.pgpainless.key.protection.SecretKeyRingProtector
import org.pgpainless.util.Passphrase
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Date

/** [key] needs its passphrase first. */
class LockedException(val key: Key) : Exception("${key.name} is locked")

/** None of the user's keys can read the message. */
class NotForMeException(cause: Throwable) : Exception(cause)

sealed interface Signature {
    data object None : Signature
    /** Signed with a key that is not here. */
    data class Unknown(val id: Long) : Signature
    /** The text or the signature was changed, or the key was not valid. */
    data object Bad : Signature
    data class Good(val key: Key) : Signature
}

class Opened(val encrypted: Boolean, val signature: Signature, val name: String?, val changed: Date?)

/** Signs, encrypts and opens messages with the keys of a [Keyring]. [passphrases] has those of the keys that are unlocked. */
class Pgp(private val keyring: Keyring, private val passphrases: (Key) -> CharArray?) {
    private val pgp: PGPainless get() = PGPainless.getInstance()

    fun encrypt(input: InputStream, output: OutputStream, to: Collection<Key>, signer: Key? = null, armor: Boolean = true, name: String? = null, compress: Boolean = true) {
        require(to.isNotEmpty()) { "No recipients" }
        val recipients = EncryptionOptions.encryptCommunications(pgp)
        to.distinctBy { it.fingerprint }.forEach { recipients.addRecipient(it.certificate) }
        val options = if (signer == null) ProducerOptions.encrypt(recipients) else {
            val (secret, protector) = open(signer)
            ProducerOptions.signAndEncrypt(recipients, SigningOptions.get(pgp).addInlineSignature(protector, secret, DocumentSignatureType.BINARY_DOCUMENT))
        }
        options.setAsciiArmor(armor).setHideArmorHeaders(true)
        if (!compress) options.overrideCompressionAlgorithm(CompressionAlgorithm.UNCOMPRESSED)
        if (name != null) options.setFileName(name)
        pgp.generateMessage().onOutputStream(output).withOptions(options).use { input.copyTo(it) }
    }

    /** The signature of [input] by itself, and the name of its hash as mail wants it. */
    fun sign(input: InputStream, signer: Key, armor: Boolean = true): Pair<ByteArray, String> {
        val (secret, protector) = open(signer)
        val stream = pgp.generateMessage().discardOutput()
            .withOptions(ProducerOptions.sign(SigningOptions.get(pgp).addDetachedSignature(protector, secret, DocumentSignatureType.BINARY_DOCUMENT)))
        stream.use { input.copyTo(it) }
        val signature = stream.result.detachedDocumentSignatures.signatures.single()
        val bytes = if (armor) pgp.toAsciiArmor(signature.signature).toByteArray() else signature.signature.encoded
        return bytes to "pgp-" + HashAlgorithm.requireFromId(signature.signature.hashAlgorithm).algorithmName.lowercase().replace("-", "")
    }

    /** Text that stays readable, with its signature below. */
    fun signText(input: InputStream, output: OutputStream, signer: Key) {
        val (secret, protector) = open(signer)
        val signing = SigningOptions.get(pgp).addDetachedSignature(protector, secret, DocumentSignatureType.CANONICAL_TEXT_DOCUMENT)
        pgp.generateMessage().onOutputStream(output).withOptions(ProducerOptions.sign(signing).setCleartextSigned().setHideArmorHeaders(true)).use { input.copyTo(it) }
    }

    /** Decrypts and checks [input], or checks it against the [signature] that came next to it. What reaches [output] is only to be trusted once this returns. */
    fun open(input: InputStream, output: OutputStream?, signature: ByteArray? = null): Opened {
        val options = ConsumerOptions.get(pgp).setMissingKeyPassphraseStrategy(MissingKeyPassphraseStrategy.THROW_EXCEPTION)
        options.setMissingCertificateCallback { id -> keyring.find(id)?.certificate }
        if (signature != null) options.forceNonOpenPgpData().addVerificationOfDetachedSignatures(signature.inputStream())
        for (key in keyring.load()) if (key.mine) options.addDecryptionKey(keyring.secret(key), protector(key))
        val sink = output ?: object : OutputStream() {
            override fun write(b: Int) {}
            override fun write(b: ByteArray, off: Int, len: Int) {}
        }
        val result = try {
            val stream = pgp.processMessage().onInputStream(input).withOptions(options)
            stream.use { it.copyTo(sink) }
            stream.metadata
        } catch (e: MissingPassphraseException) {
            throw LockedException(e.keyIds.firstNotNullOf { keyring.find(it.keyIdentifier) })
        } catch (e: MissingDecryptionMethodException) {
            throw NotForMeException(e)
        }
        val good = result.verifiedSignatures.firstNotNullOfOrNull { keyring.find(it.signingKey.keyIdentifier) }
        val bad = result.rejectedSignatures.firstOrNull()
        return Opened(result.isEncrypted, when {
            good != null -> Signature.Good(good)
            bad == null -> Signature.None
            else -> {
                val id = bad.signature.keyIdentifiers.firstOrNull() ?: KeyIdentifier(0)
                if (keyring.find(id) == null) Signature.Unknown(id.keyId) else Signature.Bad
            }
        }, result.filename?.ifEmpty { null }, result.modificationDate)
    }

    /** The public part of [key], for others. For a mail header it can be made small: only the names with [address], and no signatures of others. */
    fun export(key: Key, armor: Boolean = true, address: String? = null): ByteArray {
        var certificate = key.certificate
        if (address != null) {
            val ring = certificate.pgpPublicKeyRing
            var primary = ring.publicKey
            val kept = key.userIds.filter { address(it).equals(address, true) }.ifEmpty { key.userIds }
            for (name in key.userIds) {
                if (name !in kept) primary = PGPPublicKey.removeCertification(primary, name) ?: primary
                else for (signature in primary.getSignaturesForID(name).asSequence().toList())
                    if (!signature.hasKeyIdentifier(primary.keyIdentifier))
                        primary = PGPPublicKey.removeCertification(primary, name, signature) ?: primary
            }
            certificate = pgp.toCertificate(PGPPublicKeyRing.insertPublicKey(ring, primary))
        }
        return if (armor) pgp.toAsciiArmor(certificate).toByteArray() else certificate.encoded
    }

    /** The key with its secret part, still under its passphrase. */
    fun backup(key: Key): ByteArray = pgp.toAsciiArmor(keyring.secret(key)).toByteArray()

    private fun open(key: Key): Pair<OpenPGPKey, SecretKeyRingProtector> {
        if (passphrases(key) == null) throw LockedException(key)
        return keyring.secret(key) to protector(key)
    }

    private fun protector(key: Key): SecretKeyRingProtector {
        val passphrase = passphrases(key) ?: return SecretKeyRingProtector.fromPassphraseMap(emptyMap())
        return SecretKeyRingProtector.unlockEachKeyWith(Passphrase(passphrase.copyOf()), keyring.secret(key))
    }
}

internal fun Pgp.encrypt(text: ByteArray, to: Collection<Key>, signer: Key? = null) =
    ByteArrayOutputStream().also { encrypt(text.inputStream(), it, to, signer) }.toByteArray()
