package com.cinematv.app.player

import com.cinematv.app.attempt

import com.cinematv.app.CinemaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Gets a title ready to play while you look at it (its page is open, or you rest on its Continue
 * watching card), so Play starts at once: its files (the player starts with them without asking
 * again), its subtitles onto the TV, and the first byte of the file it will play: the connection to the
 * video's server is opened and kept ready, and the file's size is known. A title whose page is open ([opened]) also has its
 * file's index read ([IndexReader]), and an episode its show's details and episodes, which the player starts with.
 */
object PlayWarmer {
    private val app get() = CinemaApp.instance
    /** Title id -> when it was got ready (each title at most every two minutes). */
    private val done = LinkedHashMap<String, Long>()

    /** The title whose page is open now ("" = none). */
    @Volatile private var open = ""

    /** The page of [videoId] is open. */
    fun opened(videoId: String) { open = videoId; warm(videoId) }

    /** It closed: what was still being got ready for it stops. */
    fun left(videoId: String) { if (open == videoId) { open = ""; IndexReader.stop() } }

    /** [atMost]: the tallest quality it would start in ([QualityControl.nextAtMost]). */
    fun warm(videoId: String, atMost: Int = Int.MAX_VALUE) {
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
                val show = if (video.isSeries || video.isEpisode) video.showId else null
                if (show != null) {
                    launch { attempt { app.repo.catalog.info(show) } }
                    launch { attempt { app.repo.catalog.episodes(show) } }
                }
                val prefs = show?.let { app.stores.showPrefs(it) }
                val stream = streams.getOrNull(startStream(streams, prefs?.qualityHeight, maxStartHeight, atMost) { MediaCache.whole(MediaCache.key(videoId, streams[it])) }) ?: return@attempt
                val url = cleanUrl(stream.videoUrl.orEmpty())
                val key = MediaCache.key(videoId, stream)
                // one byte of the file: the connection is opened (the player reuses it) and its size noted
                MediaCache.remoteLength(url)?.let { if (MediaCache.knownLength(key) == null) MediaCache.rememberLength(key, it) }
                if (open == videoId) IndexReader.read(url, key)
            }.onFailure { synchronized(done) { done.remove(videoId) } }
        }
    }
}
