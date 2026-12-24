package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video

/**
 * The one rule for "watched", used by the show page, the Episodes panel, History and Home:
 *
 * 1. If this TV has its own record of the episode, that record decides: finished (93%+) = watched; under
 *    way (more than half a minute), or "Mark as not watched" chosen = not watched. A title only glanced at
 *    (opened and left within half a minute) says nothing: until 1.64 those few seconds made an episode
 *    watched on the phone "not watched" here.
 * 2. Otherwise the Cinemana history decides (episodes watched on the phone or the website). History
 *    entries can be different copies of the same episode, so they also match by season + episode.
 */
object WatchedRule {
    fun isWatched(local: ProgressEntry?, onServer: Boolean): Boolean {
        // a plain "up next" note (no length known) says nothing about this episode itself, nor does a glance
        val own = local?.takeIf { it.durationMs > 0 && !it.isGlance }
        return own?.isFinished ?: onServer
    }

    /**
     * [progress] where each of the show's [episodes] without a record of its own also finds the record of
     * the same season + episode number: Cinemana sometimes replaces an episode's copy (a new id), and the
     * episode keeps its mark and its place. The same map when nothing is added.
     */
    fun withSlots(progress: Map<String, ProgressEntry>, showId: String, episodes: List<Video>): Map<String, ProgressEntry> {
        if (episodes.isEmpty() || progress.isEmpty() || showId.isBlank()) return progress
        val ids = episodes.mapTo(HashSet()) { it.id }
        val bySlot = HashMap<String, ProgressEntry>()
        for (p in progress.values) {
            if (p.upNext || p.episode <= 0 || p.seriesId != showId || p.videoId in ids) continue
            val k = "${p.season}:${p.episode}"
            if ((bySlot[k]?.updatedAt ?: -1L) < p.updatedAt) bySlot[k] = p
        }
        if (bySlot.isEmpty()) return progress
        var out: HashMap<String, ProgressEntry>? = null
        for (e in episodes) {
            if (e.episodeNo <= 0 || e.id in progress) continue
            val p = bySlot["${e.seasonNo}:${e.episodeNo}"] ?: continue
            (out ?: HashMap(progress).also { out = it })[e.id] = p.copy(videoId = e.id)
        }
        return out ?: progress
    }

    /** "Is this episode in the server history?" for one show. */
    fun serverMatcher(showId: String, showTitle: String, server: List<Video>): (Video) -> Boolean {
        if (server.isEmpty()) return { false }
        val ids = server.map { it.id }.toHashSet()
        val keys = server.filter { h ->
            val hRoot = h.rootSeries?.takeIf { it.isNotBlank() && it != "0" }
            h.episodeNo > 0 && (hRoot == showId || (showTitle.isNotBlank() && h.title(false) == showTitle))
        }.map { "${it.seasonNo}:${it.episodeNo}" }.toHashSet()
        return { e -> e.id in ids || (e.episodeNo > 0 && "${e.seasonNo}:${e.episodeNo}" in keys) }
    }
}
