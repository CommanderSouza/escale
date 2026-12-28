// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.integrations

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LanesTest {
    private val hang = CountDownLatch(1)

    @After
    fun release() = hang.countDown()

    @Test
    fun oneThatHangsHoldsUpNoOther() = runBlocking(Dispatchers.Default) {
        val lanes = Lanes<String>(width = 2, timeout = 3000)
        val stuck = List(20) { launch(start = CoroutineStart.UNDISPATCHED) { lanes.ask("stuck") { hang.await() } } }
        val begun = System.nanoTime()
        for (app in 1..9) assertEquals("answer", lanes.ask("app $app") { "answer" })
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begun) < 1500)
        stuck.forEach { it.cancel() }
    }

    @Test
    fun waitsNoLongerThanTheTimeout() = runBlocking {
        assertNull(Lanes<String>(timeout = 100).ask("stuck") { hang.await() })
    }

    @Test
    fun aQuestionNobodyWaitsForIsNotPut() = runBlocking(Dispatchers.Default) {
        val lanes = Lanes<String>(width = 1, timeout = 5000)
        val asked = AtomicInteger()
        val began = CountDownLatch(1)
        val first = launch { lanes.ask("busy") { began.countDown(); hang.await() } }
        began.await()
        // As when somebody types on: each key drops the search before it
        repeat(5) { launch(start = CoroutineStart.UNDISPATCHED) { lanes.ask("busy") { asked.incrementAndGet() } }.apply { cancel(); join() } }
        val last = launch(start = CoroutineStart.UNDISPATCHED) { assertEquals("last", lanes.ask("busy") { "last" }) }
        hang.countDown()
        first.join()
        last.join()
        assertEquals(0, asked.get())
    }
}
