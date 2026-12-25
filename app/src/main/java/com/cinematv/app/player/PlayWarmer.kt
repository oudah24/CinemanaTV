package com.cinematv.app.player

import com.cinematv.app.attempt

import com.cinematv.app.CinemaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Gets a title ready to play while you look at it (its page is open, or you rest on its Continue
 * watching card), so Play starts at once: its files (the player starts with them without asking
 * again), its subtitles onto the TV, and the first byte of the file it will play: the connection to the
 * video's server is opened and kept ready, and the file's size is known.
 */
object PlayWarmer {
    private val app get() = CinemaApp.instance
    /** Title id -> when it was got ready (each title at most every two minutes). */
    private val done = LinkedHashMap<String, Long>()

    fun warm(videoId: String) {
        if (videoId.isBlank()) return
        val now = System.currentTimeMillis()
        synchronized(done) {
            done[videoId]?.let { if (now - it < 120_000L) return }
            done[videoId] = now
            if (done.size > 100) done.remove(done.keys.first())
        }
        SubtitleFiles.warmFor(videoId)
        app.appScope.launch(Dispatchers.IO) {
            attempt {
                val streams = app.repo.catalog.freshStreams(videoId) ?: app.repo.catalog.streams(videoId)
                if (streams.isEmpty()) return@attempt
                val video = app.repo.catalog.info(videoId)
                val prefs = if (video.isSeries || video.isEpisode) app.stores.showPrefs(video.showId) else null
                val stream = streams.getOrNull(pickStream(streams, prefs?.qualityHeight, maxStartHeight)) ?: return@attempt
                val url = cleanUrl(stream.videoUrl.orEmpty())
                val key = MediaCache.key(videoId, stream)
                // one byte of the file: the connection is opened (the player reuses it) and its size noted
                MediaCache.remoteLength(url)?.let { if (MediaCache.knownLength(key) == null) MediaCache.rememberLength(key, it) }
            }.onFailure { synchronized(done) { done.remove(videoId) } }
        }
    }
}
