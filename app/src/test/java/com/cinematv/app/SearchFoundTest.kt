package com.cinematv.app

import com.cinematv.app.ui.screens.showingFound
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch

/**
 * What a search finds on the way, now that its matching runs away from the screen's thread (on it, it held the remote's
 * keys up: 1.63 froze on the Search page while results came, then the highlight jumped). The finds are shown on the
 * screen's thread, and never once the search has been replaced by a newer one.
 */
class SearchFoundTest {

    @Test fun aReplacedSearchShowsNothingMore() = runBlocking {
        val shown = java.util.Collections.synchronizedList(mutableListOf<String>())
        val screen = Thread.currentThread()
        val replaced = CountDownLatch(1)
        val search = launch {
            showingFound({ p: String -> assertSame("shown on the screen's thread", screen, Thread.currentThread()); shown += p }) { found ->
                withContext(Dispatchers.Default) {
                    found("first finds")
                    replaced.await()            // busy matching (it doesn't stop for anything) when a new letter is typed
                    found("its last finds")
                }
            }
        }
        withTimeout(5_000) { while (shown.isEmpty()) delay(5) }
        search.cancel()                          // the new letter: this search is replaced
        replaced.countDown()
        search.join()
        delay(50)
        assertEquals(listOf("first finds"), shown)
    }

    @Test fun whenSeveralArriveTogetherTheLatestIsShown() = runBlocking {
        val shown = mutableListOf<String>()
        val result = showingFound({ p: String -> shown += p }) { found ->
            found("a"); found("ab"); found("abc")
            delay(50)
            "done"
        }
        assertEquals("done", result)
        assertEquals(listOf("abc"), shown)
    }

    @Test fun aFailedSearchStopsShowing() = runBlocking {
        val shown = mutableListOf<String>()
        val failure = runCatching {
            showingFound<String, String>({ shown += it }) { found ->
                found("a")
                delay(20)
                throw java.io.IOException("No connection")
            }
        }.exceptionOrNull()
        assertTrue("the failure reaches the page: $failure", failure is java.io.IOException)
        assertEquals(listOf("a"), shown)
    }
}
