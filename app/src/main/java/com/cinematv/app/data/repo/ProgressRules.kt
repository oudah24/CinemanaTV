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
