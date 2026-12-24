package com.cinematv.app.data.repo

/**
 * Saved positions after saving [entries] over [saved] (see [Stores.saveProgress]): an older save never replaces a newer
 * one; an episode finished in a playback session stays finished for the rest of it (a late background save can't undo
 * it); an "up next" placeholder never replaces a real position, and a few seconds of the episode it points at never
 * replace it; a title under way and then back near its start stays in Continue watching ([ProgressEntry.kept]); a
 * finished title only glanced at again stays finished, and a "not watched" mark stays until it's watched again.
 */
internal fun mergeProgress(saved: Map<String, ProgressEntry>, entries: List<ProgressEntry>): Map<String, ProgressEntry> {
    val map = saved.toMutableMap()
    for (e in entries) {
        var entry = e
        val old = map[entry.videoId]
        if (old != null) {
            if (isOlder(entry, old)) continue
            if (old.isFinished && !entry.isFinished && !entry.upNext && old.session != 0L && old.session == entry.session) continue
            if (entry.upNext && old.inContinue) continue
            if (old.upNext && !entry.upNext && !entry.isInProgress && !entry.isFinished) continue
            // a finished title opened again for a moment (by mistake, or to look at its start) is still watched
            if (old.isFinished && entry.isGlance) continue
            if (old.inContinue && !entry.upNext && !entry.isInProgress && !entry.isFinished && entry.durationMs > 0)
                entry = entry.copy(kept = true)
            // "not watched" stays chosen while it's only glanced at (its place still saved)
            if (old.unwatched && entry.isGlance) entry = entry.copy(unwatched = true)
        }
        map[entry.videoId] = entry
    }
    return map
}

/**
 * Whether [entry], being saved now, was made before [old]: two saves of the same run of the app by the order they
 * were made in ([ProgressEntry.seq]). The TV's clock no longer decides: it can jump back after the TV starts (it
 * sets its time from the internet), and until 1.64 every save "older" by the clock was thrown away until the clock
 * caught up. A save from another run (or from before 1.64) is older than one being made now. (Two unstamped saves,
 * as only tests make, by their clock.)
 */
internal fun isOlder(entry: ProgressEntry, old: ProgressEntry): Boolean = when {
    entry.run != 0L -> entry.run == old.run && entry.seq < old.seq
    old.run != 0L -> false
    else -> old.updatedAt > entry.updatedAt
}

/**
 * Saved positions after marking [entries] (one episode, a season, a whole show) as [watched] or not (see
 * [Stores.markEpisode]). Watched: finished on this TV; if one of them was the show's current one (under way or "up
 * next"), [next] (the episode after them) comes up next, unless it's under way or finished already. Not watched: back
 * to the start, this TV's record deciding over the Cinemana history; if Continue watching pointed at a later episode of
 * the show, it points at the first of them instead.
 */
internal fun markProgress(
    saved: Map<String, ProgressEntry>, entries: List<ProgressEntry>, watched: Boolean, next: ProgressEntry?,
): Map<String, ProgressEntry> {
    if (entries.isEmpty()) return saved
    val map = saved.toMutableMap()
    val ids = entries.map { it.videoId }.toSet()
    if (watched) {
        val wasCurrent = entries.any { e -> map[e.videoId]?.let { it.upNext || it.inContinue } == true }
        entries.forEach { e -> map[e.videoId] = e.copy(positionMs = e.durationMs, upNext = false, unwatched = false, kept = false) }
        if (wasCurrent && next != null && next.videoId !in ids && map[next.videoId]?.let { it.inContinue || it.isFinished } != true) {
            map[next.videoId] = next
        }
    } else {
        val first = entries.minWith(compareBy({ it.season }, { it.episode }))
        val sid = first.seriesId
        val later = if (sid == null) emptyList() else map.values.filter {
            it.upNext && it.seriesId == sid && it.videoId !in ids &&
                (it.season > first.season || (it.season == first.season && it.episode > first.episode))
        }
        later.forEach { map.remove(it.videoId) }
        entries.forEach { e -> map[e.videoId] = e.copy(positionMs = 0, upNext = e.videoId == first.videoId && later.isNotEmpty(), unwatched = true, kept = false) }
    }
    return map
}

/**
 * Saved positions with the place kept under an episode's earlier copy ([from]: an id Cinemana no longer lists for the
 * episode) kept under the copy it lists now ([to]) instead, as it was (its place, its marks): the old one would
 * otherwise stay behind for good (a card of a copy that's gone). Unchanged when [to] has a place of its own or [from]
 * has none.
 */
internal fun movePlace(saved: Map<String, ProgressEntry>, from: String, to: String): Map<String, ProgressEntry> {
    val e = saved[from] ?: return saved
    if (from == to || to in saved) return saved
    return saved - from + (to to e.copy(videoId = to))
}

/**
 * Saved positions after "Remove from Continue watching" ([which]: the title's entries on the row): they go, but a
 * "Mark as not watched" stays a mark, off the row (at the start, not up next). Until 1.64's last review it went with
 * them, and the episode showed as watched again (Cinemana's history deciding).
 */
internal fun removeFromContinue(saved: Map<String, ProgressEntry>, which: (ProgressEntry) -> Boolean): Map<String, ProgressEntry> {
    if (saved.values.none(which)) return saved
    val out = LinkedHashMap<String, ProgressEntry>()
    for ((k, e) in saved) {
        if (!which(e)) out[k] = e
        else if (e.unwatched) out[k] = e.copy(positionMs = 0, upNext = false, kept = false)
    }
    return out
}

/** A run's number ([ProgressOrder.RUN]): random, never 0 (0 is "saved before 1.64"). */
internal fun runId(): Long = kotlin.random.Random.nextLong(1L, Long.MAX_VALUE)
