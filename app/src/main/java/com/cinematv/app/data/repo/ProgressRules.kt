package com.cinematv.app.data.repo

/**
 * Saved positions after saving [entries] over [saved] (see [Stores.saveProgress]): an older save never replaces a newer
 * one; an episode finished in a playback session stays finished for the rest of it (a late background save can't undo
 * it); an "up next" placeholder never replaces a real position, and a few seconds of the episode it points at never
 * replace it; a title under way and then back near its start stays in Continue watching ([ProgressEntry.kept]).
 */
internal fun mergeProgress(saved: Map<String, ProgressEntry>, entries: List<ProgressEntry>): Map<String, ProgressEntry> {
    val map = saved.toMutableMap()
    for (e in entries) {
        var entry = e
        val old = map[entry.videoId]
        if (old != null) {
            if (old.updatedAt > entry.updatedAt) continue
            if (old.isFinished && !entry.isFinished && !entry.upNext && old.session != 0L && old.session == entry.session) continue
            if (entry.upNext && old.inContinue) continue
            if (old.upNext && !entry.upNext && !entry.isInProgress && !entry.isFinished) continue
            if (old.inContinue && !entry.upNext && !entry.isInProgress && !entry.isFinished && entry.durationMs > 0)
                entry = entry.copy(kept = true)
        }
        map[entry.videoId] = entry
    }
    return map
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
        entries.forEach { e -> map[e.videoId] = e.copy(positionMs = e.durationMs, upNext = false) }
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
        entries.forEach { e -> map[e.videoId] = e.copy(positionMs = 0, upNext = e.videoId == first.videoId && later.isNotEmpty()) }
    }
    return map
}
