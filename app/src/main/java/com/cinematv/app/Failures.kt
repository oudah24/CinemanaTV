package com.cinematv.app

import kotlinx.coroutines.delay

// How a failure is told apart and named, for the player and every page (until 1.65 in the player's file, so pages
// reached into the player for it), and a load's own tries again.

/**
 * [block], tried again by itself when the connection fails (an [java.io.IOException]): after each of [waits] in turn,
 * then its failure goes to the page. Anything else (the app's own refusals, a request for another account, a stop)
 * goes through at once.
 */
internal suspend fun <T> triedAgain(waits: List<Long> = LOAD_WAITS, block: suspend () -> T): T {
    for (wait in waits) {
        try {
            return block()
        } catch (e: java.io.IOException) {
            if (e is com.cinematv.app.data.repo.AccountChanged) throw e
            delay(wait)
        }
    }
    return block()
}

/**
 * Cinemana answered, with nothing in it (the JSON reader's "End of input at line 1 column 1"): its servers failing
 * for a title, not the connection. The owner's TV, 24 Dec, on the way to Bob's Burgers' next episode; the official
 * app failed on the same show at the same time.
 */
internal fun emptyAnswer(e: Throwable): Boolean =
    // (the reader's own words for an answer with nothing in it: a connection cut mid-answer also ends in an
    // EOFException, with other words, and isn't Cinemana's empty answer)
    generateSequence(e) { it.cause }.any { it is java.io.EOFException && it.message.orEmpty().startsWith("End of input at line 1 column 1") }

/** A request of a title's load that failed: [what] it asked for, for the line under the error. */
internal class LoadFailed(val what: String, cause: java.io.IOException) : java.io.IOException(cause.message, cause)

/** [block], its connection failure named [what] (a request for another account goes through as it is). */
internal suspend fun <T> asking(what: String, block: suspend () -> T): T = try {
    block()
} catch (e: java.io.IOException) {
    if (e is com.cinematv.app.data.repo.AccountChanged || e is LoadFailed) throw e
    throw LoadFailed(what, e)
}

/** How long a title's load waits before trying again (on top of the network's own quick tries). */
internal val LOAD_WAITS = listOf(2_000L, 5_000L)

/**
 * The line under an error message: what failed ([failureName]), kept left to right as one piece (in Arabic, a
 * right-to-left line, its "$" and its numbers would otherwise move: render 79, 24 Dec).
 */
internal fun reasonLine(e: Throwable): String = "\u2066" + failureName(e) + "\u2069"

/** What failed, in a few words, for the line under an error (its kind, and its own message when that's short). */
internal fun failureName(e: Throwable): String =
    if (e is LoadFailed && e.cause != null) e.what + " · " + failureName(e.cause!!)
    else e.javaClass.simpleName + (e.message?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 }?.let { ": $it" } ?: "")
