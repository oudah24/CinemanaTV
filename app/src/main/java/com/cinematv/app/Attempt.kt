package com.cinematv.app

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * [runCatching] for coroutines: what [block] gives, or what went wrong, except when the coroutine running it has been
 * cancelled (its page closed, its work replaced by newer work, the app leaving): then the cancellation goes on, and the
 * code after it doesn't run. [runCatching] caught that as a failure like any other, and the coroutine carried on: a load
 * no longer wanted went on to post its result or its error over the newer one's, a loop of lookups tried each of the
 * rest. Anything else stays a failure as before, also a cancellation of only something [block] waited on while the
 * coroutine itself goes on (a scroll cut short by another, a timeout). In `finally` blocks [runCatching] stays: there
 * the coroutine may be cancelled, and the cleanup after it must still run.
 */
suspend inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: Throwable) {
    currentCoroutineContext().ensureActive()
    Result.failure(e)
}
