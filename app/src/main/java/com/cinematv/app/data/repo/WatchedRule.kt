package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video

/**
 * The one rule for "watched", used by the show page, the Episodes panel, History and Home:
 *
 * 1. If this TV has its own record of the episode, that record decides: finished (93%+) = watched,
 *    anything less (even 10 seconds) = not watched. ("Mark as not watched" leaves such a record too,
 *    also when it makes the episode "up next" again.)
 * 2. Otherwise the Cinemana history decides (episodes watched on the phone or the website). History
 *    entries can be different copies of the same episode, so they also match by season + episode.
 */
object WatchedRule {
    fun isWatched(local: ProgressEntry?, onServer: Boolean): Boolean {
        // a plain "up next" note (no length known) says nothing about this episode itself
        val own = local?.takeIf { it.durationMs > 0 }
        return own?.isFinished ?: onServer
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
