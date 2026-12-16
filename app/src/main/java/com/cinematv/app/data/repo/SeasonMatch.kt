package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video

/**
 * Lines up Cinemana's seasons with another site's (TVmaze, TMDB), whose numbering can differ: one side may
 * count films or specials as a season of their own, so every later season is shifted (Cinemana's 6 = TMDB's 7).
 *
 * A season keeps its own number when (almost) all its episode numbers are there, as before. A shift is used
 * only when the episode counts clearly line up with it: a season that doesn't fit under its own number, then
 * seasons whose counts match exactly under the shift (a newest season may be partly uploaded). Seasons that
 * fit nowhere get nothing, so Cinemana's own names and pictures stay.
 */
internal object SeasonMatch {
    /** Shifts tried, the season's own number first. */
    private val SHIFTS = intArrayOf(0, -1, 1, -2, 2, -3, 3)

    /** Cinemana episode id -> the other side's "season:number". [keys]: the other side's "season:number" list. */
    fun byId(episodes: List<Video>, keys: Set<String>): Map<String, String> {
        val target = seasons(episodes, keys)
        if (target.isEmpty()) return emptyMap()
        val out = HashMap<String, String>()
        for (e in episodes) {
            if (e.episodeNo <= 0) continue
            val t = target[e.seasonNo] ?: continue
            "$t:${e.episodeNo}".takeIf { it in keys }?.let { out[e.id] = it }
        }
        return out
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
