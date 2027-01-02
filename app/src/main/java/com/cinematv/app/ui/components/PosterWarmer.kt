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
 * Works quietly in the background, in a download lane of its own, and waits while a video plays so it never takes the
 * video's bandwidth, while the highlight moves, and while pictures for what's on screen load ([PictureLoads.busy]).
 * In this order (1.67, [AheadQueue]): the cards the highlight is going to ([coming]: the latest wish only, a row passed is
 * forgotten); what a page or row just shown has in sight, newest first, two titles at a time; and the rest of it, one at
 * a time, only once you've rested a while. (Until then everything was one line, and resting on a card started on
 * hundreds of titles.)
 */
object PosterWarmer {
    /** One thing to get ready: a title's card, or a plain picture. */
    sealed interface Ahead {
        /** [cardLogo]: the card shows the title's logo on another picture (Continue watching's episodes). */
        data class Card(val video: Video, val cardLogo: Boolean = false) : Ahead
        data class Picture(val url: String) : Ahead
    }

    private val lock = Any()
    private val queue = AheadQueue<Ahead>()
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

    /** Titles' cards about to be shown ([cardLogos]: see [Ahead.Card]), the first [soon] of the new ones before the rest. */
    fun warm(videos: List<Video>, cardLogos: Boolean = false, soon: Int = CARDS_IN_SIGHT + 1) = ahead(videos.map { Ahead.Card(it, cardLogos) }, soon)

    /** Plain pictures about to be shown. */
    fun prefetch(urls: List<String>) = ahead(urls.filter { it.isNotBlank() }.map { Ahead.Picture(it) })

    /** Several kinds at once, in the order they should be ready. */
    fun ahead(items: List<Ahead>, soon: Int = CARDS_IN_SIGHT + 1) = synchronized(lock) {
        queue.add(items.map { keyOf(it) to it }, soon)
        startWorkers()
    }

    /** The cards the highlight is going to, the nearest first: instead of those it was going to before. */
    fun coming(videos: List<Video>) = synchronized(lock) {
        queue.coming(videos.map { v -> Ahead.Card(v).let { keyOf(it) to it } })
        startWorkers()
    }

    private fun startWorkers() { while (workers < WORKERS && !queue.isEmpty) { workers++; startWorker() } }

    private fun keyOf(a: Ahead): String = when (a) {
        is Ahead.Card -> "c:" + a.video.showId + ":" + a.cardLogo + ":" + PictureSettings.hdPosters + ":" + PictureSettings.arabicTitles + ":" + TitleReader.on
        is Ahead.Picture -> "u:" + a.url
    }

    /**
     * Waits for a moment to ask about pictures no one is waiting for: Home ready, no video, the app on screen; scrolling
     * ends, and pictures on screen come first, for a few seconds at most.
     */
    suspend fun quietMoment() {
        com.cinematv.app.HomeReady.await()
        var waited = 0
        while (paused || Quiet.hidden || ((Quiet.busy || PictureLoads.busy) && waited < SCREEN_FIRST_MS)) {
            if (Quiet.hidden) { Quiet.untilShown(); continue }
            val step = if (paused) 1_000 else 150
            delay(step.toLong()); waited += step
        }
    }

    private fun startWorker() {
        CinemaApp.instance.appScope.launch {
            com.cinematv.app.HomeReady.await()               // (the app opening: what's in sight comes first)
            while (true) {
                // nothing while a video plays; scrolling, pictures on screen and the app in the background come first
                var waited = 0
                while (paused || Quiet.busy || (PictureLoads.busy && waited < SCREEN_FIRST_MS)) {
                    if (Quiet.hidden) { Quiet.untilShown(); continue }
                    val step = if (paused) 1_000 else 150
                    delay(step.toLong()); waited += step
                }
                // taken off the list and the worker count lowered together: nothing is ever left waiting
                var later = false
                val task = synchronized(lock) {
                    val rested = Quiet.restedMs() >= REST_MS
                    val next = queue.next(rested && laterNow == 0)
                    later = next?.second == true
                    if (later) laterNow++
                    // (one is enough to wait for the rest's turn)
                    if (next == null && (queue.isEmpty || workers > 1)) { workers--; return@launch }
                    next?.first
                }
                if (task == null) { delay(500); continue }
                try { attempt { prepare(task, later) } } finally { if (later) synchronized(lock) { laterNow-- } }
            }
        }
    }

    /** How many of "the rest" are being made ready now (lock): one at most. */
    private var laterNow = 0
    /** How long you've rested before "the rest" gets its turn (ms). */
    private const val REST_MS = 2_500L
    /** Waiting for pictures on screen that don't come (a server not answering) ends after this (ms). */
    private const val SCREEN_FIRST_MS = 4_000

    private suspend fun prepare(item: Ahead, later: Boolean) {
        val app = CinemaApp.instance
        val urls = when (item) {
            is Ahead.Picture -> listOf(item.url)
            is Ahead.Card -> picturesOf(item.video, item.cardLogo)
        }
        for (url in urls) {
            // (the rest of a page gives way in the middle of a title too)
            while (later && Quiet.busy) delay(150)
            PictureLoads.keep(app.aheadPictures, app, url)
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
        val art = attempt { repo.backdrops.cards.cardArt(v, ahead = true) { repo.catalog.cachedInfo(v.showId) ?: repo.catalog.info(v.showId) } }.getOrNull()
            ?: return cinemana
        val arabic = PictureSettings.arabicTitles || repo.backdrops.languages.isArabicVersion(v)
        val ownArabic = repo.backdrops.languages.isArabicOriginal(v)
        // the text reader reads the pictures the card may show first, so the card has its final look at once
        val answers = TitleReader.answers()
        // (cards with the logo small in the top corner never use a picture with the title written on it)
        var decision = art.decide(arabic, answers, plainOnly = cardLogo, ownArabic = ownArabic, low = TitleReader::lowWriting)
        for (step in 0 until com.cinematv.app.data.repo.CardArt.READS) {
            val next = decision.next ?: break
            kotlinx.coroutines.withTimeoutOrNull(12_000) { TitleReader.read(next, TitleReader.namesOf(v, art)) } ?: break
            decision = art.decide(arabic, answers, plainOnly = cardLogo, ownArabic = ownArabic, low = TitleReader::lowWriting)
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

/**
 * What's to be made ready, in three lines: the cards the highlight is going to (each new wish replaces the last), what's
 * in sight on a page just shown (newest first), and the rest (newest first too). Nothing is given twice, except a wish
 * let go before its turn.
 */
internal class AheadQueue<T>(private val most: Int = 800, private val remembered: Int = 5_000) {
    private class Task<T>(val key: String, val item: T)
    private var coming = ArrayDeque<Task<T>>()
    private val soon = ArrayDeque<Task<T>>()
    private val later = ArrayDeque<Task<T>>()
    private val done = LinkedHashSet<String>()

    val isEmpty: Boolean get() = coming.isEmpty() && soon.isEmpty() && later.isEmpty()

    /** [items], the first [first] of those not yet done before all that waits, the rest before the other rest. */
    fun add(items: List<Pair<String, T>>, first: Int) {
        val fresh = items.filter { it.first !in done }.distinctBy { it.first }.map { Task(it.first, it.second) }
        if (fresh.isEmpty()) return
        val (near, far) = fresh.take(first) to fresh.drop(first)
        val nearKeys = near.mapTo(HashSet()) { it.key }
        // (one already in the nearer line stays there)
        val waiting = soon.mapTo(HashSet()) { it.key }
        val farNew = far.filter { it.key !in waiting }
        val farKeys = farNew.mapTo(HashSet()) { it.key }
        soon.removeAll { it.key in nearKeys }
        later.removeAll { it.key in nearKeys || it.key in farKeys }
        near.asReversed().forEach { soon.addFirst(it) }
        farNew.asReversed().forEach { later.addFirst(it) }
        // (an endless list never piles up)
        while (soon.size > most) soon.removeLast()
        while (later.size > most) later.removeLast()
    }

    fun coming(items: List<Pair<String, T>>) {
        coming = ArrayDeque(items.filter { it.first !in done }.distinctBy { it.first }.map { Task(it.first, it.second) })
    }

    /** The next one, and whether it's of the rest (given only when [rested]); null: nothing for now. */
    fun next(rested: Boolean): Pair<T, Boolean>? {
        val ofRest = coming.isEmpty() && soon.isEmpty()
        val task = coming.removeFirstOrNull() ?: soon.removeFirstOrNull() ?: (if (rested) later.removeFirstOrNull() else null) ?: return null
        if (!ofRest) { soon.removeAll { it.key == task.key }; later.removeAll { it.key == task.key } }
        done += task.key
        if (done.size > remembered) done.remove(done.first())
        return task.item to ofRest
    }
}
