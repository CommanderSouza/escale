package local.escale.integrations

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Lets several apps be asked at once, [width] questions each, so that one that hangs holds up no other: the search asks up to nine at
 * every key. A question whose asker is gone before its turn is not put at all.
 */
internal class Lanes<App : Any>(private val width: Int = 4, private val timeout: Long = 5000) {
    // A scope of its own: a call that hangs cannot be cancelled, but it need not be waited for.
    private val scope = CoroutineScope(SupervisorJob())
    private val lanes = ConcurrentHashMap<App, CoroutineDispatcher>()

    /** What [question] comes to, or null after [timeout] ms. */
    suspend fun <T> ask(app: App, question: () -> T?): T? {
        val answer = scope.async(lanes.getOrPut(app) { Dispatchers.IO.limitedParallelism(width) }) { question() }
        try {
            return withTimeoutOrNull(timeout) { answer.await() }
        } finally {
            answer.cancel()
        }
    }
}
