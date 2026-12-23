// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.openpgp

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Passphrases, kept by a key in the phone's security chip that only works for [MINUTES] after the phone was unlocked with the
 * fingerprint or the PIN. Without a screen lock there is no such key, and they are only remembered for as long in memory.
 */
class Passphrases(private val context: Context, private val folder: File) {
    private class Kept(val passphrase: CharArray, val until: Long)
    private val memory = HashMap<String, Kept>()

    enum class State {
        /** Ready to use. */
        Open,
        /** Kept, but the phone has to be unlocked once more. */
        Locked,
        /** Not known. */
        Missing,
    }

    fun state(key: Key): State = when {
        get(key) != null -> State.Open
        file(key).exists() -> State.Locked
        else -> State.Missing
    }

    /** The passphrase of [key], or null when it is not known or not to be used now. */
    @Synchronized
    fun get(key: Key): CharArray? {
        memory[key.fingerprint]?.let { if (it.until > SystemClock.elapsedRealtime()) return it.passphrase else forgetMemory(key) }
        val file = file(key)
        if (!file.exists()) return null
        return try {
            val private = store().getKey(ALIAS, null) as? PrivateKey ?: return null.also { file.delete() }
            val bytes = cipher().run {
                init(Cipher.DECRYPT_MODE, private, PADDING)
                doFinal(file.readBytes())
            }
            bytes.decodeToString().toCharArray().also { bytes.fill(0) }
        } catch (_: UserNotAuthenticatedException) {
            null
        } catch (_: GeneralSecurityException) {
            // The screen lock was removed or a fingerprint added: this key never works again
            file.delete()
            null
        }
    }

    @Synchronized
    fun keep(key: Key, passphrase: CharArray) {
        memory[key.fingerprint] = Kept(passphrase.copyOf(), SystemClock.elapsedRealtime() + MINUTES * 60_000L)
        val bytes = String(passphrase).toByteArray()
        try {
            if (!context.getSystemService(KeyguardManager::class.java).isDeviceSecure || bytes.size > LONGEST) return
            val public = (store().getCertificate(ALIAS) ?: make()).publicKey
            folder.mkdirs()
            // The public half works at any time, so nothing asks for a fingerprint here
            file(key).writeBytes(cipher().run {
                init(Cipher.ENCRYPT_MODE, java.security.KeyFactory.getInstance("RSA").generatePublic(java.security.spec.X509EncodedKeySpec(public.encoded)), PADDING)
                doFinal(bytes)
            })
        } catch (_: GeneralSecurityException) {
        } finally {
            bytes.fill(0)
        }
    }

    @Synchronized
    fun forget(key: Key) {
        forgetMemory(key)
        file(key).delete()
    }

    private fun forgetMemory(key: Key) { memory.remove(key.fingerprint)?.passphrase?.fill(' ') }
    private fun file(key: Key) = File(folder, key.fingerprint + ".pass")
    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }
    private fun cipher() = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")

    private fun make() = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, STORE).run {
        initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_DECRYPT).apply {
            setKeySize(BITS)
            setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
            setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            setUserAuthenticationRequired(true)
            if (Build.VERSION.SDK_INT >= 30) setUserAuthenticationParameters(MINUTES * 60, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") setUserAuthenticationValidityDurationSeconds(MINUTES * 60)
        }.build())
        generateKeyPair()
        store().getCertificate(ALIAS)
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "escale.openpgp"
        const val MINUTES = 10
        const val BITS = 3072
        const val LONGEST = BITS / 8 - 66
        val PADDING = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
    }
}
