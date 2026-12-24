// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import com.nutomic.syncthingandroid.service.Constants
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The certificate, device ID and config in the resources were made by Syncthing 2.2.0 itself; the key is not in there. */
class SyncthingBackupTest {
    private val config = resource("config.xml")
    private val certificate = resource("cert.pem")
    private val id = resource("device-id.txt").decodeToString().trim()
    private val key = "-----BEGIN PRIVATE KEY-----\nnot a key\n-----END PRIVATE KEY-----\n".toByteArray()
    private val files = mapOf("config.xml" to config, "cert.pem" to certificate, "key.pem" to key)

    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()

    private fun export(password: String, files: Map<String, ByteArray> = this.files, preferences: Map<String, Any?> = emptyMap()) =
        ByteArrayOutputStream().also { SyncthingBackup.write(it, password.toCharArray(), files, preferences) }.toByteArray()

    private fun read(bytes: ByteArray, password: String = "secret") = SyncthingBackup.read(ByteArrayInputStream(bytes), password.toCharArray())

    private fun problem(bytes: ByteArray, password: String = "secret") =
        assertFailsWith<BackupException> { read(bytes, password) }.problem

    @Test
    fun theIdentityComesAlong() {
        val setup = read(export("secret"))
        assertEquals(id, setup.deviceId)
        assertContentEquals(key, setup.files["key.pem"])
        assertContentEquals(certificate, setup.files["cert.pem"])
        assertContentEquals(config, setup.files["config.xml"])
        assertEquals(1, setup.folders)
        assertEquals(1, setup.devices)
    }

    @Test
    fun onlySettingsThatMeanSomethingHereComeAlong() {
        val kept = mapOf(
            Constants.PREF_RUN_ON_WIFI to false,
            Constants.PREF_MINIMUM_BATTERY_LEVEL to 20,
            Constants.PREF_WIFI_SSID_WHITELIST to HashSet(setOf("\"Home\"")),
        )
        val setup = read(export("secret", preferences = kept + mapOf("app_theme" to "2", SyncthingControl.PREF_ENABLED to true, "nothing" to null)))
        assertEquals<Map<String, Any>>(kept, setup.preferences)
    }

    @Test
    fun aWrongPasswordIsTold() = assertEquals(BackupException.Problem.WrongPassword, problem(export("secret"), "other"))

    @Test
    fun anOpenPrivateKeyIsRefused() {
        val zip = zip(files, ZipParameters())
        assertEquals(BackupException.Problem.NotEncrypted, problem(zip))
    }

    @Test
    fun weakZipEncryptionIsRefused() {
        val weak = ZipParameters().apply { isEncryptFiles = true; encryptionMethod = EncryptionMethod.ZIP_STANDARD }
        assertEquals(BackupException.Problem.NotEncrypted, problem(zip(files, weak)))
    }

    @Test
    fun otherFilesAreNoExport() {
        assertEquals(BackupException.Problem.NotAnExport, problem("hello".toByteArray()))
        assertEquals(BackupException.Problem.NotAnExport, problem(ByteArray(0)))
        assertEquals(BackupException.Problem.NotAnExport, problem(export("secret", mapOf("config.xml" to config))))
    }

    @Test
    fun aConfigOfAnotherDeviceIsRefused() {
        val other = config.decodeToString().replace(id, "MFZWI3D-BONSGYC-YLTMRWG-C43ENR5-QXGZDMM-FZWI3DP-BONSGYY-LTMRWAD").toByteArray()
        assertEquals(BackupException.Problem.Damaged, problem(export("secret", files + ("config.xml" to other))))
    }

    @Test
    fun aCutFileIsRefused() {
        val whole = export("secret")
        assertFailsWith<BackupException> { read(whole.copyOf(whole.size / 3)) }
    }

    @Test
    fun foreignObjectsInTheSettingsAreRefused() {
        val bytes = ByteArrayOutputStream().also { out -> ObjectOutputStream(out).use { it.writeObject(java.util.Date()) } }.toByteArray()
        val aes = ZipParameters().apply { isEncryptFiles = true; encryptionMethod = EncryptionMethod.AES }
        assertEquals(BackupException.Problem.Damaged, problem(zip(files + (Constants.SHARED_PREFS_FILE to bytes), aes)))
    }

    @Test
    fun theIndexIsIgnored() {
        val aes = ZipParameters().apply { isEncryptFiles = true; encryptionMethod = EncryptionMethod.AES }
        val setup = read(zip(mapOf("index-v2/main.db" to ByteArray(100_000)) + files, aes))
        assertEquals(files.keys, setup.files.keys)
    }

    private fun zip(files: Map<String, ByteArray>, parameters: ZipParameters) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out, "secret".toCharArray()).use { zip ->
            for ((name, content) in files) {
                zip.putNextEntry(ZipParameters(parameters).apply { fileNameInZip = name })
                zip.write(content)
                zip.closeEntry()
            }
        }
    }.toByteArray()
}
