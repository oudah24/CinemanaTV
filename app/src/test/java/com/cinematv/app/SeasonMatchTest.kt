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

    @Test fun `counted once per season, the same answer as before (1,67)`() {
        val r = java.util.Random(67)
        repeat(3_000) { round ->
            val count = 1 + r.nextInt(7)
            val own = (1..count).map { s -> s to 1..(1 + r.nextInt(9)) }.filter { r.nextInt(8) > 0 }
            val shift = r.nextInt(7) - 3
            // the other side: these seasons moved, some of another length, some left out, a few more around them
            val other = own.mapNotNull { (s, n) -> if (r.nextInt(7) == 0) null else (s + shift to 1..maxOf(1, n.last + (if (r.nextInt(3) == 0) r.nextInt(5) - 2 else 0))) }
                .plus((1..3).map { (1 + r.nextInt(9)) to 1..(1 + r.nextInt(9)) }).filter { it.first > 0 }
            val eps = cinemana(*own.toTypedArray()); val keys = theirs(*other.toTypedArray())
            assertEquals("round $round: $own / $other", seasonsBefore(eps, keys), SeasonMatch.seasons(eps, keys))
        }
    }

    private val SHIFTS = intArrayOf(0, -1, 1, -2, 2, -3, 3)

    /** As it was worked out until 1.67, word for word. */
    private fun seasonsBefore(episodes: List<Video>, keys: Set<String>): Map<Int, Int> {
        if (keys.isEmpty()) return emptyMap()
        val own = episodes.filter { it.episodeNo > 0 && it.seasonNo > 0 }.groupBy({ it.seasonNo }, { it.episodeNo })
        if (own.isEmpty()) return emptyMap()
        val theirs = HashMap<Int, HashSet<Int>>()
        for (k in keys) {
            val s = k.substringBefore(':').toIntOrNull() ?: continue
            val n = k.substringAfter(':', "").toIntOrNull() ?: continue
            if (s > 0 && n > 0) theirs.getOrPut(s) { HashSet() }.add(n)
        }
        val list = own.keys.sorted()
        fun fits(s: Int, t: Int): Boolean {
            val there = theirs[t] ?: return false
            val mine = own.getValue(s)
            val hits = mine.count { it in there }
            return hits > 0 && hits >= mine.size * 0.8f
        }
        fun exact(s: Int, t: Int): Boolean {
            val there = theirs[t] ?: return false
            val mine = own.getValue(s).toSet()
            return there.size == mine.size && there.containsAll(mine)
        }
        fun cost(s: Int, from: Int, to: Int) = when {
            from == to -> 0.0
            fits(s, s + from) -> 1.75
            else -> 0.25
        }
        val n = list.size
        val m = SHIFTS.size
        val score = Array(n) { DoubleArray(m) { Double.NaN } }
        val back = Array(n) { IntArray(m) { -1 } }
        for (i in 0 until n) {
            val s = list[i]
            for (k in 0 until m) {
                val d = SHIFTS[k]
                if (s + d <= 0 || !fits(s, s + d)) continue
                val value = (if (exact(s, s + d)) 2.0 else 1.0) + (if (d == 0) 0.25 else 0.0)
                var best = value - cost(s, 0, d)
                var from = -1
                for (j in 0 until i) for (q in 0 until m) {
                    val before = score[j][q]
                    if (before.isNaN() || list[j] + SHIFTS[q] >= s + d) continue
                    val total = before + value - cost(s, SHIFTS[q], d)
                    if (total > best + 1e-9) { best = total; from = j * m + q }
                }
                score[i][k] = best
                back[i][k] = from
            }
        }
        var end = -1
        var top = 0.0
        for (i in 0 until n) for (k in 0 until m) {
            val v = score[i][k]
            if (!v.isNaN() && v > top + 1e-9) { top = v; end = i * m + k }
        }
        val out = HashMap<Int, Int>()
        while (end >= 0) {
            val i = end / m
            val k = end % m
            out[list[i]] = list[i] + SHIFTS[k]
            end = back[i][k]
        }
        return out
    }
}
