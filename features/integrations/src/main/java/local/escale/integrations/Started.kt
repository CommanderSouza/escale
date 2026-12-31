// SPDX-License-Identifier: GPL-3.0-or-later
package local.escale.integrations

import org.koin.core.context.GlobalContext

/**
 * Waits until Escale has started. When another app's call to a content provider is what starts Escale, Android lets that call in before
 * the application is ready, and nothing can be injected yet. Not for the main thread.
 */
fun awaitStart() {
    val until = System.nanoTime() + 20_000_000_000
    // Koin holds this lock from its first line to the last eager instance
    while (synchronized(GlobalContext) { GlobalContext.getOrNull() } == null && System.nanoTime() < until) Thread.sleep(10)
}
