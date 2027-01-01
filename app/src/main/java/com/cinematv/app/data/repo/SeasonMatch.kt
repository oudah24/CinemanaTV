package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video

/**
 * Lines up Cinemana's seasons with another site's (TVmaze, TMDB), whose numbering can differ: one side may
 * count films or specials as a season of their own, so every later season is shifted (Cinemana's 6 = TMDB's 7).
 *
 * A season keeps its own number when (almost) all its episode numbers are there, as before. A shift is used
 * only when the episode counts clearly line up with it: a season that doesn't fit under its own number, then
 * seasons whose counts match exactly under the shift (a newest season may be partly uploaded). Seasons that
 * fit nowhere get nothing, so Cinemana's own names and pictures stay. Several seasons here and one long season
 * there (Captain Tsubasa: 5 on Cinemana, one of 128 episodes on TMDB) are lined up in order ([inOrder]).
 */
internal object SeasonMatch {
    /** Shifts tried, the season's own number first. */
    private val SHIFTS = intArrayOf(0, -1, 1, -2, 2, -3, 3)

    /** Cinemana episode id -> the other side's "season:number". [keys]: the other side's "season:number" list. */
    fun byId(episodes: List<Video>, keys: Set<String>): Map<String, String> {
        val target = seasons(episodes, keys)
        val out = HashMap<String, String>()
        for (e in episodes) {
            if (e.episodeNo <= 0) continue
            val t = target[e.seasonNo] ?: continue
            "$t:${e.episodeNo}".takeIf { it in keys }?.let { out[e.id] = it }
        }
        // most episodes left out: perhaps several seasons here for one long season there
        val numbered = episodes.count { it.episodeNo > 0 && it.seasonNo > 0 }
        if (out.size * 2 < numbered) inOrder(episodes, keys)?.let { return it }
        return out
    }

    /**
     * Counted on in order, whatever the seasons (Episode names → "In order": a dub cut into seasons its own way):
     * Cinemana's episodes one after another, against the other side's one after another.
     */
    fun flat(episodes: List<Video>, keys: Set<String>): Map<String, String> {
        val own = episodes.filter { it.episodeNo > 0 && it.seasonNo > 0 }.sortedWith(compareBy({ it.seasonNo }, { it.episodeNo }))
        val theirs = keys.mapNotNull { k ->
            val s = k.substringBefore(':').toIntOrNull(); val n = k.substringAfter(':', "").toIntOrNull()
            if (s != null && n != null && s > 0 && n > 0) s to n else null
        }.sortedWith(compareBy({ it.first }, { it.second })).map { "${it.first}:${it.second}" }
        return own.zip(theirs).associate { (e, k) -> e.id to k }
    }

    /** Season and number as Cinemana gives them, nothing moved (Episode names → "As numbered"). */
    fun asNumbered(episodes: List<Video>, keys: Set<String>): Map<String, String> =
        episodes.filter { it.episodeNo > 0 }.mapNotNull { e -> "${e.seasonNo}:${e.episodeNo}".takeIf { it in keys }?.let { e.id to it } }.toMap()

    /**
     * Several seasons here, one long season there: Cinemana's episodes counted on from season to season (each
     * season numbered from 1, or going on from the one before), when the other side has one season whose
     * length agrees with the total (within a couple of episodes). Null when none does.
     */
    fun inOrder(episodes: List<Video>, keys: Set<String>): Map<String, String>? {
        val own = episodes.filter { it.episodeNo > 0 && it.seasonNo > 0 }.groupBy({ it.seasonNo }, { it.episodeNo })
        if (own.size < 2) return null
        val list = own.keys.sorted()
        val last = HashMap<Int, Int>()                       // the other side's seasons: their last episode
        for (k in keys) {
            val s = k.substringBefore(':').toIntOrNull() ?: continue
            val n = k.substringAfter(':', "").toIntOrNull() ?: continue
            if (s > 0 && n > 0) last[s] = maxOf(last[s] ?: 0, n)
        }
        // numbered on (26, then 27…) or from 1 in each season
        val goesOn = list.zipWithNext().all { (a, b) -> own.getValue(b).min() == own.getValue(a).max() + 1 }
        val start = HashMap<Int, Int>()
        var total = 0
        for (s in list) {
            start[s] = if (goesOn) 0 else total
            total = if (goesOn) own.getValue(s).max() else total + own.getValue(s).max()
        }
        val longest = own.values.maxOf { it.max() - it.min() + 1 }
        val target = last.filterValues { kotlin.math.abs(it - total) <= 2 && it > longest }.keys.singleOrNull() ?: return null
        val out = HashMap<String, String>()
        for (e in episodes) {
            if (e.episodeNo <= 0 || e.seasonNo <= 0) continue
            "$target:${start.getValue(e.seasonNo) + e.episodeNo}".takeIf { it in keys }?.let { out[e.id] = it }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /**
     * Cinemana season -> the other side's season, for the seasons that line up. The best-scoring way to pair
     * them in order: an exact count beats a season whose numbers are merely there, a season's own number
     * wins a tie, and changing the shift costs a lot unless the season doesn't fit where the shift was.
     */
    fun seasons(episodes: List<Video>, keys: Set<String>): Map<Int, Int> {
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
        val n = list.size
        val m = SHIFTS.size
        // (each season against each shift once: until 1.67 they were counted again for every pair of seasons, and a show
        // of many seasons held the TV up for a tenth of a second)
        val fit = Array(n) { i -> BooleanArray(m) { k -> fits(list[i], list[i] + SHIFTS[k]) } }
        fun cost(i: Int, from: Int, to: Int) = when {
            from == to -> 0.0
            fit[i][from] -> 1.75
            else -> 0.25
        }
        val score = Array(n) { DoubleArray(m) { Double.NaN } }
        val back = Array(n) { IntArray(m) { -1 } }
        for (i in 0 until n) {
            val s = list[i]
            for (k in 0 until m) {
                val d = SHIFTS[k]
                if (s + d <= 0 || !fit[i][k]) continue
                val value = (if (exact(s, s + d)) 2.0 else 1.0) + (if (d == 0) 0.25 else 0.0)
                var best = value - cost(i, 0, k)          // (the first shift is none)
                var from = -1
                for (j in 0 until i) for (q in 0 until m) {
                    val before = score[j][q]
                    if (before.isNaN() || list[j] + SHIFTS[q] >= s + d) continue
                    val total = before + value - cost(i, q, k)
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
