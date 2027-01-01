package com.cinematv.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Whether Home, as the app's window opens, is on screen with its highlight there (1.67, Stage B). What the first screen
 * doesn't need (the player's parts, pictures further down, Cinemana's fresh copy of Home while the saved one shows)
 * waits for it ([await]), so the TV's processor is Home's until the remote works. Never for long: a window that opens
 * on something else, or a Home that can't show, lets it all go on after a few seconds.
 */
object HomeReady {
    @Volatile private var gate = CompletableDeferred<Unit>()

    /** Home answers the remote and what's in sight is made. */
    fun reached() { gate.complete(Unit) }

    /** A window opens fresh: waited for again. (What already waits, since the app's start, waits on for the same Home.) */
    fun reset() { if (gate.isCompleted) gate = CompletableDeferred() }

    suspend fun await(atMostMs: Long = 4_000) { val g = gate; withTimeoutOrNull(atMostMs) { g.await() } }
}
