package com.cinematv.app.ui.components

import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gets cards' pictures ready before they're on screen. For the titles a page or row is about to
 * show, it finds their sharp posters (TMDB, Settings → Pictures) and downloads them at card size into
 * the TV's copies, so a card shows its sharp poster at once (instead of Cinemana's first and the
 * sharp one seconds later). Plain pictures (wide cards, collections) are fetched the same way.
 *
 * Works quietly in the background, two titles at a time and in a download lane of its own (what's on
 * screen always loads first), newest request first (the page you just opened goes before the rest of
 * Home), and waits while a video plays so it never takes the video's bandwidth.
 */
object PosterWarmer {
    /** One thing to get ready: a poster card's picture, or a plain picture. */
    sealed interface Ahead {
        data class Poster(val video: Video) : Ahead
        data class Picture(val url: String) : Ahead
    }

    private class Task(val key: String, val item: Ahead)

    private val lock = Any()
    private val queue = ArrayDeque<Task>()
    private val done = LinkedHashSet<String>()
    private var workers = 0
    private const val WORKERS = 2

    /** Player pages open (two can overlap while one replaces the other): nothing is downloaded meanwhile. */
    private val players = java.util.concurrent.atomic.AtomicInteger(0)
    private val paused get() = players.get() > 0
    fun playerOpened() { players.incrementAndGet() }
    fun playerClosed() { players.updateAndGet { (it - 1).coerceAtLeast(0) } }

    /** Poster cards about to be shown. */
    fun warm(videos: List<Video>) = ahead(videos.map { Ahead.Poster(it) })

    /** Plain pictures about to be shown. */
    fun prefetch(urls: List<String>) = ahead(urls.filter { it.isNotBlank() }.map { Ahead.Picture(it) })

    /** Several kinds at once, in the order they should be ready. */
    fun ahead(items: List<Ahead>) {
        if (items.isEmpty()) return
        val tasks = items.map { Task(keyOf(it), it) }
        synchronized(lock) {
            val fresh = tasks.filter { it.key !in done }.distinctBy { it.key }
            if (fresh.isEmpty()) return
            // newest first: these go before everything already waiting, in their own order
            val keys = fresh.mapTo(HashSet()) { it.key }
            queue.removeAll { it.key in keys }
            fresh.asReversed().forEach { queue.addFirst(it) }
            while (queue.size > 800) queue.removeLast()          // an endless list never piles up
            while (workers < WORKERS) { workers++; startWorker() }
        }
    }

    private fun keyOf(a: Ahead): String = when (a) {
        is Ahead.Poster -> "p:" + a.video.id + ":" + seasonOf(a.video) + ":" + PictureSettings.hdPosters
        is Ahead.Picture -> "u:" + a.url
    }

    private fun seasonOf(v: Video) = if (PictureSettings.seasonPosters && v.isEpisode) v.seasonNo else 0

    private fun startWorker() {
        CinemaApp.instance.appScope.launch {
            while (true) {
                while (paused) delay(1_000)
                // taken off the list and the worker count lowered together: nothing is ever left waiting
                val task = synchronized(lock) { queue.removeFirstOrNull() ?: run { workers--; null } } ?: return@launch
                synchronized(lock) {
                    done += task.key
                    if (done.size > 5_000) done.remove(done.first())
                }
                runCatching { prepare(task.item) }
            }
        }
    }

    private suspend fun prepare(item: Ahead) {
        val app = CinemaApp.instance
        val url = when (item) {
            is Ahead.Picture -> item.url
            is Ahead.Poster -> posterOf(item.video)
        } ?: return
        val loader = app.aheadPictures
        // already on the TV: nothing to do
        loader.diskCache?.openSnapshot(url)?.use { return }
        loader.execute(
            coil.request.ImageRequest.Builder(app).data(url)
                .size(60, 90)                                            // only to keep it: decoded tiny
                .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                .build()
        )
    }

    /** The picture a poster card will show: its sharp poster at card size (looked up now if needed), else Cinemana's. */
    private suspend fun posterOf(v: Video): String? {
        val repo = CinemaApp.instance.repo
        if (PictureSettings.hdPosters) {
            val season = seasonOf(v)
            val sharp = repo.backdrops.cachedPoster(v, season)
                ?: runCatching { repo.backdrops.poster(v, season, ahead = true) { repo.cachedInfo(v.showId) ?: repo.info(v.showId) } }.getOrNull()
            if (!sharp.isNullOrEmpty()) return repo.backdrops.cardPoster(sharp)
        }
        return v.thumb
    }
}
