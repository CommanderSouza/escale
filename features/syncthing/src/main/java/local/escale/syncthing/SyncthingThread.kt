// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.syncthing

import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import com.nutomic.syncthingandroid.service.SyncthingService
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.android.asCoroutineDispatcher

/**
 * The one thread the Syncthing service, its REST replies and its config belong to. Upstream uses
 * the main thread, which in a launcher draws the home screen. It starts when Syncthing is first
 * used, and a failure on it stops Syncthing, never the launcher.
 */
object SyncthingThread {
    private const val TAG = "SyncthingThread"

    private val worker: Handler by lazy {
        val ready = CountDownLatch(1)
        var looper: Looper? = null
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            Looper.prepare()
            looper = Looper.myLooper()
            ready.countDown()
            while (true) {
                try {
                    Looper.loop()
                    return@Thread
                } catch (failure: Throwable) {
                    Log.e(TAG, "Syncthing's thread failed, stopping the engine", failure)
                    runCatching { SyncthingService.onFailure(failure) }
                        .onFailure { Log.e(TAG, "Could not stop the engine", it) }
                }
            }
        }, "Syncthing").apply { isDaemon = true }.start()
        ready.await()
        Handler(looper!!)
    }

    @JvmStatic
    fun handler(): Handler = worker

    val dispatcher: CoroutineDispatcher by lazy { worker.asCoroutineDispatcher("Syncthing") }
}
