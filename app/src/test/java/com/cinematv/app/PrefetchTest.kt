package com.cinematv.app

import com.cinematv.app.ui.components.Prefetch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Test

/** Loading a highlighted title's details ahead (Helpers.kt). */
class PrefetchTest {
    /**
     * The highlight moved on while a title's details were loading: that load stops and the title isn't counted as
     * loaded, so it's loaded ahead again when its card is highlighted again (until 1.65 it was counted, and wasn't).
     */
    @Test fun `a load cut short is tried again on the next highlight`() = runBlocking {
        val load = Prefetch.load
        val scope = Prefetch.scope
        val started = CompletableDeferred<Unit>()
        try {
            Prefetch.scope = { this@runBlocking }
            Prefetch.load = { id, _ -> if (id == "cut-1" && !started.isCompleted) { started.complete(Unit); awaitCancellation() } }
            Prefetch.onFocus("cut-1", false)
            withTimeout(5_000) { started.await() }
            Prefetch.onFocus("cut-2", false)                                  // the next card: the first load stops
            withTimeout(5_000) { while (!Prefetch.loaded("cut-2")) delay(20) }
            assertFalse(Prefetch.loaded("cut-1"))
            Prefetch.onFocus("cut-1", false)                                  // back on it: loaded this time
            withTimeout(5_000) { while (!Prefetch.loaded("cut-1")) delay(20) }
        } finally {
            Prefetch.load = load
            Prefetch.scope = scope
        }
    }
}
