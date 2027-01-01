package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.Row
import com.cinematv.app.data.repo.WatchedMark
import com.cinematv.app.ui.components.CardsMade
import com.cinematv.app.ui.screens.UpdateUi
import com.cinematv.app.ui.screens.keepSame
import com.cinematv.app.update.UpdateInfo
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.67's Stage B: Home put on screen a little at a time, and nothing asked for or made again that hasn't changed. */
class HomeOpeningTest {
    @Test fun `Home's cards come one a frame, the top row's first, then everything`() {
        val m = CardsMade(perRow = 6, rows = 2)
        assertEquals(1, m.rowsNow); assertEquals("the first and the one ▶ goes to", 2, m.cardsOf(0)); assertEquals(0, m.cardsOf(1))
        repeat(4) { m.next() }
        assertEquals(6, m.cardsOf(0)); assertEquals(1, m.rowsNow)
        m.next()
        assertEquals(2, m.rowsNow); assertEquals(1, m.cardsOf(1)); assertFalse(m.done)
        repeat(5) { m.next() }
        assertTrue(m.done); assertEquals(Int.MAX_VALUE, m.rowsNow); assertEquals(Int.MAX_VALUE, m.cardsOf(0)); assertEquals(Int.MAX_VALUE, m.cardsOf(9))
    }

    @Test fun `a key pressed before all of Home is there finds its card`() {
        val m = CardsMade()
        assertTrue("▼: pressed again by the app, once the card is there", m.pressed(down = true))
        assertFalse("only that card is made for it", m.done); assertEquals(2, m.rowsNow); assertEquals(1, m.cardsOf(1)); assertEquals(2, m.cardsOf(0))
        m.next(); assertEquals("the rest goes on", 3, m.cardsOf(0)); assertEquals(1, m.cardsOf(1))
        assertTrue(m.pressed(down = true)); assertTrue("a second one: everything", m.done)
        assertFalse("nothing to wait for any more", m.pressed(down = true))
        // ▶: the card beside is there
        val n = CardsMade(); assertFalse(n.pressed(down = false)); assertFalse(n.done); assertFalse(n.pressed(down = false)); assertTrue(n.done)
    }

    @Test fun `Home come back to - the highlight's row whole at once, those below it a card a frame`() {
        val m = CardsMade(back = true)
        assertEquals(1, m.rowsNow); assertEquals(Int.MAX_VALUE, m.cardsOf(0)); assertEquals(0, m.cardsOf(1))
        assertEquals("the rows above are never held back", Int.MAX_VALUE, m.cardsOf(-2))
        m.next(); assertEquals(2, m.rowsNow); assertEquals(1, m.cardsOf(1))
        repeat(5) { m.next() }; assertTrue(m.done)
    }

    @Test fun `what can wait goes on once Home answers, or after a while without it`() = runBlocking {
        HomeReady.reached(); HomeReady.reset()
        var went = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) { HomeReady.await(60_000); went = true }
        // (a window opening resets it: what already waits goes on waiting for the same Home)
        HomeReady.reset(); kotlinx.coroutines.yield(); assertFalse(went)
        HomeReady.reached(); job.join(); assertTrue(went)
        HomeReady.await(60_000)                       // (there already: at once)
        HomeReady.reset()
        HomeReady.await(20)                           // (no Home: not for long)
        HomeReady.reached()
    }

    private fun video(id: String, title: String = "Title $id") = Video(nb = id, enTitle = title)

    @Test fun `fresh rows - the ones that didn't change stay the very same`() {
        val shown = listOf(Row("1", "Action", listOf(video("a"), video("b"))), Row("2", "Drama", listOf(video("c"))), Row("3", "Gone", listOf(video("d"))))
        val fresh = listOf(Row("2", "Drama", listOf(video("c"))), Row("1", "Action", listOf(video("a"), video("b", "Renamed"))), Row("4", "New", listOf(video("e"))))
        val out = keepSame(shown, fresh)
        assertEquals("the order and the rows are the fresh ones'", fresh, out)
        assertSame(shown[1], out[0]); assertNotSame(shown[0], out[1]); assertEquals("Renamed", out[1].items[1].enTitle)
    }

    private val day = WatchedMark.WHOLE_EVERY_MS

    /** Whether the history [pages] counts as unchanged since [mark], and the pages asked for to tell. */
    private fun check(mark: WatchedMark, pages: List<List<String>>, now: Long = 1_000): Pair<Boolean, List<Int>> = runBlocking {
        val asked = ArrayList<Int>()
        mark.still(now) { p -> asked += p; pages.getOrElse(p) { emptyList() } } to asked
    }

    @Test fun `the watch history is read again only when it changed`() {
        val pages = listOf(listOf("9", "8", "7"), listOf("6", "5", "4"), listOf("3", "2"))
        val mark = WatchedMark.of(pages + listOf(emptyList()), 0)!!
        assertEquals("two pages tell", true to listOf(0, 2), check(mark, pages))
        assertEquals("one watched on another device", false to listOf(0), check(mark, listOf(listOf("10", "9", "8"), listOf("7", "6", "5"), listOf("4", "3", "2"))))
        assertEquals("one watched again", false, check(mark, listOf(listOf("5", "9", "8"), listOf("7", "6", "4"), listOf("3", "2"))).first)
        assertEquals("one taken out further down", false, check(mark, listOf(listOf("9", "8", "7"), listOf("6", "4", "3"), listOf("2"))).first)
        assertEquals("an answer that came empty", false, check(mark, emptyList()).first)
        assertEquals("once a day it's read whole anyway", false to emptyList<Int>(), check(mark, pages, now = day + 1))
        assertEquals("the TV's clock set back", false to emptyList<Int>(), check(mark, pages, now = -1))
        assertEquals("a short history: one page", true to listOf(0), check(WatchedMark.of(listOf(listOf("1")), 0)!!, listOf(listOf("1"))))
    }

    @Test fun `no mark from a reading with a page missing, nor from a damaged file`() {
        assertNull(WatchedMark.of(listOf(listOf("9"), emptyList(), listOf("3")), 0)); assertNull(WatchedMark.of(listOf(emptyList()), 0)); assertNull(WatchedMark.of(emptyList(), 0))
        val damaged = com.google.gson.Gson().fromJson("{\"first\":null,\"at\":1}", WatchedMark::class.java)
        assertEquals(false to emptyList<Int>(), check(damaged, listOf(listOf("1"))))
        val kept = WatchedMark(listOf("1", "2"), 3, listOf("9"), 5)
        assertEquals(kept, com.google.gson.Gson().run { fromJson(toJson(kept), WatchedMark::class.java) })
    }

    @Test fun `the window opened again minutes after a check that found nothing doesn't ask GitHub again`() = runBlocking {
        val asked = UpdateUi.checker
        var times = 0; var answer: () -> UpdateInfo? = { null }
        UpdateUi.checker = { times++; answer() }
        try {
            UpdateUi.nothingNewAt = null; UpdateUi.reset()
            UpdateUi.check(manual = false); assertEquals(1, times)
            UpdateUi.reset(); UpdateUi.check(manual = false); assertEquals(1, times)
            UpdateUi.check(manual = true); assertEquals("asked for in Settings: always", 2, times)
            UpdateUi.nothingNewAt = System.nanoTime() / 1_000_000L - 11 * 60_000L
            UpdateUi.reset(); UpdateUi.check(manual = false); assertEquals("ten minutes on", 3, times)
            // an update found, or a check that failed: asked again by the next window, as before
            answer = { UpdateInfo(999, 899, "", "") }; UpdateUi.check(manual = true)
            UpdateUi.reset(); UpdateUi.check(manual = false); assertEquals(5, times); assertTrue(UpdateUi.showing)
            answer = { error("no internet") }; UpdateUi.check(manual = true)
            UpdateUi.reset(); UpdateUi.check(manual = false); assertEquals(7, times)
        } finally { UpdateUi.checker = asked; UpdateUi.reset(); UpdateUi.info = null; UpdateUi.nothingNewAt = null; UpdateUi.lastResult = null }
    }
}
