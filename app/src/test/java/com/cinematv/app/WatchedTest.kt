package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.WatchedRule
import com.cinematv.app.ui.screens.nextUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Watched" (one rule everywhere: [WatchedRule]) and the episode Play starts ([nextUp]). */
class WatchedTest {
    private val hour = 3_600_000L

    private fun ep(id: String, season: Int, number: Int, show: String = "show") =
        Video(nb = id, rootSeries = show, season = "$season", episodeNummer = "$number", kind = "2")

    private fun seen(id: String, fraction: Double, at: Long = 1, season: Int = 0, number: Int = 0, show: String? = null) =
        ProgressEntry(videoId = id, positionMs = (hour * fraction).toLong(), durationMs = hour, updatedAt = at, seriesId = show, season = season, episode = number)

    // --- WatchedRule.isWatched

    @Test fun `the TV's own record decides - finished (93 percent) is watched, under way is not`() {
        assertTrue(WatchedRule.isWatched(seen("e", 0.95), onServer = false))
        assertFalse(WatchedRule.isWatched(seen("e", 0.90), onServer = true))
        assertFalse("40 seconds in: under way, the TV's record wins", WatchedRule.isWatched(ProgressEntry(videoId = "e", positionMs = 40_000, durationMs = hour), onServer = true))
    }

    /**
     * 1.64: until then "even 10 seconds in, the TV's record wins" (this test said so), so an episode watched on the
     * phone and opened here by mistake for a few seconds turned "not watched". A glance now says nothing; only
     * "Mark as not watched" (its own mark) does.
     */
    @Test fun `a glance (under half a minute) says nothing - Cinemana's history decides - but Mark as not watched does`() {
        val glance = ProgressEntry(videoId = "e", positionMs = 10_000, durationMs = hour)
        assertTrue(glance.isGlance)
        assertTrue(WatchedRule.isWatched(glance, onServer = true))
        assertFalse(WatchedRule.isWatched(glance, onServer = false))
        val marked = ProgressEntry(videoId = "e", positionMs = 0, durationMs = hour, unwatched = true)
        assertFalse(marked.isGlance)
        assertFalse(WatchedRule.isWatched(marked, onServer = true))
    }

    @Test fun `without a record of its own, Cinemana's history decides`() {
        assertTrue(WatchedRule.isWatched(null, onServer = true))
        assertFalse(WatchedRule.isWatched(null, onServer = false))
        // a plain "up next" note (no length known) says nothing about the episode itself
        assertTrue(WatchedRule.isWatched(ProgressEntry(videoId = "e", upNext = true), onServer = true))
    }

    @Test fun `Mark as not watched (up next again) is not watched, even when the history says it was`() {
        assertFalse(WatchedRule.isWatched(ProgressEntry(videoId = "e", positionMs = hour, durationMs = hour, upNext = true), onServer = true))
    }

    // --- WatchedRule.withSlots: an episode Cinemana replaced (a new id) keeps its mark

    @Test fun `a replaced episode finds the record of the same season and episode`() {
        val progress = mapOf("old2" to seen("old2", 1.0, season = 1, number = 2, show = "show"))
        val out = WatchedRule.withSlots(progress, "show", listOf(ep("new1", 1, 1), ep("new2", 1, 2)))
        assertEquals("new2", out["new2"]?.videoId)
        assertTrue(out["new2"]!!.isFinished)
        assertFalse(out.containsKey("new1"))
    }

    @Test fun `the newest record of a slot is the one taken, never an up-next note or another show's`() {
        val progress = mapOf(
            "a" to seen("a", 0.5, at = 10, season = 1, number = 1, show = "show"),
            "b" to seen("b", 1.0, at = 20, season = 1, number = 1, show = "show"),
            "c" to ProgressEntry(videoId = "c", seriesId = "show", season = 1, episode = 2, upNext = true, updatedAt = 30),
            "d" to seen("d", 1.0, at = 40, season = 1, number = 3, show = "other"),
        )
        val out = WatchedRule.withSlots(progress, "show", listOf(ep("n1", 1, 1), ep("n2", 1, 2), ep("n3", 1, 3)))
        assertEquals(20L, out["n1"]?.updatedAt)
        assertFalse(out.containsKey("n2"))
        assertFalse(out.containsKey("n3"))
    }

    @Test fun `nothing to add - the same map comes back`() {
        val progress = mapOf("e1" to seen("e1", 1.0, season = 1, number = 1, show = "show"))
        assertSame(progress, WatchedRule.withSlots(progress, "show", listOf(ep("e1", 1, 1))))
        assertSame(progress, WatchedRule.withSlots(progress, "show", emptyList()))
    }

    // --- WatchedRule.serverMatcher: Cinemana's history, which may hold other copies of the same episodes

    @Test fun `Cinemana's history matches by id, or by season and episode within the same show`() {
        val server = listOf(
            Video(nb = "x9", rootSeries = "show", season = "1", episodeNummer = "3"),          // another copy of S1E3
            Video(nb = "y1", enTitle = "The Show", season = "2", episodeNummer = "1"),          // same show, by its name
            Video(nb = "z5", rootSeries = "other", season = "1", episodeNummer = "4"),          // another show's S1E4
            Video(nb = "e7"),
        )
        val matches = WatchedRule.serverMatcher("show", "The Show", server)
        assertTrue(matches(ep("e3", 1, 3)))
        assertTrue(matches(ep("e21", 2, 1)))
        assertFalse(matches(ep("e4", 1, 4)))
        assertTrue(matches(ep("e7", 3, 7)))
        assertFalse(WatchedRule.serverMatcher("show", "The Show", emptyList())(ep("e3", 1, 3)))
    }

    // --- nextUp: the episode Play starts

    private val show = Video(nb = "show", kind = "2")
    private val episodes = (1..5).map { ep("e$it", 1, it) }

    @Test fun `an episode opened on purpose is the one`() {
        assertEquals("e4", nextUp(show, episodes, emptyMap(), focusEpisodeId = "e4").id)
    }

    @Test fun `the one Continue watching shows - the latest under way or up next here`() {
        val progress = mapOf(
            "e2" to seen("e2", 0.5, at = 10),
            "e3" to ProgressEntry(videoId = "e3", upNext = true, updatedAt = 20),
        )
        assertEquals("e3", nextUp(show, episodes, progress).id)
        // an up-next episode already watched doesn't count
        assertEquals("e2", nextUp(show, episodes, progress, isWatched = { it.id == "e3" }).id)
    }

    @Test fun `else the one after the furthest watched, the last one when the show is done, else the first`() {
        assertEquals("e3", nextUp(show, episodes, emptyMap(), isWatched = { it.id == "e1" || it.id == "e2" }).id)
        assertEquals("e5", nextUp(show, episodes, emptyMap(), isWatched = { true }).id)
        assertEquals("e1", nextUp(show, episodes, emptyMap()).id)
        assertEquals("show", nextUp(show, emptyList(), emptyMap()).id)
    }

    /**
     * The player started a replaced episode (Cinemana's new copy, a new id) from the beginning, though its page showed
     * its place ([WatchedRule.withSlots]): it looked the place up by the id alone. Now it finds it the same way.
     */
    @Test fun `the place kept under an episode's earlier copy is found - not when it has its own, nor when both copies are listed`() {
        val eps = listOf(ep("e1", 1, 1), ep("e2-new", 1, 2), ep("e3", 1, 3))
        val old = seen("e2", 0.5, at = 5, season = 1, number = 2, show = "show")
        val progress = mapOf("e2" to old)
        assertEquals(old, WatchedRule.earlierCopy(progress, "show", eps, eps[1]))
        assertNull("its own place wins", WatchedRule.earlierCopy(progress + ("e2-new" to seen("e2-new", 0.1, show = "show", season = 1, number = 2)), "show", eps, eps[1]))
        assertNull("both listed: two episodes, not one replaced", WatchedRule.earlierCopy(progress, "show", eps + ep("e2", 1, 2), eps[1]))
        assertNull("another show's", WatchedRule.earlierCopy(mapOf("x" to old.copy(videoId = "x", seriesId = "other")), "show", eps, eps[1]))
        assertNull("an up-next note isn't a place", WatchedRule.earlierCopy(mapOf("e2" to old.copy(upNext = true)), "show", eps, eps[1]))
        assertNull("nothing for another episode", WatchedRule.earlierCopy(progress, "show", eps, eps[2]))
    }
}
