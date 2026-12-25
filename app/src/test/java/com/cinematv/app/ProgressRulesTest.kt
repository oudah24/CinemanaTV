package com.cinematv.app

import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.ProgressOrder
import com.cinematv.app.data.repo.markProgress
import com.cinematv.app.data.repo.mergeProgress
import com.cinematv.app.data.repo.movePlace
import com.cinematv.app.data.repo.removeFromContinue
import com.cinematv.app.data.repo.runId
import com.cinematv.app.data.repo.WatchedRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How saved positions are merged (Continue watching, finished episodes, "up next"): rules that past bugs taught. */
class ProgressRulesTest {
    private val min = 60_000L
    private fun at(id: String, pos: Long, updated: Long, session: Long = 0, upNext: Boolean = false, dur: Long = 44 * min) =
        ProgressEntry(videoId = id, positionMs = pos, durationMs = if (upNext) 0 else dur, updatedAt = updated, session = session, upNext = upNext)

    private fun saved(vararg e: ProgressEntry) = e.associateBy { it.videoId }

    @Test fun `an older save never replaces a newer one`() {
        val out = mergeProgress(saved(at("e1", 20 * min, updated = 200)), listOf(at("e1", 5 * min, updated = 100)))
        assertEquals(20 * min, out.getValue("e1").positionMs)
    }

    @Test fun `an episode finished in a session stays finished - a late save of that session can't undo it, a new session can`() {
        val finished = at("e1", 44 * min, updated = 100, session = 7)
        assertTrue(finished.isFinished)
        val lateSave = at("e1", 40 * min, updated = 110, session = 7)      // the credits, saved after "finished"
        assertFalse(lateSave.isFinished)
        val late = mergeProgress(saved(finished), listOf(lateSave))
        assertTrue(late.getValue("e1").isFinished)
        val again = mergeProgress(saved(finished), listOf(at("e1", 10 * min, updated = 120, session = 8)))
        assertEquals(10 * min, again.getValue("e1").positionMs)
    }

    @Test fun `an up next placeholder never replaces a real position, nor a few seconds of its episode the placeholder`() {
        val underWay = at("e2", 12 * min, updated = 100)
        val kept = mergeProgress(saved(underWay), listOf(at("e2", 0, updated = 110, upNext = true)))
        assertEquals(12 * min, kept.getValue("e2").positionMs)
        val placeholder = at("e3", 0, updated = 100, upNext = true)
        val opened = mergeProgress(saved(placeholder), listOf(at("e3", 4_000, updated = 110)))
        assertTrue(opened.getValue("e3").upNext)
        val watched = mergeProgress(saved(placeholder), listOf(at("e3", 3 * min, updated = 110)))
        assertFalse(watched.getValue("e3").upNext)
    }

    @Test fun `a title under way and then back near its start stays in Continue watching`() {
        val out = mergeProgress(saved(at("m1", 50 * min, updated = 100, dur = 120 * min)), listOf(at("m1", 10_000, updated = 110, dur = 120 * min)))
        val e = out.getValue("m1")
        assertTrue(e.kept && e.inContinue)
        assertEquals(10_000L, e.positionMs)
    }

    /** Episode [n] of season 1 of show "s". */
    private fun ep(n: Int, pos: Long = 0, updated: Long = 100, upNext: Boolean = false) = ProgressEntry(
        videoId = "s1e$n", positionMs = pos, durationMs = if (upNext) 0 else 44 * min, updatedAt = updated,
        seriesId = "s", season = 1, episode = n, upNext = upNext,
    )

    @Test fun `marking the episode under way as watched finishes it and brings the next one up`() {
        val out = markProgress(saved(ep(3, pos = 20 * min)), listOf(ep(3)), watched = true, next = ep(4, upNext = true))
        assertTrue(out.getValue("s1e3").isFinished)
        assertTrue(out.getValue("s1e4").upNext)
    }

    @Test fun `marking another episode as watched leaves Continue watching where it was`() {
        val out = markProgress(saved(ep(3, pos = 20 * min)), listOf(ep(7)), watched = true, next = ep(8, upNext = true))
        assertTrue(out.getValue("s1e7").isFinished)
        assertFalse("s1e8" in out)
        assertEquals(20 * min, out.getValue("s1e3").positionMs)
    }

    @Test fun `the next episode already under way isn't turned back into a placeholder`() {
        val out = markProgress(saved(ep(3, pos = 20 * min), ep(4, pos = 5 * min)), listOf(ep(3)), watched = true, next = ep(4, upNext = true))
        assertEquals(5 * min, out.getValue("s1e4").positionMs)
        assertFalse(out.getValue("s1e4").upNext)
    }

    @Test fun `marking an earlier episode not watched points Continue watching back at it`() {
        val out = markProgress(saved(ep(6, upNext = true)), listOf(ep(2, pos = 44 * min)), watched = false, next = null)
        assertFalse("s1e6" in out)
        assertTrue(out.getValue("s1e2").upNext)
        assertEquals(0L, out.getValue("s1e2").positionMs)
    }

    @Test fun `a whole season marked not watched - its first episode comes up, the later placeholder goes`() {
        val season = (1..5).map { ep(it, pos = 44 * min) }
        val out = markProgress(saved(ep(6, upNext = true)), season.reversed(), watched = false, next = null)
        assertTrue(out.getValue("s1e1").upNext)
        assertTrue((2..5).none { out.getValue("s1e$it").upNext })
        assertFalse("s1e6" in out)
    }

    // ------------------------------------------------------------------ 1.64

    @Test fun `a finished title opened again for a few seconds stays finished`() {
        val done = at("e1", 44 * min, updated = 100, session = 7)
        val glance = at("e1", 6_000, updated = 200, session = 8)        // opened by mistake, Back
        assertTrue(glance.isGlance)
        val out = mergeProgress(saved(done), listOf(glance))
        assertTrue(out.getValue("e1").isFinished)
        // watched again for real (a new session, past half a minute): its new place is kept
        val again = mergeProgress(saved(done), listOf(at("e1", 3 * min, updated = 300, session = 9)))
        assertEquals(3 * min, again.getValue("e1").positionMs)
    }

    @Test fun `Mark as not watched stays chosen while the episode is only glanced at`() {
        val marked = markProgress(saved(at("e1", 44 * min, updated = 1)), listOf(at("e1", 44 * min, updated = 2)), watched = false, next = null)
        assertTrue(marked.getValue("e1").unwatched)
        val glanced = mergeProgress(marked, listOf(at("e1", 8_000, updated = 3)))
        assertTrue(glanced.getValue("e1").unwatched)
        assertEquals(8_000L, glanced.getValue("e1").positionMs)
        val watchedAgain = markProgress(glanced, listOf(at("e1", 0, updated = 4)), watched = true, next = null)
        assertFalse(watchedAgain.getValue("e1").unwatched)
        assertTrue(watchedAgain.getValue("e1").isFinished)
    }

    /** The TV sets its clock from the internet a while after it starts: until 1.64 a save "older" by it was lost. */
    @Test fun `saves of one run go by the order they were made, whatever the clock says`() {
        val first = ProgressOrder.stamp(at("e1", 10 * min, updated = 5_000))       // clock ahead
        val second = ProgressOrder.stamp(at("e1", 11 * min, updated = 1_000))      // clock set back since
        assertEquals(11 * min, mergeProgress(saved(first), listOf(second)).getValue("e1").positionMs)
        // and one made earlier that lands later never undoes the later one
        assertEquals(11 * min, mergeProgress(saved(second), listOf(first)).getValue("e1").positionMs)
    }

    @Test fun `a save of this run is newer than one from an earlier run or from before 1_64, whatever their clocks`() {
        val earlierRun = at("e1", 30 * min, updated = 9_000).copy(run = 1, seq = 99)
        val before164 = at("e2", 30 * min, updated = 9_000)
        val now1 = ProgressOrder.stamp(at("e1", 31 * min, updated = 10))
        val now2 = ProgressOrder.stamp(at("e2", 31 * min, updated = 10))
        val out = mergeProgress(saved(earlierRun, before164), listOf(now1, now2))
        assertEquals(31 * min, out.getValue("e1").positionMs)
        assertEquals(31 * min, out.getValue("e2").positionMs)
    }

    /**
     * A place kept under an episode's earlier copy moves to the copy Cinemana lists now (the player starts from it):
     * as it was, and never over a place of the new copy's own.
     */
    @Test fun `a place moves to the episode's copy listed now - as it was - never over a place of its own`() {
        val old = at("e2", 20 * min, updated = 5).copy(unwatched = false, kept = true)
        val moved = movePlace(saved(old), "e2", "e2-new")
        assertEquals(setOf("e2-new"), moved.keys)
        assertEquals(old.copy(videoId = "e2-new"), moved.getValue("e2-new"))
        val own = at("e2-new", 3 * min, updated = 9)
        assertEquals(saved(old, own), movePlace(saved(old, own), "e2", "e2-new"))
        assertEquals(saved(own), movePlace(saved(own), "e2", "e2-new"))
    }

    /**
     * "Remove from Continue watching" on a show whose episode was marked not watched (and so came up next): the mark
     * went with the row's entries, and the episode showed as watched again. It stays a mark now, off the row.
     */
    @Test fun `Remove from Continue watching keeps a not-watched mark - off the row`() {
        val e5 = at("e5", 44 * min, updated = 5).copy(seriesId = "show", season = 1, episode = 5)          // watched
        val e6 = at("e6", 20 * min, updated = 8).copy(seriesId = "show", season = 1, episode = 6)          // under way
        val e7 = ProgressEntry(videoId = "e7", updatedAt = 9, title = "e7", seriesId = "show", season = 1, episode = 7, upNext = true)
        val marked = com.cinematv.app.data.repo.markProgress(saved(e5, e6, e7), listOf(e5), watched = false, next = null)
        assertTrue("marked not watched, it came up next", marked.getValue("e5").upNext && marked.getValue("e5").unwatched)
        val out = removeFromContinue(marked) { it.seriesId == "show" && (it.inContinue || it.upNext) }
        val mark = out.getValue("e5")
        assertTrue(mark.unwatched)
        assertFalse("off the row", mark.onRow)
        assertFalse("still not watched, whatever Cinemana's history says", WatchedRule.isWatched(mark, onServer = true))
        val e6Out = out.getValue("e6")
        assertEquals("the place under way is kept", 20 * min, e6Out.positionMs)
        assertFalse("off the row", e6Out.onRow)
        assertTrue("nothing of the show left on the row", out.values.none { it.onRow })
    }

    private fun ep(n: Int, pos: Long, updated: Long) =
        at("e$n", pos, updated = updated).copy(seriesId = "house", season = 1, episode = n, title = "House")

    /**
     * The owner's test (25 Dec 14:55): House, E10 watched, E11 under way. E10 marked not watched, the show removed from
     * Continue watching, E10 marked watched again: the show stayed off the row, as it should, but E11's place was gone
     * (removing deleted the row's places). Now the place stays, off the row, and comes back when it's played.
     */
    @Test fun `Remove from Continue watching keeps the place - House`() {
        var saved = saved(ep(10, 44 * min, updated = 5), ep(11, 20 * min, updated = 8))
        saved = markProgress(saved, listOf(ep(10, 0, updated = 9)), watched = false, next = null)
        val card = saved.values.filter { it.onRow }.maxBy { it.updatedAt }
        assertEquals("the row shows E11", "e11", card.videoId)
        saved = removeFromContinue(saved) { p -> p.videoId == card.videoId || (p.seriesId == card.seriesId && (p.inContinue || p.upNext)) }
        assertTrue("off the row", saved.values.none { it.onRow })
        assertTrue("E10 still not watched", saved.getValue("e10").unwatched)
        assertEquals("E11's place kept", 20 * min, saved.getValue("e11").positionMs)
        saved = markProgress(saved, listOf(ep(10, 0, updated = 10)), watched = true, next = ep(11, 0, updated = 10).copy(upNext = true, durationMs = 0))
        assertTrue("marked watched, the show stays off the row", saved.values.none { it.onRow })
        assertEquals("E11's place still kept", 20 * min, saved.getValue("e11").positionMs)
        // played again: E11 resumed, a new save
        val back = mergeProgress(saved, listOf(ep(11, 21 * min, updated = 11)))
        assertTrue("back on the row", back.getValue("e11").onRow)
    }

    /** Taken off the row, a title comes back when it's played: its own new save, or the episode before it finished. */
    @Test fun `a title off the row comes back when played - not when only marked`() {
        val off = removeFromContinue(saved(ep(10, 44 * min, updated = 5), ep(11, 20 * min, updated = 8))) { it.seriesId == "house" }
        // E10 played to its end again: its "up next" (E11) doesn't replace E11's place, but brings it back
        val viaUpNext = mergeProgress(off, listOf(ep(10, 44 * min, updated = 9), ep(11, 0, updated = 9).copy(upNext = true, durationMs = 0)))
        assertTrue(viaUpNext.getValue("e11").onRow)
        assertEquals(20 * min, viaUpNext.getValue("e11").positionMs)
        // marking E11 watched (it was the current one, off the row): no "up next" brings the show back
        val marked = markProgress(off, listOf(ep(11, 0, updated = 9)), watched = true, next = ep(12, 0, updated = 9).copy(upNext = true, durationMs = 0))
        assertTrue(marked.values.none { it.onRow })
        assertFalse("e12" in marked)
        // marking an earlier one not watched while the show's "up next" was off the row: the pointer stays off it
        val upNextOff = removeFromContinue(saved(ep(9, 44 * min, updated = 4), ep(10, 0, updated = 5).copy(upNext = true, durationMs = 0))) { it.seriesId == "house" }
        val again = markProgress(upNextOff, listOf(ep(9, 0, updated = 6)), watched = false, next = null)
        assertTrue("E9 points the show back at itself", again.getValue("e9").upNext)
        assertTrue(again.values.none { it.onRow })
    }

    /** Saved before 1.64's last test (no [ProgressEntry.offRow]): on the row as before; written and read, it stays. */
    @Test fun `off the row is read from the saved form`() {
        val gson = com.google.gson.Gson()
        val old = gson.fromJson("""{"videoId":"e1","positionMs":1200000,"durationMs":2640000,"updatedAt":5}""", ProgressEntry::class.java)
        assertTrue(old.onRow)
        val off = gson.fromJson(gson.toJson(old.copy(offRow = true)), ProgressEntry::class.java)
        assertFalse(off.onRow)
        assertEquals(1_200_000L, off.positionMs)
    }

    /**
     * Two runs of the app started at the same time by the TV's clock (after a power cut it can start from the same
     * value each time) are told apart: until 1.64's last review a run was its start time, and a run sharing an
     * earlier one's had its first saves taken as older than that run's last.
     */
    @Test fun `two runs started at the same clock time are told apart`() {
        val runs = (1..1_000).map { runId() }
        assertEquals(1_000, runs.toSet().size)
        assertTrue(runs.all { it > 0 })
    }

    @Test fun `a show's current episode - under way, or up next unless already watched (one rule for Play and the cards)`() {
        val underWay = ProgressEntry(videoId = "e1", positionMs = 600_000, durationMs = 2_400_000, seriesId = "s")
        val upNext = ProgressEntry(videoId = "e2", seriesId = "s", upNext = true)
        val finished = ProgressEntry(videoId = "e0", positionMs = 2_400_000, durationMs = 2_400_000, seriesId = "s")
        val glanced = ProgressEntry(videoId = "e3", positionMs = 10_000, durationMs = 2_400_000, seriesId = "s")
        assertTrue(underWay.standsForShow())
        assertTrue(upNext.standsForShow())
        assertFalse(upNext.standsForShow { true })                 // Cinemana has it as watched: passed over
        assertTrue(underWay.standsForShow { true })                // (asked only of an up next)
        assertFalse(finished.standsForShow())
        assertFalse(glanced.standsForShow())
        var asked = 0
        underWay.standsForShow { asked++; true }
        assertEquals(0, asked)
    }
}
