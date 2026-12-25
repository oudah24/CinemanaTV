package com.cinematv.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [attempt]: [runCatching] that lets a coroutine's own cancellation through (1.65's concurrency review). */
class AttemptTest {
    @Test fun `a value or a failure, as runCatching gives them`() = runBlocking {
        assertEquals(4, attempt { 2 + 2 }.getOrNull())
        val failed = attempt<Int> { throw IllegalStateException("no answer") }
        assertTrue(failed.exceptionOrNull() is IllegalStateException)
    }

    /** The defect: cancelled while waiting, runCatching's caller carried on and posted what it had (here: "empty"). */
    @Test fun `a cancelled coroutine stops - it doesn't carry on with a failure`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var posted: String? = null
        val job = launch {
            val r = attempt { started.complete(Unit); delay(60_000); "the answer" }
            posted = r.getOrNull() ?: "empty"          // a stale load posting over a newer one
        }
        started.await()
        job.cancel()
        job.join()
        assertEquals("nothing posted after its page closed", null, posted)
        // (the old way posts it)
        var old: String? = null
        val oldJob = launch { old = runCatching { delay(60_000); "the answer" }.getOrNull() ?: "empty" }
        yield(); oldJob.cancel(); oldJob.join()
        assertEquals("empty", old)
    }

    /** What only something inside was cut short of (a timeout here; a scroll another one replaced) stays a failure. */
    @Test fun `a cancellation of only something inside is a failure - the coroutine goes on`() = runBlocking {
        val timedOut = attempt { withTimeout(10) { delay(60_000); "late" } }
        assertTrue(timedOut.exceptionOrNull() is CancellationException)
        val innerCut = attempt { coroutineScope { launch { delay(60_000) }; throw CancellationException("cut short") } }
        assertTrue(innerCut.isFailure)
        var after = false
        coroutineScope { attempt { throw CancellationException("only the inner job") }; after = true }
        assertTrue("the coroutine itself wasn't cancelled: it goes on", after)
        assertFalse(timedOut.isSuccess)
    }

    /** [stopIfCancelled] in a `try`'s `catch`: the same rule as [attempt] (1.65's final review, one rule everywhere). */
    @Test fun `stopIfCancelled - a cancelled coroutine stops, a timeout inside is the catch's`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var posted: String? = null
        val job = launch {
            posted = try { started.complete(Unit); delay(60_000); "the answer" } catch (e: Exception) { stopIfCancelled(); "failed" }
        }
        started.await(); job.cancel(); job.join()
        assertEquals("nothing posted after it was cancelled", null, posted)
        // a timeout inside, the coroutine going on: shown as failed (a by-type check ended the load without a word)
        val shown = try { withTimeout(10) { delay(60_000); "late" } } catch (e: Exception) { stopIfCancelled(); "failed" }
        assertEquals("failed", shown)
    }

    @Test fun `a step cut short by another (a scroll interrupted by the next one) is a failure the caller survives`() = runBlocking {
        // Compose cancels an interrupted scroll's own scope, not the coroutine that asked for it: the screens' glides
        // rely on carrying on after it (1.65: their runCatching became attempt, which keeps that)
        val r = attempt { coroutineScope { coroutineContext[kotlinx.coroutines.Job]!!.cancel(); kotlinx.coroutines.awaitCancellation() } }
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull() is CancellationException)
        assertTrue(kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!.isActive)
    }
}
