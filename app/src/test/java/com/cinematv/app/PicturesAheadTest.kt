package com.cinematv.app

import com.cinematv.app.data.repo.Tmdb
import com.cinematv.app.ui.components.AheadQueue
import com.cinematv.app.ui.components.OnePerKey
import com.cinematv.app.ui.components.comingCards
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** 1.67's Stage C: a picture is downloaded once whoever wants it, and what's fetched ahead goes in the right order. */
class PicturesAheadTest {
    private fun items(vararg k: String) = k.map { it to it }
    private fun AheadQueue<String>.all(rested: Boolean = true) = generateSequence { next(rested) }.toList()

    // ---- one download for all who want it

    @Test fun `one at a time for each picture, the others find it done`() = runBlocking {
        val one = OnePerKey(); val kept = HashSet<String>(); var downloads = 0
        suspend fun want(url: String) = one.run(url) { if (url !in kept) { downloads++; delay(30); kept += url } }
        withTimeout(5_000) { (List(6) { async { want("a") } } + List(3) { async { want("b") } }).awaitAll() }
        assertEquals(2, downloads)
    }

    @Test fun `the first one failing or given up, the next takes its place`() = runBlocking {
        val one = OnePerKey(); var got = 0
        val started = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) { one.run("a") { started.complete(Unit); delay(60_000) } }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { runCatching { one.run<Unit>("a") { error("no connection") } } }
        val third = async(start = CoroutineStart.UNDISPATCHED) { one.run("a") { got++ } }
        first.cancelAndJoin()
        withTimeout(5_000) { assertTrue(second.await().isFailure); third.await() }
        assertEquals(1, got)
    }

    @Test fun `a picture on screen doesn't wait for long behind one fetched ahead`() = runBlocking {
        val one = OnePerKey()
        val ahead = launch(start = CoroutineStart.UNDISPATCHED) { one.run("a") { delay(60_000) } }
        withTimeout(5_000) { assertEquals("its own way", one.run("a", patience = 40) { "its own way" }) }
        ahead.cancelAndJoin()
    }

    @Test fun `the same question to TMDB is never asked twice at once`() {
        val under = AtomicInteger(); val most = AtomicInteger(); val asked = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            most.accumulateAndGet(under.incrementAndGet(), ::maxOf); asked.incrementAndGet()
            Thread.sleep(25); under.decrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody("application/json".toMediaType())).build()
        }).build()
        val tmdb = Tmdb(client, key = "test-key")
        List(4) { thread { assertEquals("{}", tmdb.get("https://example.test/3/tv/1")) } }.forEach { it.join(10_000) }
        // (each of them answered: from the TV's copy in the app, which this stand-in hasn't)
        assertEquals(4, asked.get()); assertTrue("all four at once: ${most.get()}", most.get() < 4)
    }

    // ---- what's fetched ahead, in order

    @Test fun `the cards the highlight is going to come first, then what's in sight, then the rest once you rest`() {
        val q = AheadQueue<String>()
        q.add(items("a1", "a2", "a3", "a4"), first = 2); q.add(items("b1", "b2", "b3"), first = 2); q.coming(items("c1", "a4"))
        assertEquals(listOf("c1" to false, "a4" to false, "b1" to false, "b2" to false, "a1" to false, "a2" to false), q.all(rested = false))
        assertNull(q.next(rested = false)); assertEquals(listOf("b3" to true, "a3" to true), q.all()); assertTrue(q.isEmpty)
    }

    @Test fun `a row passed is forgotten, and can be wished for again`() {
        val q = AheadQueue<String>()
        q.coming(items("a", "b")); q.coming(items("c"))
        assertEquals(listOf("c" to false), q.all())
        q.coming(items("a", "c")); assertEquals("c is done", listOf("a" to false), q.all())
    }

    @Test fun `nothing is made ready twice, and one in sight isn't put back among the rest`() {
        val q = AheadQueue<String>()
        q.add(items("a", "b", "c"), first = 2); q.add(items("x", "a", "b", "c", "x"), first = 1)
        assertEquals(listOf("x" to false, "a" to false, "b" to false, "c" to true), q.all())
        q.add(items("a", "b"), first = 2); assertTrue(q.isEmpty)
    }

    @Test fun `an endless list never piles up`() {
        val q = AheadQueue<String>(most = 3, remembered = 2)
        q.add((1..10).map { "k$it" to "k$it" }, first = 0); assertEquals(listOf("k1", "k2", "k3"), q.all().map { it.first })
        q.add(items("k1"), first = 1); assertEquals("only the latest are remembered", listOf("k1" to false), q.all())
    }

    @Test fun `along a row - the cards coming into sight, in the direction the highlight goes`() {
        assertEquals(listOf(8, 9, 10, 11), comingCards(20, was = 2, now = 3))
        assertEquals(listOf(6, 5, 4, 3), comingCards(20, was = 8, now = 7))
        assertEquals("round its end", listOf(18, 19, 0, 1), comingCards(20, was = 12, now = 13))
        assertEquals("from the last card on to the first", listOf(5, 6, 7, 8), comingCards(20, was = 19, now = 0))
        assertEquals("back from the first to the last", listOf(18, 17, 16, 15), comingCards(20, was = 0, now = 19))
        assertEquals("all in sight already", emptyList<Int>(), comingCards(5, was = 0, now = 1))
        assertEquals("none twice", listOf(5, 0, 1, 2), comingCards(6, was = 0, now = 0))
    }
}
