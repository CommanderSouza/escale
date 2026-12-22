package local.escale.shares

import android.os.HandlerThread
import android.os.ProxyFileDescriptorCallback
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import com.hierynomus.smbj.share.File

/** An open file on a share, which another app reads and writes as if it were on the phone. */
internal class SharedFile(private val smb: Smb, private val file: File, private val thread: HandlerThread, private val onWritten: () -> Unit) : ProxyFileDescriptorCallback() {
    private var size = file.fileInformation.standardInformation.endOfFile
    private var written = false

    /** Apps read a little at a time, and each request takes a trip over the network: fetch more than asked. */
    private val block = ByteArray(BLOCK)
    private var start = 0L
    private var length = 0

    override fun onGetSize(): Long = size

    override fun onRead(offset: Long, size: Int, data: ByteArray): Int = attempt("read") {
        var done = 0
        while (done < size) {
            val at = offset + done
            if (at !in start until start + length) {
                if (!fetch(at)) break
            }
            val from = (at - start).toInt()
            val count = minOf(size - done, length - from)
            System.arraycopy(block, from, data, done, count)
            done += count
        }
        done
    }

    /** False at the end of the file. */
    private fun fetch(offset: Long): Boolean {
        length = 0
        start = offset
        while (length < BLOCK) {
            val count = file.read(block, offset + length, length, BLOCK - length)
            if (count <= 0) break
            length += count
        }
        return length > 0
    }

    override fun onWrite(offset: Long, size: Int, data: ByteArray): Int = attempt("write") {
        length = 0
        var done = 0
        while (done < size) {
            val count = file.write(data, offset + done, done, size - done).toInt()
            if (count <= 0) throw java.io.IOException("Nothing was written")
            done += count
        }
        written = true
        this.size = maxOf(this.size, offset + size)
        size
    }

    override fun onFsync() = attempt("sync") { file.flush() }

    override fun onRelease() {
        try {
            smb.release(file)
        } catch (e: Exception) {
            Log.w(TAG, "Could not close a shared file", e)
        }
        if (written) onWritten()
        thread.quitSafely()
    }

    private fun <T> attempt(what: String, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        Log.w(TAG, "Could not $what a shared file", e)
        throw ErrnoException(what, OsConstants.EIO, e)
    }

    private companion object {
        const val TAG = "Escale"
        const val BLOCK = 512 * 1024
    }
}
