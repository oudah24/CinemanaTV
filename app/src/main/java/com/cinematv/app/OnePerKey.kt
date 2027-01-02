package com.cinematv.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * One at a time for each key: who comes while another is at it waits, and then does its own, finding what the first one
 * left. The first one failing or given up, the next takes its place. One with [patience] (ms) waits no longer than that.
 */
internal class OnePerKey {
    private val under = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    suspend fun <T> run(key: String, patience: Long = Long.MAX_VALUE, block: suspend () -> T): T {
        val until = if (patience == Long.MAX_VALUE) patience else System.nanoTime() / 1_000_000 + patience
        while (true) {
            val mine = CompletableDeferred<Unit>()
            val other = under.putIfAbsent(key, mine)
            if (other == null) {
                try { return block() } finally { under.remove(key, mine); mine.complete(Unit) }
            }
            if (until == Long.MAX_VALUE) { other.await(); continue }
            val left = until - System.nanoTime() / 1_000_000
            if (left <= 0 || withTimeoutOrNull(left) { other.await() } == null) return block()
        }
    }
}
