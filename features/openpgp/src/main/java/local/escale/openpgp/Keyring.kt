// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.openpgp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bouncycastle.bcpg.KeyIdentifier
import org.bouncycastle.openpgp.PGPSecretKeyRing
import org.bouncycastle.openpgp.api.OpenPGPCertificate
import org.bouncycastle.openpgp.api.OpenPGPKey
import org.pgpainless.PGPainless
import org.pgpainless.algorithm.EncryptionPurpose
import org.pgpainless.key.info.KeyRingInfo
import org.pgpainless.key.protection.SecretKeyRingProtector
import org.pgpainless.util.Passphrase
import java.io.File
import java.util.Date

/** A key of the user's ([mine]) or of someone else. */
class Key internal constructor(
    val certificate: OpenPGPCertificate,
    val mine: Boolean,
    /** The user checked that it belongs to who it says. Their own keys always count as checked. */
    val confirmed: Boolean,
    /** Came along with a mail (Autocrypt), so its names prove nothing: it is only used for the address that sent it. */
    val fromMail: Boolean,
    private val revoked: Boolean,
    val expires: Date?,
) {
    enum class State { Valid, Expired, Revoked }

    val state: State get() = if (revoked) State.Revoked else if (expires?.before(Date()) == true) State.Expired else State.Valid
    val fingerprint: String = certificate.fingerprint.toHex()
    val id: Long get() = certificate.keyIdentifier.keyId
    val created: Date get() = certificate.primaryKey.creationTime
    val userIds: List<String> = certificate.allUserIds.map { it.userId }
    val addresses: List<String> = userIds.mapNotNull(::address)
    val name: String get() = certificate.primaryUserId?.userId ?: userIds.firstOrNull() ?: fingerprint.takeLast(16)
}

/** What a mail said about its sender's key, as in Autocrypt. */
@Serializable
internal data class Peer(val fingerprint: String, val time: Long, val mutual: Boolean = false, val gossip: Boolean = false)

@Serializable
internal data class Notes(val confirmed: Set<String> = emptySet(), val fromMail: Set<String> = emptySet(), val peers: Map<String, Peer> = emptyMap())

/** The keys, one file each in [folder]. Secret keys are only ever written with their passphrase on them. */
class Keyring(private val folder: File) {
    private val pgp: PGPainless get() = PGPainless.getInstance()
    private val notesFile = File(folder, "notes.json")
    private var notes = Notes()
    private val state = MutableStateFlow<List<Key>>(emptyList())
    private var loaded = false

    val keys: StateFlow<List<Key>> = state.asStateFlow()

    /** Reads the files, the first time only. Slow with many keys, so not for the main thread. */
    @Synchronized
    fun load(): List<Key> {
        if (!loaded) {
            folder.mkdirs()
            if (notesFile.exists()) notes = Json.decodeFromString(notesFile.readText())
            state.value = folder.listFiles { file -> file.name.endsWith(PUBLIC) }.orEmpty().mapNotNull { file ->
                runCatching { pgp.readKey().parseCertificate(file.readBytes()) }.getOrNull()?.let(::describe)
            }.sorted()
            loaded = true
        }
        return state.value
    }

    fun find(fingerprint: String) = load().firstOrNull { it.fingerprint == fingerprint }

    /** The key [id] belongs to: its own or that of one of its parts. */
    fun find(id: Long) = find(KeyIdentifier(id))
    fun find(id: KeyIdentifier) = load().firstOrNull { it.certificate.getKey(id) != null }

    /** The secret key, with what the public one has learnt since, such as a later expiry date. */
    fun secret(key: Key): OpenPGPKey {
        val kept = pgp.readKey().parseKey(File(folder, key.fingerprint + SECRET).readBytes())
        return pgp.toKey(PGPSecretKeyRing.replacePublicKeys(kept.pgpSecretKeyRing, key.certificate.pgpPublicKeyRing))
    }

    /** The best key to encrypt to [address] with: one the user added, else one that came by mail from there. */
    fun recipient(address: String): Key? = candidates(address).firstOrNull() ?: peer(address)?.let { find(it.fingerprint) }?.takeIf(::canEncrypt)

    /** Every key the user added that names [address], the best first. */
    fun candidates(address: String): List<Key> = load()
        .filter { key -> !key.fromMail && key.addresses.any { it.equals(address, true) } && canEncrypt(key) }
        .sortedWith(compareByDescending<Key> { it.confirmed }.thenByDescending { it.created })

    internal fun peer(address: String): Peer? = synchronized(this) { load(); notes.peers[address.lowercase()] }

    fun canEncrypt(key: Key) = key.state == Key.State.Valid && info(key.certificate).isUsableForEncryption(EncryptionPurpose.COMMUNICATIONS)

    fun canSign(key: Key) = key.mine && key.state == Key.State.Valid && runCatching {
        val secret = secret(key)
        info(secret).signingSubkeys.any { usable(secret, it.keyIdentifier) }
    }.getOrDefault(false)

    /** Adds keys of others, or news about keys that are here already. */
    @Synchronized
    fun add(certificates: List<OpenPGPCertificate>): List<Key> = certificates.map { store(publicPart(it), false) }.also { publish() }

    /** Adds a key of the user's. [passphrase] must open it, and [protect] replaces it when the key has none of its own. */
    @Synchronized
    fun addSecret(key: OpenPGPKey, passphrase: CharArray, protect: Boolean = false): Key {
        val kept = if (protect) pgp.modify(key).changePassphraseFromOldPassphrase(Passphrase.emptyPassphrase())
            .withSecureDefaultSettings().toNewPassphrase(Passphrase(passphrase.copyOf())).done() else key
        require(opens(kept, passphrase)) { "wrong passphrase" }
        write(kept.fingerprint.toHex() + SECRET, kept.encoded)
        val added = store(publicPart(kept), true)
        publish()
        return added
    }

    fun create(name: String, address: String, passphrase: CharArray): Key {
        val userId = if (name.isBlank()) "<$address>" else "${name.trim()} <$address>"
        val key = pgp.generateKey().modernKeyRing(userId, Passphrase(passphrase.copyOf()))
        // Escale cannot renew a key, so one made here does not expire
        return addSecret(pgp.modify(key).setExpirationDate(null, SecretKeyRingProtector.unlockAnyKeyWith(Passphrase(passphrase.copyOf()))).done(), passphrase)
    }

    @Synchronized
    fun confirm(key: Key, confirmed: Boolean) {
        change(notes.copy(confirmed = if (confirmed) notes.confirmed + key.fingerprint else notes.confirmed - key.fingerprint, fromMail = notes.fromMail - key.fingerprint))
    }

    @Synchronized
    fun delete(key: Key) {
        File(folder, key.fingerprint + SECRET).delete()
        File(folder, key.fingerprint + PUBLIC).delete()
        change(Notes(notes.confirmed - key.fingerprint, notes.fromMail - key.fingerprint, notes.peers.filterValues { it.fingerprint != key.fingerprint }))
    }

    /** News from a mail about the key of [address]. Older news, and hearsay ([gossip]) about a known sender, change nothing. */
    @Synchronized
    fun heard(address: String, keyData: ByteArray, time: Date, mutual: Boolean, gossip: Boolean = false) {
        load()
        val from = address.lowercase()
        val known = notes.peers[from]
        if (known != null && (gossip && !known.gossip || known.time >= time.time && known.gossip == gossip)) return
        if (time.time > System.currentTimeMillis() + DAY) return
        val certificate = publicPart(pgp.readKey().parseCertificate(keyData))
        val fingerprint = certificate.fingerprint.toHex()
        val new = find(fingerprint) == null
        store(certificate, false)
        change(notes.copy(
            fromMail = if (new) notes.fromMail + fingerprint else notes.fromMail,
            peers = notes.peers + (from to Peer(fingerprint, time.time, mutual, gossip)),
        ))
    }

    fun parse(bytes: ByteArray): List<OpenPGPCertificate> = pgp.readKey().parseKeysOrCertificates(bytes)

    /** Whether [passphrase] opens every part of [key] that is here. Parts kept elsewhere, as on a smartcard, do not count. */
    fun opens(key: OpenPGPKey, passphrase: CharArray): Boolean = runCatching {
        key.secretKeys.values.filterNot { away(key, it.keyIdentifier) }.also { require(it.isNotEmpty()) }.all { it.unlock(passphrase) != null }
    }.getOrDefault(false)

    /** Whether [key] has parts without a passphrase. */
    fun isOpen(key: OpenPGPKey) = key.secretKeys.values.any { !away(key, it.keyIdentifier) && !it.isLocked }

    private fun away(key: OpenPGPKey, id: KeyIdentifier) = key.pgpSecretKeyRing.getSecretKey(id)?.isPrivateKeyEmpty != false
    internal fun usable(key: OpenPGPKey, id: KeyIdentifier) = !away(key, id)

    private fun store(certificate: OpenPGPCertificate, asked: Boolean): Key {
        val old = find(certificate.fingerprint.toHex())
        val merged = if (old == null) certificate else pgp.mergeCertificate(old.certificate, certificate)
        write(merged.fingerprint.toHex() + PUBLIC, merged.encoded)
        val key = describe(merged)
        state.value = (state.value.filterNot { it.fingerprint == key.fingerprint } + key).sorted()
        if (asked && key.fingerprint in notes.fromMail) change(notes.copy(fromMail = notes.fromMail - key.fingerprint))
        return key
    }

    private fun publicPart(certificate: OpenPGPCertificate) =
        if (certificate is OpenPGPKey) certificate.toCertificate() else certificate

    private fun describe(certificate: OpenPGPCertificate): Key {
        val fingerprint = certificate.fingerprint.toHex()
        val mine = File(folder, fingerprint + SECRET).exists()
        val info = info(certificate)
        val expires = runCatching { info.primaryKeyExpirationDate }.getOrNull()
        return Key(
            certificate, mine, mine || fingerprint in notes.confirmed, !mine && fingerprint in notes.fromMail,
            info.revocationState.isHardRevocation() || info.revocationState.isSoftRevocation(), expires,
        )
    }

    private fun info(certificate: OpenPGPCertificate): KeyRingInfo = pgp.inspect(certificate)

    private fun change(new: Notes) {
        notes = new
        write(notesFile.name, Json.encodeToString(new).toByteArray())
        publish()
    }

    private fun publish() {
        state.value = state.value.filter { File(folder, it.fingerprint + PUBLIC).exists() }.map { describe(it.certificate) }.sorted()
    }

    /** Whole or not at all, so that a full disk or an empty battery never costs a key. */
    private fun write(name: String, bytes: ByteArray) {
        folder.mkdirs()
        val new = File(folder, "$name.new")
        new.outputStream().use { it.write(bytes); it.fd.sync() }
        check(new.renameTo(File(folder, name))) { "Could not write $name" }
    }

    private companion object {
        const val PUBLIC = ".pub"
        const val SECRET = ".sec"
        const val DAY = 86_400_000L
        fun List<Key>.sorted() = sortedWith(compareBy<Key> { !it.mine }.thenBy { it.fromMail }.thenBy { it.name.lowercase() })
    }
}

internal fun ByteArray.toHex() = joinToString("") { "%02X".format(it) }

/** The mail address in a name such as "Ada <ada@example.org>". */
fun address(userId: String): String? =
    (Regex("<([^<>\\s]+@[^<>\\s]+)>\\s*$").find(userId)?.groupValues?.get(1) ?: userId.trim().takeIf { it.matches(Regex("[^<>\\s@]+@[^<>\\s@]+")) })
