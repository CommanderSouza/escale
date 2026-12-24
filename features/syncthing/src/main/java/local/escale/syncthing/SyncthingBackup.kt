// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import com.google.common.io.BaseEncoding
import com.nutomic.syncthingandroid.service.Constants
import com.nutomic.syncthingandroid.util.Luhn
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InvalidClassException
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.ObjectStreamClass
import java.io.OutputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.xml.parsers.DocumentBuilderFactory
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.io.inputstream.ZipInputStream
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.w3c.dom.Element

/** A whole Syncthing setup in memory: config, device identity and the app's own settings. */
class SyncthingSetup(
    /** By file name, only the names in [SyncthingBackup.FILES]. */
    val files: Map<String, ByteArray>,
    val preferences: Map<String, Any>,
    /** This device's ID, worked out from its certificate. */
    val deviceId: String,
    val folders: Int,
    val devices: Int,
)

class BackupException(val problem: Problem, cause: Throwable? = null) : IOException(problem.name, cause) {
    enum class Problem {
        /** Not a zip, or not one that Relais or Syncthing-Fork exports. */
        NotAnExport,

        /** Without a password, so the private key lies open in it. */
        NotEncrypted,
        WrongPassword,

        /** The config, certificate and key do not belong together or cannot be read. */
        Damaged,
    }
}

/**
 * Reads and writes the export of Relais and Syncthing-Fork: a zip with `config.xml`, the keys and
 * `sharedpreferences.dat`. Only encrypted ones, and never through a temporary file, so the private
 * key is nowhere to be read by another app. The index inside is left alone, a rescan rebuilds it.
 */
object SyncthingBackup {
    private val NEEDED = listOf(Constants.CONFIG_FILE, Constants.PUBLIC_KEY_FILE, Constants.PRIVATE_KEY_FILE)
    private val OPTIONAL = listOf(Constants.HTTPS_CERT_FILE, Constants.HTTPS_KEY_FILE)
    internal val FILES = NEEDED + OPTIONAL
    private const val LIMIT = 32 * 1024 * 1024

    /** @throws BackupException */
    fun read(input: InputStream, password: CharArray): SyncthingSetup {
        val found = mutableMapOf<String, ByteArray>()
        val wanted = FILES + Constants.SHARED_PREFS_FILE
        var entries = 0
        try {
            ZipInputStream(input, password).use { zip ->
                while (found.size < wanted.size) {
                    val entry = zip.nextEntry ?: break
                    entries++
                    if (entry.isDirectory || entry.fileName !in wanted) continue
                    if (!entry.isEncrypted || entry.encryptionMethod != EncryptionMethod.AES) {
                        throw BackupException(BackupException.Problem.NotEncrypted)
                    }
                    found[entry.fileName] = zip.readLimited()
                }
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: ZipException) {
            val problem = when {
                e.type == ZipException.Type.WRONG_PASSWORD -> BackupException.Problem.WrongPassword
                entries == 0 && found.isEmpty() -> BackupException.Problem.NotAnExport
                else -> BackupException.Problem.Damaged
            }
            throw BackupException(problem, e)
        } catch (e: IOException) {
            throw BackupException(if (entries == 0) BackupException.Problem.NotAnExport else BackupException.Problem.Damaged, e)
        }
        if (NEEDED.any { it !in found }) throw BackupException(BackupException.Problem.NotAnExport)
        return setup(found - Constants.SHARED_PREFS_FILE, found[Constants.SHARED_PREFS_FILE]?.let { preferences(it) }.orEmpty())
    }

    internal fun setup(files: Map<String, ByteArray>, preferences: Map<String, Any>): SyncthingSetup = try {
        val id = deviceId(files.getValue(Constants.PUBLIC_KEY_FILE))
        check("PRIVATE KEY" in files.getValue(Constants.PRIVATE_KEY_FILE).decodeToString())
        val config = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(ByteArrayInputStream(files.getValue(Constants.CONFIG_FILE))).documentElement
        val children = (0 until config.childNodes.length).mapNotNull { config.childNodes.item(it) as? Element }
        val devices = children.filter { it.tagName == "device" }.map { it.getAttribute("id") }
        // Syncthing always lists itself; another certificate would make it a new device.
        check(id in devices)
        SyncthingSetup(files, preferences, id, children.count { it.tagName == "folder" }, devices.size - 1)
    } catch (e: Exception) {
        throw BackupException(BackupException.Problem.Damaged, e)
    }

    /** Writes [files] and [preferences] as Syncthing-Fork does, always encrypted. */
    fun write(output: OutputStream, password: CharArray, files: Map<String, ByteArray>, preferences: Map<String, Any?>) {
        require(password.isNotEmpty())
        val saved = ByteArrayOutputStream().also { bytes ->
            ObjectOutputStream(bytes).use { it.writeObject(HashMap(preferences.filterValues { value -> value != null })) }
        }
        ZipOutputStream(output, password).use { zip ->
            for ((name, content) in files + (Constants.SHARED_PREFS_FILE to saved.toByteArray())) {
                zip.putNextEntry(ZipParameters().apply {
                    fileNameInZip = name
                    isEncryptFiles = true
                    encryptionMethod = EncryptionMethod.AES
                    aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                })
                zip.write(content)
                zip.closeEntry()
            }
        }
    }

    /** Syncthing's device ID: the certificate's SHA-256 in base32, with check digits, in groups of 7. */
    internal fun deviceId(pem: ByteArray): String {
        val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(pem)) as X509Certificate
        val hash = BaseEncoding.base32().omitPadding().encode(MessageDigest.getInstance("SHA-256").digest(certificate.encoded))
        return hash.chunked(13).joinToString("") { it + Luhn().generate(it.toByteArray()) }.chunked(7).joinToString("-")
    }

    /** A Java-serialized map, so only the plain types that settings can hold are let in. */
    private fun preferences(bytes: ByteArray): Map<String, Any> {
        val read = try {
            object : ObjectInputStream(ByteArrayInputStream(bytes)) {
                override fun resolveClass(desc: ObjectStreamClass): Class<*> {
                    if (desc.name !in PLAIN) throw InvalidClassException(desc.name)
                    return super.resolveClass(desc)
                }
            }.use { it.readObject() }
        } catch (e: Exception) {
            throw BackupException(BackupException.Problem.Damaged, e)
        }
        val result = mutableMapOf<String, Any>()
        for ((key, value) in read as? Map<*, *> ?: return emptyMap()) {
            if (key !is String || !isKept(key)) continue
            result[key] = when (value) {
                is Boolean, is String, is Int, is Long, is Float -> value
                is Set<*> -> value.filterIsInstance<String>().toSet()
                else -> continue
            }
        }
        return result
    }

    /** The settings that still mean something here; caches and the options of the old app are left out. */
    internal fun isKept(key: String): Boolean = key in SETTINGS ||
        key.startsWith(Constants.PREF_FOLDER_SAVED_SUBDIRECTORY) ||
        key.startsWith(Constants.PREF_CACHE_DEVICE_LASTSEEN_PREFIX) ||
        (key.startsWith(Constants.PREF_OBJECT_PREFIX_FOLDER) || key.startsWith(Constants.PREF_OBJECT_PREFIX_DEVICE)) && !key.endsWith("_run_script")

    private fun InputStream.readLimited(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > LIMIT) throw BackupException(BackupException.Problem.Damaged)
        }
    }

    private val SETTINGS = setOf(
        Constants.PREF_RUN_ON_MOBILE_DATA, Constants.PREF_RUN_ON_ROAMING, Constants.PREF_RUN_ON_WIFI,
        Constants.PREF_RUN_ON_METERED_WIFI, Constants.PREF_USE_WIFI_SSID_WHITELIST, Constants.PREF_WIFI_SSID_WHITELIST,
        Constants.PREF_POWER_SOURCE, Constants.PREF_MINIMUM_BATTERY_LEVEL, Constants.PREF_RESPECT_BATTERY_SAVING,
        Constants.PREF_RESPECT_MASTER_SYNC, Constants.PREF_RUN_IN_FLIGHT_MODE, Constants.PREF_RUN_ON_TIME_SCHEDULE,
        Constants.PREF_SYNC_DURATION_MINUTES, Constants.PREF_SLEEP_INTERVAL_MINUTES, Constants.PREF_EXPERT_MODE,
        Constants.PREF_WEBUI_USERNAME, Constants.PREF_WEBUI_PASSWORD, Constants.PREF_VERBOSE_LOG,
        Constants.PREF_ENVIRONMENT_VARIABLES, Constants.PREF_DEBUG_FACILITIES_ENABLED, Constants.PREF_USE_TOR,
        Constants.PREF_SOCKS_PROXY_ADDRESS, Constants.PREF_HTTP_PROXY_ADDRESS, Constants.PREF_KNOWN_WIFI_SSIDS,
    )

    private val PLAIN = setOf(
        "java.util.HashMap", "java.util.HashSet", "java.util.LinkedHashMap", "java.util.LinkedHashSet",
        "java.lang.Boolean", "java.lang.String", "java.lang.Number", "java.lang.Integer", "java.lang.Long", "java.lang.Float",
        // The array behind a map or set.
        "[Ljava.util.Map\$Entry;", "[Ljava.lang.Object;",
    )
}
