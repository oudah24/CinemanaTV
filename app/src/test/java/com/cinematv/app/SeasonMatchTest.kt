package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.SeasonMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cinemana's seasons lined up with TVmaze's / TMDB's, whose numbering can differ ([SeasonMatch]). */
class SeasonMatchTest {
    /** Cinemana's episodes: season → its episode numbers. */
    private fun cinemana(vararg seasons: Pair<Int, IntRange>): List<Video> =
        seasons.flatMap { (s, numbers) -> numbers.map { n -> Video(nb = "s${s}e$n", season = "$s", episodeNummer = "$n") } }

    /** The other side's "season:number" keys. */
    private fun theirs(vararg seasons: Pair<Int, IntRange>): Set<String> =
        seasons.flatMap { (s, numbers) -> numbers.map { n -> "$s:$n" } }.toSet()

    @Test fun `the same numbering - each season keeps its own number`() {
        val eps = cinemana(1 to 1..10, 2 to 1..10)
        assertEquals(mapOf(1 to 1, 2 to 2), SeasonMatch.seasons(eps, theirs(1 to 1..10, 2 to 1..10)))
        assertEquals("2:7", SeasonMatch.byId(eps, theirs(1 to 1..10, 2 to 1..10))["s2e7"])
    }

    @Test fun `the other side counts its specials as season 1 - every season moves up one`() {
        val eps = cinemana(1 to 1..10, 2 to 1..12, 3 to 1..8)
        val keys = theirs(1 to 1..3, 2 to 1..10, 3 to 1..12, 4 to 1..8)
        assertEquals(mapOf(1 to 2, 2 to 3, 3 to 4), SeasonMatch.seasons(eps, keys))
        assertEquals("4:8", SeasonMatch.byId(eps, keys)["s3e8"])
    }

    @Test fun `a newest season only partly uploaded still lines up`() {
        val eps = cinemana(1 to 1..10, 2 to 1..4)
        assertEquals(mapOf(1 to 1, 2 to 2), SeasonMatch.seasons(eps, theirs(1 to 1..10, 2 to 1..12)))
    }

    @Test fun `seasons that fit nowhere get nothing (Cinemana's own names stay)`() {
        assertTrue(SeasonMatch.seasons(cinemana(1 to 1..10), theirs(5 to 40..45)).isEmpty())
        assertTrue(SeasonMatch.byId(cinemana(1 to 1..10), emptySet()).isEmpty())
    }

    @Test fun `several seasons here, one long season there (Captain Tsubasa) - counted on in order`() {
        // 5 seasons on Cinemana, each numbered from 1; one season of 128 episodes on TMDB
        val eps = cinemana(1 to 1..26, 2 to 1..26, 3 to 1..26, 4 to 1..26, 5 to 1..24)
        val keys = theirs(1 to 1..128)
        val byId = SeasonMatch.byId(eps, keys)
        assertEquals(128, byId.size)
        assertEquals("1:27", byId["s2e1"])
        assertEquals("1:128", byId["s5e24"])
        // numbered on from season to season (27, 28… in season 2): the same place
        val goingOn = cinemana(1 to 1..26, 2 to 27..52)
        assertEquals("1:27", SeasonMatch.inOrder(goingOn, theirs(1 to 1..52))!!["s2e27"])
        // one season here: nothing to count on
        assertNull(SeasonMatch.inOrder(cinemana(1 to 1..26), keys))
    }

    @Test fun `In order and As numbered (chosen by hand from an episode's menu)`() {
        val eps = cinemana(1 to 1..3, 2 to 1..2)
        assertEquals("1:4", SeasonMatch.flat(eps, theirs(1 to 1..5))["s2e1"])
        val numbered = SeasonMatch.asNumbered(eps, theirs(1 to 1..3, 2 to 1..1))
        assertEquals(mapOf("s1e1" to "1:1", "s1e2" to "1:2", "s1e3" to "1:3", "s2e1" to "2:1"), numbered)
    }
}
