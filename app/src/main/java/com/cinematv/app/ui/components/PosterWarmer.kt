package com.cinematv.app.ui.components

import com.cinematv.app.attempt

import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ArtKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gets cards' pictures ready before they're on screen. For the titles a page or row is about to
 * show, it finds their wide card pictures (TMDB, Settings → Pictures: see [BannerArt]) and downloads
 * the ones the card shows (its picture, its logo) into the TV's copies, so a card shows its real look
 * at once; and the title's big logo, so the top of Home (and the title's page) shows it at once when
 * the card is highlighted, instead of its name first. Plain pictures (collections) are fetched the
 * same way.
 *
 * Works quietly in the background, two titles at a time and in a download lane of its own (what's on
 * screen always loads first), newest request first (the page you just opened goes before the rest of
 * Home), and waits while a video plays so it never takes the video's bandwidth.
 */
object PosterWarmer {
    /** One thing to get ready: a title's card, or a plain picture. */
    sealed interface Ahead {
        /** [cardLogo]: the card shows the title's logo on another picture (Continue watching's episodes). */
        data class Card(val video: Video, val cardLogo: Boolean = false) : Ahead
        data class Picture(val url: String) : Ahead
    }

    private class Task(val key: String, val item: Ahead)

    private val lock = Any()
    private val queue = ArrayDeque<Task>()
    private val done = LinkedHashSet<String>()
    private var workers = 0
    /** At once (one on a TV short of memory). */
    private val WORKERS = if (CinemaApp.instance.lowMemory) 1 else 2

    /** Player pages open (two can overlap while one replaces the other): nothing is downloaded meanwhile. */
    private val players = java.util.concurrent.atomic.AtomicInteger(0)
    private val paused get() = players.get() > 0
    /** A video is playing (other background work waits too: the text reader). */
    val playerOpen: Boolean get() = paused
    fun playerOpened() { players.incrementAndGet() }
    fun playerClosed() { players.updateAndGet { (it - 1).coerceAtLeast(0) } }

    /** Titles' cards about to be shown ([cardLogos]: see [Ahead.Card]). */
    fun warm(videos: List<Video>, cardLogos: Boolean = false) = ahead(videos.map { Ahead.Card(it, cardLogos) })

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
        is Ahead.Card -> "c:" + a.video.showId + ":" + a.cardLogo + ":" + PictureSettings.hdPosters + ":" + PictureSettings.arabicTitles + ":" + TitleReader.on
        is Ahead.Picture -> "u:" + a.url
    }

    private fun startWorker() {
        CinemaApp.instance.appScope.launch {
            com.cinematv.app.HomeReady.await()               // (the app opening: what's in sight comes first)
            while (true) {
                // nothing while a video plays; scrolling and the app in the background wait too
                while (paused || Quiet.busy) delay(if (paused || Quiet.hidden) 1_000 else 150)
                // taken off the list and the worker count lowered together: nothing is ever left waiting
                val task = synchronized(lock) { queue.removeFirstOrNull() ?: run { workers--; null } } ?: return@launch
                synchronized(lock) {
                    done += task.key
                    if (done.size > 5_000) done.remove(done.first())
                }
                attempt { prepare(task.item) }
            }
        }
    }

    // (the disk cache is looked at directly: what's already on the TV isn't fetched again)
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    private suspend fun prepare(item: Ahead) {
        val app = CinemaApp.instance
        val urls = when (item) {
            is Ahead.Picture -> listOf(item.url)
            is Ahead.Card -> picturesOf(item.video, item.cardLogo)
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

    /**
     * The pictures a title's card will show (looked up now if needed), then its big logo for the top of
     * the page; Cinemana's poster without them.
     */
    private suspend fun picturesOf(v: Video, cardLogo: Boolean): List<String> {
        val repo = CinemaApp.instance.repo
        val cinemana = listOfNotNull(v.thumb)
        if (!PictureSettings.hdPosters) return cinemana
        val art = repo.backdrops.cards.cachedArt(v)
            ?: attempt { repo.backdrops.cards.cardArt(v, ahead = true) { repo.catalog.cachedInfo(v.showId) ?: repo.catalog.info(v.showId) } }.getOrNull()
            ?: return cinemana
        val arabic = PictureSettings.arabicTitles || repo.backdrops.languages.isArabicVersion(v)
        val ownArabic = repo.backdrops.languages.isArabicOriginal(v)
        // the text reader reads the pictures the card may show first, so the card has its final look at once
        val answers = TitleReader.answers()
        // (cards with the logo small in the top corner never use a picture with the title written on it)
        var decision = art.decide(arabic, answers, plainOnly = cardLogo, ownArabic = ownArabic)
        for (step in 0 until 4) {
            val next = decision.next ?: break
            kotlinx.coroutines.withTimeoutOrNull(12_000) { TitleReader.read(next, TitleReader.namesOf(v, art)) } ?: break
            decision = art.decide(arabic, answers, plainOnly = cardLogo, ownArabic = ownArabic)
        }
        val pick = decision.pick
        val card = when (pick.kind) {
            ArtKind.LOGO -> listOf(pick.picture, pick.logo)
            ArtKind.POSTER -> listOfNotNull(pick.picture.takeIf { it.isNotEmpty() }).ifEmpty { cinemana }
            else -> listOf(pick.picture)
        }
        val smallLogo = if (cardLogo) (if (arabic) art.logoAr.ifEmpty { art.logo } else art.logo) else ""
        return (card + smallLogo + art.bigLogo(arabic)).filter { it.isNotEmpty() }.distinct()
    }
}
