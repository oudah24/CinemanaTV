package com.cinematv.app

import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.markProgress
import com.cinematv.app.data.repo.mergeProgress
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
}
