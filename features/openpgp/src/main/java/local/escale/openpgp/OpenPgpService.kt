// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.openpgp

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import de.mm20.launcher2.i18n.R
import org.koin.android.ext.android.inject
import org.openintents.openpgp.AutocryptPeerUpdate
import org.openintents.openpgp.IOpenPgpService2
import org.openintents.openpgp.OpenPgpDecryptionResult
import org.openintents.openpgp.OpenPgpError
import org.openintents.openpgp.OpenPgpMetadata
import org.openintents.openpgp.OpenPgpSignatureResult
import org.openintents.openpgp.OpenPgpSignatureResult.SenderStatusResult
import java.io.InputStream
import java.io.OutputStream
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** What the prompt has to ask before a request can go on. */
enum class Ask { Allow, Unlock, SignKey, FindAddress, FindId }

/** Lets mail apps and others sign, encrypt and decrypt with the keys in Escale: the API of OpenKeychain, as K-9 Mail uses it. */
class OpenPgpService : Service() {
    private val openPgp: OpenPgp by inject()
    private val keyring get() = openPgp.keyring
    private val pipes = ConcurrentHashMap<Pair<Int, Int>, ParcelFileDescriptor>()

    override fun onBind(intent: Intent): IBinder = binder

    private val binder = object : IOpenPgpService2.Stub() {
        override fun createOutputPipe(pipeId: Int): ParcelFileDescriptor {
            val (read, write) = ParcelFileDescriptor.createPipe()
            pipes.put(Binder.getCallingUid() to pipeId, write)?.close()
            return read
        }

        override fun execute(data: Intent, input: ParcelFileDescriptor?, pipeId: Int): Intent {
            val uid = Binder.getCallingUid()
            // Closed whatever happens: the app waits for the end of what it reads
            val output = pipes.remove(uid to pipeId)?.let(ParcelFileDescriptor::AutoCloseOutputStream)
            val source = input?.let(ParcelFileDescriptor::AutoCloseInputStream)
            data.setExtrasClassLoader(classLoader)
            val app = packageManager.getPackagesForUid(uid).orEmpty()
            return try {
                if (app.none(openPgp.apps::isAllowed)) ask(Ask.Allow, data, app.firstOrNull() ?: return error("Unknown app"))
                else answer(data, source, output)
            } catch (e: LockedException) {
                ask(Ask.Unlock, data, e.key.fingerprint)
            } catch (e: NotForMeException) {
                error(getString(R.string.openpgp_not_for_me))
            } catch (e: Exception) {
                Log.w("OpenPgpService", "${data.action} failed", e)
                error(e.message ?: e.javaClass.simpleName)
            } finally {
                runCatching { source?.close() }
                runCatching { output?.close() }
            }
        }
    }

    private fun answer(data: Intent, input: InputStream?, output: OutputStream?): Intent = when (data.action) {
        Api.CHECK_PERMISSION -> success()
        Api.SIGN, Api.CLEARTEXT_SIGN -> {
            openPgp.pgp.signText(input!!, output!!, signer(data))
            success()
        }
        Api.DETACHED_SIGN -> {
            val (signature, hash) = openPgp.pgp.sign(input!!, signer(data), data.getBooleanExtra(Api.EXTRA_ASCII_ARMOR, true))
            success().putExtra(Api.RESULT_SIGNATURE, signature).putExtra(Api.RESULT_MICALG, hash)
        }
        Api.ENCRYPT, Api.SIGN_AND_ENCRYPT -> encrypt(data, input!!, output!!)
        Api.DECRYPT_VERIFY -> open(data, input!!, output)
        Api.QUERY_AUTOCRYPT_STATUS -> status(data.addresses())
        Api.GET_SIGN_KEY_ID ->
            if (data.hasExtra(Api.EXTRA_SIGN_KEY_ID)) success().putExtra(Api.EXTRA_SIGN_KEY_ID, data.getLongExtra(Api.EXTRA_SIGN_KEY_ID, 0))
            else ask(Ask.SignKey, data, data.getStringExtra(Api.EXTRA_USER_ID).orEmpty())
        Api.GET_KEY_IDS -> {
            val keys = data.addresses().map { it to keyring.recipient(it) }
            keys.firstOrNull { it.second == null }?.let { ask(Ask.FindAddress, data, it.first) }
                ?: success().putExtra(Api.EXTRA_KEY_IDS, keys.map { it.second!!.id }.toLongArray())
        }
        Api.GET_KEY -> {
            val address = data.getStringExtra(Api.EXTRA_USER_ID)
            val id = data.getLongExtra(Api.EXTRA_KEY_ID, 0)
            val key = if (address != null) keyring.recipient(address(address) ?: address) else keyring.find(id)
            if (key == null) if (address != null) ask(Ask.FindAddress, data, address) else ask(Ask.FindId, data, id.hex())
            else {
                val only = data.getStringExtra(Api.EXTRA_MINIMIZE_USER_ID).takeIf { data.getBooleanExtra(Api.EXTRA_MINIMIZE, false) }
                output?.write(openPgp.pgp.export(key, data.getBooleanExtra(Api.EXTRA_ASCII_ARMOR, false), only))
                success()
            }
        }
        Api.UPDATE_AUTOCRYPT_PEER -> {
            hear(data)
            success()
        }
        else -> error("Escale does not support ${data.action}")
    }

    private fun signer(data: Intent): Key = keyring.find(data.getLongExtra(Api.EXTRA_SIGN_KEY_ID, 0))?.takeIf { it.mine }
        ?: throw IllegalArgumentException(getString(R.string.openpgp_no_sign_key))

    private fun encrypt(data: Intent, input: InputStream, output: OutputStream): Intent {
        val ids = data.getLongArrayExtra(Api.EXTRA_KEY_IDS)?.filter { it != 0L }.orEmpty()
        val keys = ids.map { keyring.find(it) ?: return ask(Ask.FindId, data, it.hex()) }
        val recipients = data.addresses().map {
            keyring.recipient(it) ?: return if (data.getBooleanExtra(Api.EXTRA_OPPORTUNISTIC, false)) error("No key for $it", OpenPgpError.OPPORTUNISTIC_MISSING_KEYS)
            else ask(Ask.FindAddress, data, it)
        }
        openPgp.pgp.encrypt(
            input, output, keys + recipients,
            signer = if (data.action == Api.SIGN_AND_ENCRYPT && data.getLongExtra(Api.EXTRA_SIGN_KEY_ID, 0) != 0L) signer(data) else null,
            armor = data.getBooleanExtra(Api.EXTRA_ASCII_ARMOR, true),
            name = data.getStringExtra(Api.EXTRA_FILENAME),
            compress = data.getBooleanExtra(Api.EXTRA_COMPRESSION, true),
        )
        return success()
    }

    private fun open(data: Intent, input: InputStream, output: OutputStream?): Intent {
        hear(data)
        val opened = openPgp.pgp.open(input, output, data.getByteArrayExtra(Api.EXTRA_SIGNATURE))
        val result = success()
            .putExtra(Api.RESULT_DECRYPTION, OpenPgpDecryptionResult(if (opened.encrypted) OpenPgpDecryptionResult.RESULT_ENCRYPTED else OpenPgpDecryptionResult.RESULT_NOT_ENCRYPTED))
            .putExtra(Api.RESULT_METADATA, OpenPgpMetadata(opened.name, null, opened.changed?.time ?: 0, 0))
        when (val signature = opened.signature) {
            Signature.None -> result.putExtra(Api.RESULT_CHECK, OpenPgpSignatureResult.createWithNoSignature())
            Signature.Bad -> result.putExtra(Api.RESULT_CHECK, OpenPgpSignatureResult.createWithInvalidSignature())
            is Signature.Unknown -> result.putExtra(Api.RESULT_CHECK, OpenPgpSignatureResult.createWithKeyMissing(signature.id))
                .putExtra(Api.RESULT_INTENT, prompt(Ask.FindId, data, signature.id.hex()))
            is Signature.Good -> {
                val key = signature.key
                result.putExtra(Api.RESULT_CHECK, OpenPgpSignatureResult.createWithValidSignature(
                    if (key.confirmed) OpenPgpSignatureResult.RESULT_VALID_KEY_CONFIRMED else OpenPgpSignatureResult.RESULT_VALID_KEY_UNCONFIRMED,
                    key.name, key.id, ArrayList(key.userIds), ArrayList(if (key.confirmed) key.userIds else emptyList()),
                    sender(key, data.getStringExtra(Api.EXTRA_SENDER)),
                )).putExtra(Api.RESULT_INTENT, showKey(key))
            }
        }
        return result
    }

    /** Whether a mail from [address] may well be signed with [key]. The names on a key that only came by mail do not count. */
    private fun sender(key: Key, address: String?): SenderStatusResult = when {
        address == null -> SenderStatusResult.UNKNOWN
        !key.fromMail && key.addresses.any { it.equals(address, true) } ->
            if (key.confirmed) SenderStatusResult.USER_ID_CONFIRMED else SenderStatusResult.USER_ID_UNCONFIRMED
        keyring.peer(address)?.let { !it.gossip && it.fingerprint == key.fingerprint } == true -> SenderStatusResult.USER_ID_UNCONFIRMED
        else -> SenderStatusResult.USER_ID_MISSING
    }

    /** Whether mail to all of [addresses] can be encrypted, and whether all of them asked for it. */
    private fun status(addresses: List<String>): Intent {
        val keys = addresses.map { it to keyring.recipient(it) }
        val each = keys.map { (address, key) ->
            val peer = keyring.peer(address)?.takeIf { it.fingerprint == key?.fingerprint }
            when {
                key == null -> 0 // unavailable
                key.fromMail && peer?.gossip != false -> 1 // discouraged: only hearsay
                peer?.mutual == true -> 3
                else -> 2 // available
            }
        }
        return success().putExtra(Api.RESULT_AUTOCRYPT, each.minOrNull() ?: 0)
            .putExtra(Api.RESULT_KEYS_CONFIRMED, keys.isNotEmpty() && keys.all { it.second?.confirmed == true })
    }

    private fun hear(data: Intent) {
        fun hear(address: String, update: AutocryptPeerUpdate, gossip: Boolean) {
            if (!update.hasKeyData()) return
            runCatching {
                keyring.heard(address, update.keyData, update.effectiveDate ?: Date(), update.preferEncrypt == AutocryptPeerUpdate.PreferEncrypt.MUTUAL, gossip)
            }.onFailure { Log.w("OpenPgpService", "Unusable key in a mail", it) }
        }
        val address = data.getStringExtra(Api.EXTRA_PEER_ID)
        val update = IntentCompat.getParcelableExtra(data, Api.EXTRA_PEER_UPDATE, AutocryptPeerUpdate::class.java)
        if (address != null && update != null) hear(address, update, false)
        val gossip: Bundle = data.getBundleExtra(Api.EXTRA_PEER_GOSSIP) ?: return
        gossip.classLoader = classLoader
        for (name in gossip.keySet()) BundleCompat.getParcelable(gossip, name, AutocryptPeerUpdate::class.java)?.let { hear(name, it, true) }
    }

    private fun Intent.addresses() = getStringArrayExtra(Api.EXTRA_USER_IDS).orEmpty().map { address(it) ?: it }
    private fun Long.hex() = "%016X".format(this)
    private fun success() = Intent().putExtra(Api.RESULT_CODE, Api.SUCCESS)
    private fun error(message: String, id: Int = OpenPgpError.GENERIC_ERROR) =
        Intent().putExtra(Api.RESULT_CODE, Api.ERROR).putExtra(Api.RESULT_ERROR, OpenPgpError(id, message))

    private fun ask(ask: Ask, data: Intent, about: String) = Intent().putExtra(Api.RESULT_CODE, Api.ASK_USER).putExtra(Api.RESULT_INTENT, prompt(ask, data, about))

    /** The app starts this, and sends its request again with what comes back: [data], perhaps with an answer in it. */
    private fun prompt(ask: Ask, data: Intent, about: String): PendingIntent = pending(
        Intent(ACTION_ASK).putExtra(EXTRA_ASK, ask.name).putExtra(EXTRA_ABOUT, about).putExtra(EXTRA_REQUEST, data)
    )

    private fun showKey(key: Key) = pending(Intent(ACTION_KEY).putExtra(EXTRA_ABOUT, key.fingerprint))

    private fun pending(intent: Intent) = PendingIntent.getActivity(
        this, 0, intent.setPackage(packageName).setData(Uri.parse("escale-openpgp:${UUID.randomUUID()}")),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
    )

    companion object {
        const val ACTION_ASK = "local.escale.openpgp.ASK"
        const val ACTION_KEY = "local.escale.openpgp.KEY"
        const val EXTRA_ASK = "ask"
        const val EXTRA_ABOUT = "about"
        const val EXTRA_REQUEST = "request"
        const val EXTRA_SIGN_KEY_ID = Api.EXTRA_SIGN_KEY_ID
    }
}
