package com.cinematv.app.ui.components

import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ArtKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gets cards' pictures ready before they're on screen. For the titles a page or row is about to
 * show, it finds their wide card pictures (TMDB, Settings → Pictures: see [BannerArt]) and downloads
 * the ones the card shows (its picture, its logo) into the TV's copies, so a card shows its real look
 * at once. Plain pictures (collections) are fetched the same way.
 *
 * Works quietly in the background, two titles at a time and in a download lane of its own (what's on
 * screen always loads first), newest request first (the page you just opened goes before the rest of
 * Home), and waits while a video plays so it never takes the video's bandwidth.
 */
object PosterWarmer {
    /** One thing to get ready: a title's card, or a plain picture. */
    sealed interface Ahead {
        data class Card(val video: Video) : Ahead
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

    /** Titles' cards about to be shown. */
    fun warm(videos: List<Video>) = ahead(videos.map { Ahead.Card(it) })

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
        is Ahead.Card -> "c:" + a.video.showId + ":" + a.video.id + ":" + PictureSettings.hdPosters + ":" + PictureSettings.arabicTitles
        is Ahead.Picture -> "u:" + a.url
    }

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
        val urls = when (item) {
            is Ahead.Picture -> listOf(item.url)
            is Ahead.Card -> picturesOf(item.video)
        }
        val loader = app.aheadPictures
        for (url in urls) {
            // already on the TV: nothing to do
            if (loader.diskCache?.openSnapshot(url)?.use { true } == true) continue
            loader.execute(
                coil.request.ImageRequest.Builder(app).data(url)
                    .size(60, 60)                                            // only to keep it: decoded tiny
                    .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                    .build()
            )
        }
    }

    /** The pictures a title's card will show (looked up now if needed); Cinemana's poster without them. */
    private suspend fun picturesOf(v: Video): List<String> {
        val repo = CinemaApp.instance.repo
        val cinemana = listOfNotNull(v.thumb)
        if (!PictureSettings.hdPosters) return cinemana
        val art = repo.backdrops.cachedArt(v)
            ?: runCatching { repo.backdrops.cardArt(v, ahead = true) { repo.cachedInfo(v.showId) ?: repo.info(v.showId) } }.getOrNull()
            ?: return cinemana
        val pick = art.pick(PictureSettings.arabicTitles || repo.backdrops.isArabicVersion(v))
        return when (pick.kind) {
            ArtKind.LOGO -> listOf(pick.picture, pick.logo)
            ArtKind.POSTER -> listOfNotNull(pick.picture.takeIf { it.isNotEmpty() }).ifEmpty { cinemana }
            else -> listOf(pick.picture)
        }
    }
}
