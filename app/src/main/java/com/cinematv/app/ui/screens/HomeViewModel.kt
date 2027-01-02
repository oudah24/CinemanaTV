package com.cinematv.app.ui.screens

import com.cinematv.app.HomeReady
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.cinematv.app.CinemaApp
import com.cinematv.app.stopIfCancelled
import com.cinematv.app.attempt
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.Row
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

// Home's state: its rows (loaded, kept and refreshed), the highlighted title, Continue watching. Until 1.65 in
// ViewModels.kt.

private val app get() = CinemaApp.instance

class HomeViewModel : ViewModel() {
    // (a window opened again has its rows at once: kept in memory, once the cards' saved pictures are known too)
    private val _rows = MutableStateFlow<Load<List<Row>>>(
        app.repo.catalog.homeNow()?.takeIf { app.repo.backdrops.savedReady }?.let { Load.Ok(it) } ?: Load.Loading,
    )
    val rows: StateFlow<Load<List<Row>>> = _rows
    /** Recently watched: one card per show, newest first (server history merged with this TV). */
    private val _history = MutableStateFlow<List<com.cinematv.app.data.repo.WatchedItem>>(emptyList())
    val history: StateFlow<List<com.cinematv.app.data.repo.WatchedItem>> = _history
    /** "Because you watched …": (title watched, recommendations). */
    val because = MutableStateFlow<List<Pair<Video, List<Video>>>>(emptyList())
    private var becauseFor: String? = null

    /** Everything watched, one card per show (before Recently watched leaves out the hidden ones). */
    private var allHistory: List<com.cinematv.app.data.repo.WatchedItem> = emptyList()
    private var hidden: Map<String, Long> = emptyMap()
    /** Home's fresh rows didn't come (a bad connection): asked again by itself (the saved copy shows meanwhile). */
    private val retry: Retry = Retry(viewModelScope) { load(quietly = true) }
    // (everything Home's loading touches is made before it starts: see DetailsViewModel)
    private val _more = MutableStateFlow<Map<String, RowMore>>(emptyMap())
    /** What each row loaded beyond its first titles (see [RowMore]). */
    val more: StateFlow<Map<String, RowMore>> = _more
    private var moreGeneration = 0             // results of a load started before Home was reloaded are dropped
    private var lastKey: String? = null
    private var loading: kotlinx.coroutines.Job? = null
    /** Home starts over (another language or parental level), and its own copy hasn't been read for it yet. */
    private var startOver = false
    /**
     * What the top of Home shows (the highlighted card's details) and its big picture: kept here while a title's
     * page is open, so Back finds Home's top as it was, at once (the staged move's logo lands on it).
     */
    val header = androidx.compose.runtime.mutableStateOf<HeaderInfo?>(null)
    val backdrop = androidx.compose.runtime.mutableStateOf<Video?>(null)
    /**
     * The row with the highlight (its key), kept here while a page opened from Home is open: Back brings that row
     * back at the top of the rows from the very first frame (Home doesn't rely on the page's saved place for it).
     */
    var homeRow: String? = null

    init {
        load()
        viewModelScope.launch { app.repo.library.historyVersion.drop(1).collect { refreshHistory() } }
        // a title taken off Recently watched goes at once (and comes back once it's watched again)
        viewModelScope.launch { app.stores.recentHidden.collect { hidden = it; showHistory() } }
    }

    private fun showHistory() {
        _history.value = allHistory.filter { w -> hidden[w.showId]?.let { at -> w.watchedAt > at } ?: true }.take(20)
    }

    /**
     * Shows the saved copy of Home straight away, then swaps in the fresh one from Cinemana
     * (only if it actually changed, so nothing moves under the highlight for no reason).
     * With rows to show, Cinemana is asked once Home is on screen and answers the remote; not at all when it
     * sent them minutes ago (the app opened again), unless [anyway] (Home chosen in the side menu).
     * One load at a time: a newer one takes the place of the one under way (1.67: Home chosen twice asked for it all twice,
     * and rows asked for before a change of language or parental level could arrive after the new ones, over them).
     */
    fun load(reset: Boolean = false, quietly: Boolean = false, anyway: Boolean = false) {
        loading?.cancel()
        if (reset) startOver = true
        loading = viewModelScope.launch { loadNow(startOver, quietly, anyway) }
    }

    private suspend fun loadNow(reset: Boolean, quietly: Boolean, anyway: Boolean) = coroutineScope {
        if (reset || (_rows.value !is Load.Ok && !(quietly && _rows.value is Load.Err))) {
            // the saved copy of Home and the cards' saved pictures are read side by side (a moment each); the
            // first cards show their pictures at once
            val saved = async { attempt { app.repo.catalog.cachedHome() }.getOrNull() }
            attempt { app.repo.backdrops.loadSaved() }
            val cached = saved.await()
            // (what you're in the middle of is known first: its row is the top one, where the highlight lands)
            kotlinx.coroutines.withTimeoutOrNull(1_000) { app.stores.progress.first() }
            _rows.value = if (cached != null) Load.Ok(cached) else Load.Loading
        }
        startOver = false
        if (reset) dropMore { false }
        (_rows.value as? Load.Ok)?.let { shown ->
            prefetchImages(shown.data)
            if (!reset && !quietly && !anyway) HomeReady.await()
            if (!reset && !quietly && !anyway && app.repo.catalog.homeIsFresh()) { afterHome(); return@coroutineScope }
        }
        attempt { app.repo.catalog.home() }
            .onSuccess { fresh ->
                val cur = (_rows.value as? Load.Ok<List<Row>>)?.data
                if (cur == null || signature(cur) != signature(fresh)) {
                    // a row keeps the titles it loaded further along only if its own titles didn't change
                    val same = cur.orEmpty().associate { moreKey(it) to signature(listOf(it)) }
                    dropMore { k -> fresh.any { r -> moreKey(r) == k && same[k] == signature(listOf(r)) } }
                    // (a row that came the same stays the same one: its cards aren't made again)
                    _rows.value = Load.Ok(withContext(Dispatchers.Default) { keepSame(cur.orEmpty(), fresh) })
                }
                prefetchImages(fresh)
                retry.worked()
            }
            .onFailure {
                if (_rows.value !is Load.Ok) _rows.value = Load.Err(it.friendly())
                retry.failed()
            }
        afterHome()
    }

    private fun afterHome() {
        refreshHistory()
        // new season / new episode alerts (cheap: at most every 6 hours per show)
        app.appScope.launch { attempt { app.repo.subscriptions.checkNewEpisodes() } }
    }

    // ---------------- Home rows that load the rest of their category ----------------

    /** The titles a Home row has loaded beyond its first ones, as the highlight neared its end. */
    data class RowMore(
        val items: List<Video> = emptyList(),
        val nextPage: Int = 0,
        val complete: Boolean = false,
        val loading: Boolean = false,
        val retryAt: Long = 0L,                 // after a failed try: not before this time
        val fails: Int = 0,                     // failed tries in a row (after three the row stops asking)
    )

    fun moreKey(r: Row) = r.id + "|" + r.title

    /** A row that can load more of its category (the others hold everything already). */
    fun pages(r: Row) = r.pageable && r.id.isNotBlank() && r.collections == null && !r.wide

    /** Forgets what rows loaded further along, except for the rows [keep] names (a load under way is dropped). */
    private fun dropMore(keep: (String) -> Boolean) {
        moreGeneration++
        _more.value = _more.value.filterKeys(keep).mapValues { it.value.copy(loading = false) }
    }

    /**
     * Loads the next titles of row [r] (Cinemana's own pages of that category, 12 at a time). A page
     * may repeat titles the row already has: up to three pages are read until something new turns up.
     * An empty page means the category is complete (the row then goes round). A failed try leaves it
     * incomplete and is tried again a little later; after three failures in a row the row makes do
     * with what it has.
     */
    fun loadMore(r: Row) {
        if (!pages(r)) return
        val key = moreKey(r)
        val cur = _more.value[key] ?: RowMore()
        if (cur.complete || cur.loading || System.currentTimeMillis() < cur.retryAt) return
        _more.update { it + (key to cur.copy(loading = true)) }
        val gen = moreGeneration
        viewModelScope.launch {
            val known = HashSet<String>().apply { r.items.forEach { add(it.id) }; cur.items.forEach { add(it.id) } }
            val added = ArrayList<Video>()
            var page = cur.nextPage
            var complete = false
            var failed = false
            try {
                var tries = 0
                while (added.isEmpty() && !complete && tries < 3) {
                    tries++
                    val list = app.repo.catalog.rowPage(r.id, page)
                    if (list.isEmpty()) complete = true
                    else { page++; list.forEach { v -> if (known.add(v.id)) added += v } }
                }
            } catch (e: Exception) {
                stopIfCancelled()
                failed = true
            }
            if (gen != moreGeneration) return@launch
            _more.update { m ->
                val now = m[key] ?: RowMore()
                val fails = if (failed) now.fails + 1 else 0
                m + (key to now.copy(
                    items = now.items + added, nextPage = page, complete = complete || fails >= 3, loading = false,
                    retryAt = if (failed) System.currentTimeMillis() + 8_000 else 0L, fails = fails,
                ))
            }
            if (added.isNotEmpty()) com.cinematv.app.ui.components.PosterWarmer.warm(added)
        }
    }

    /**
     * Home chosen again in the side menu: everything loads fresh (the rows as Cinemana has them now,
     * holding only their first titles again; what's on screen stays until the fresh rows arrive).
     */
    fun refresh() {
        dropMore { false }
        load(anyway = true)
    }

    private fun signature(rows: List<Row>) = rows.joinToString("|") { r ->
        r.id + ":" + r.title + ":" + r.items.joinToString(",") { it.id } + ":" + r.collections?.joinToString(",") { it.id.orEmpty() }.orEmpty()
    }

    /**
     * Gets every row's pictures ready in the background (PosterWarmer), so scrolling Home shows each
     * card's real look at once: the first cards of every row first, top row first, then the rest.
     */
    private fun prefetchImages(rows: List<Row>) {
        fun pictures(r: Row, from: Int, to: Int): List<com.cinematv.app.ui.components.PosterWarmer.Ahead> = when {
            r.collections != null -> r.collections.drop(from).take(to - from).mapNotNull { c ->
                com.cinematv.app.ui.components.collectionPictures(c).firstOrNull()?.let { com.cinematv.app.ui.components.PosterWarmer.Ahead.Picture(it) }
            }
            else -> r.items.drop(from).take(to - from).map { com.cinematv.app.ui.components.PosterWarmer.Ahead.Card(it) }
        }
        com.cinematv.app.ui.components.PosterWarmer.ahead(
            rows.flatMap { pictures(it, 0, 8) } + rows.flatMap { pictures(it, 8, Int.MAX_VALUE) }, soon = 0,     // (the rows in sight ask for theirs: MediaRow)
        )
    }

    fun onSettings(key: String) {
        val prev = lastKey
        lastKey = key
        if (prev != null && prev != key) load(reset = true)
    }

    fun refreshHistory() = viewModelScope.launch {
        // (hundreds of titles put in order: away from the screen's own thread)
        allHistory = attempt { withContext(Dispatchers.Default) { app.repo.library.groupByShow(app.repo.library.watchHistory()) } }.getOrDefault(allHistory)
        showHistory()
        // Recommendations follow the two most recent titles; only rebuilt when those change.
        val head = _history.value.take(3).joinToString(",") { it.showId }
        if (head.isNotBlank() && head != becauseFor) {
            becauseFor = head
            val recs = attempt { withContext(Dispatchers.Default) { app.repo.recommendations.becauseYouWatched(_history.value) } }.getOrDefault(emptyList())
            because.value = recs
        }
    }
}

/** [fresh], each row that is just as it was in [shown] being that very one (so what shows it has nothing to do again). */
internal fun keepSame(shown: List<Row>, fresh: List<Row>): List<Row> {
    val was = shown.associateBy { it.id to it.title }
    return fresh.map { r -> was[r.id to r.title]?.takeIf { it == r } ?: r }
}
