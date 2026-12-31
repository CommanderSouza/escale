package local.escale.shares

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileAllInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.auth.NtlmAuthenticator
import com.hierynomus.smbj.share.DiskEntry
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A connection to one share. It opens by itself, and closes when it was not used for a while. */
internal class Smb(private val scope: CoroutineScope, private val address: Address, private val user: String, private val password: String) {

    class Entry(val name: String, val folder: Boolean, val size: Long, val modified: Long)

    private var client: SMBClient? = null
    private var disk: DiskShare? = null
    private var openFiles = 0
    private var used = 0L
    private var closing: Job? = null

    fun list(path: String): List<Entry> = use { disk ->
        disk.list(full(path)).filter { it.fileName != "." && it.fileName != ".." }.map {
            Entry(it.fileName, it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L, it.endOfFile, it.lastWriteTime.toEpochMillis())
        }
    }

    /** The bytes that may still be written there. */
    fun free(): Long = use { it.shareInformation.freeSpace }

    fun entry(path: String): Entry = use { it.getFileInformation(full(path)).entry(path) }

    private fun FileAllInformation.entry(path: String) =
        Entry(path.substringAfterLast('/'), standardInformation.isDirectory, standardInformation.endOfFile, basicInformation.lastWriteTime.toEpochMillis())

    fun exists(path: String): Boolean = use { disk ->
        try {
            disk.getFileInformation(full(path))
            true
        } catch (e: SMBApiException) {
            if (e.status in MISSING) false else throw e
        }
    }

    fun createFolder(path: String) = use { it.mkdir(full(path)) }

    /** Fails when there is a file with that name already. */
    fun createFile(path: String) = use { disk ->
        disk.openFile(full(path), setOf(AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_CREATE, null).close()
    }

    fun delete(path: String, folder: Boolean) = use { if (folder) it.rmdir(full(path), true) else it.rm(full(path)) }

    /** Also moves, inside the share. Never replaces another file. */
    fun rename(from: String, to: String) = use { disk ->
        disk.open(full(from), setOf(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
            .use { entry: DiskEntry -> entry.rename(full(to), false) }
    }

    /** Copies a file on the server, without it coming here. */
    fun copy(from: String, to: String) = use { disk ->
        open(disk, from, write = false, truncate = false).use { source ->
            disk.openFile(full(to), setOf(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_CREATE, null)
                .use { source.remoteCopyTo(it) }
        }
    }

    /** The connection stays open until [release] is called for the file. */
    fun open(path: String, write: Boolean, truncate: Boolean): File = use { disk -> open(disk, path, write, truncate).also { synchronized(this) { openFiles++ } } }

    private fun open(disk: DiskShare, path: String, write: Boolean, truncate: Boolean) = disk.openFile(
        full(path),
        if (write) setOf(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE) else setOf(AccessMask.GENERIC_READ),
        null,
        SMB2ShareAccess.ALL,
        if (truncate) SMB2CreateDisposition.FILE_OVERWRITE else SMB2CreateDisposition.FILE_OPEN,
        setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
    )

    fun release(file: File) {
        try {
            file.close()
        } finally {
            synchronized(this) {
                openFiles--
                touch()
            }
        }
    }

    private fun full(path: String) = listOf(address.folder, path).filter { it.isNotEmpty() }.joinToString("/").replace('/', '\\')

    // ---- The connection ----

    private fun <T> use(block: (DiskShare) -> T): T = try {
        block(connected()).also { synchronized(this) { touch() } }
    } catch (e: Exception) {
        throw problem(e)
    }

    @Synchronized
    private fun connected(): DiskShare {
        disk?.let { if (alive(it)) return it }
        close()
        val client = SMBClient(CONFIG)
        this.client = client
        try {
            val session = client.connect(address.host, address.port).authenticate(login())
            return (session.connectShare(address.share) as? DiskShare ?: throw ProblemException(Problem.NotFound)).also {
                disk = it
                touch()
            }
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun login() = when {
        user.isEmpty() -> AuthenticationContext.guest()
        else -> AuthenticationContext(user.substringAfter('\\'), password.toCharArray(), user.substringBefore('\\', "").ifEmpty { null })
    }

    /** The server may have gone away without a word since the last use, as when a laptop sleeps. */
    private fun alive(disk: DiskShare): Boolean = disk.isConnected && (System.nanoTime() - used < TRUSTED || try {
        disk.getFileInformation(full(""))
        true
    } catch (e: Exception) {
        e is SMBApiException && e.status == NtStatus.STATUS_ACCESS_DENIED
    })

    private fun touch() {
        used = System.nanoTime()
        closing?.cancel()
        closing = scope.launch {
            delay(IDLE)
            synchronized(this@Smb) { if (openFiles == 0) close() }
        }
    }

    @Synchronized
    fun close() {
        closing?.cancel()
        val old = client
        client = null
        disk = null
        // Saying goodbye takes a round trip, and may have to wait for a server that is gone.
        if (old != null) scope.launch { runCatching { old.close() } }
    }

    companion object {
        private const val IDLE = 60_000L
        private val TRUSTED = TimeUnit.SECONDS.toNanos(10)
        private val MISSING = setOf(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE, NtStatus.STATUS_DELETE_PENDING)
        private val REFUSED = setOf(
            NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_ACCESS_DENIED, NtStatus.STATUS_PASSWORD_EXPIRED,
            NtStatus.STATUS_ACCOUNT_DISABLED, NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED,
        )

        private val CONFIG = SmbConfig.builder()
            .withAuthenticators(NtlmAuthenticator.Factory())
            .withTimeout(20, TimeUnit.SECONDS)
            .withSocketFactory(QuickSocketFactory)
            // It would answer from its own copy of a folder, and miss what changed there.
            .withDirectoryLeasingEnabled(false)
            .build()

        fun problem(e: Exception): IOException {
            val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
            causes.firstNotNullOfOrNull { it as? ProblemException }?.let { return it }
            val status = causes.firstNotNullOfOrNull { it as? SMBApiException }?.status
            return ProblemException(
                when {
                    status in REFUSED -> Problem.Login
                    status in MISSING || status == NtStatus.STATUS_BAD_NETWORK_NAME -> Problem.NotFound
                    status != null -> Problem.Other
                    causes.any { it is IOException } -> Problem.Network
                    else -> Problem.Other
                }, e,
            )
        }
    }
}

/** Gives up on a computer that is off after a few seconds, not after Android's two minutes. */
private object QuickSocketFactory : javax.net.SocketFactory() {
    private const val TIMEOUT = 6_000
    override fun createSocket() = java.net.Socket()
    override fun createSocket(host: String, port: Int) = createSocket().apply { connect(java.net.InetSocketAddress(host, port), TIMEOUT) }
    override fun createSocket(host: java.net.InetAddress, port: Int) = createSocket().apply { connect(java.net.InetSocketAddress(host, port), TIMEOUT) }
    override fun createSocket(host: String, port: Int, local: java.net.InetAddress?, localPort: Int) = createSocket(host, port)
    override fun createSocket(host: java.net.InetAddress, port: Int, local: java.net.InetAddress?, localPort: Int) = createSocket(host, port)
}
