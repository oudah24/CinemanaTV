package com.cinematv.app.ui.screens

import com.cinematv.app.stopIfCancelled

import com.cinematv.app.attempt
import com.cinematv.app.emptyAnswer
import com.cinematv.app.LoadFailed
import com.cinematv.app.reasonLine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Category
import com.cinematv.app.data.model.SortOption
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.Row
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** Details route argument for a show, carrying the last watched episode when known. */
fun showWithHint(showId: String, lastEpisode: String?): String =
    if (lastEpisode.isNullOrBlank() || lastEpisode == showId) showId else "$showId?last=$lastEpisode"


sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val data: T) : Load<T>
    data class Err(val message: String) : Load<Nothing>
}

/**
 * What went wrong, in plain words and in the app's language; when it helps to report it, what failed on a second line
 * (the screens show it smaller, under the message: see [com.cinematv.app.ui.components.EmptyState]).
 */
internal fun Throwable.friendly(): String = when (this) {
    is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException ->
        com.cinematv.app.ui.t("No connection to Cinemana. Check your internet (Cinemana is only reachable on supported Iraqi networks).")
    is java.net.SocketTimeoutException -> com.cinematv.app.ui.t("Cinemana took too long to respond. Try again.")
    is retrofit2.HttpException -> com.cinematv.app.ui.t("Cinemana isn't answering right now. Try again in a moment.") + " (\u2066${code()}\u2069)"
    // Cinemana answered, with nothing in it: its own trouble, not the connection (24 Dec: a title opened from a person's
    // page, Cinemana's entry for it; the same title found by search opened)
    is java.io.IOException -> (if (emptyAnswer(this)) com.cinematv.app.ui.t("Cinemana sent an empty answer. Try again in a moment.")
        else com.cinematv.app.ui.t("Can't reach Cinemana. Check the connection and try again.")) + "\n" + reasonLine(this)
    // the app's own messages (wrong password, nothing loaded…) are already written for people
    is IllegalStateException -> message?.takeIf { it.isNotBlank() } ?: com.cinematv.app.ui.t("Something went wrong")
    else -> com.cinematv.app.ui.t("Something went wrong")
}

private val app get() = CinemaApp.instance

class AppStateViewModel : ViewModel() {
    val settings: StateFlow<AppSettings> = app.stores.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val progress: StateFlow<Map<String, ProgressEntry>> = app.stores.progress.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val session = app.stores.session.stateIn(viewModelScope, SharingStarted.Eagerly, app.stores.cachedSession)
    val seriesWatch = app.stores.seriesWatch.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun update(t: (AppSettings) -> AppSettings) = viewModelScope.launch { app.stores.updateSettings(t) }
    fun logout(done: () -> Unit) = viewModelScope.launch { app.auth.logout(); done() }

    /** The subscribed series for Settings → Subscriptions, asked fresh from Cinemana. */
    suspend fun subscriptionList(): Load<List<Video>> = try {
        Load.Ok(app.repo.subscriptions.subscriptionList())
    } catch (e: Exception) { stopIfCancelled(); Load.Err(e.friendly()) }

    private val changingSubscription = HashSet<String>()

    /**
     * Settings → Subscriptions: subscribe to a series again or leave it. Finishes even if you leave the
     * page at once; a second press while Cinemana is still answering the first is ignored.
     */
    fun setSubscribed(showId: String, on: Boolean) {
        if (!changingSubscription.add(showId)) return
        viewModelScope.launch {
            try {
                val ok = app.repo.subscriptions.setSubscribed(showId, on)
                com.cinematv.app.ui.components.Toaster.show(
                    when {
                        !ok -> com.cinematv.app.ui.t("Couldn't change the subscription. Try again.")
                        on -> com.cinematv.app.ui.t("Subscribed to new episodes")
                        else -> com.cinematv.app.ui.t("Subscription cancelled")
                    },
                )
            } finally { changingSubscription.remove(showId) }
        }
    }
}

class HomeViewModel : ViewModel() {
    private val _rows = MutableStateFlow<Load<List<Row>>>(Load.Loading)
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
     */
    fun load(reset: Boolean = false, quietly: Boolean = false) = viewModelScope.launch {
        if (reset || (_rows.value !is Load.Ok && !(quietly && _rows.value is Load.Err))) {
            // the saved copy of Home and the cards' saved pictures are read side by side (a moment each); the
            // first cards show their pictures at once
            val saved = async { attempt { app.repo.catalog.cachedHome() }.getOrNull() }
            attempt { app.repo.backdrops.loadSaved() }
            val cached = saved.await()
            _rows.value = if (cached != null) Load.Ok(cached) else Load.Loading
            cached?.let { prefetchImages(it) }
        }
        if (reset) dropMore { false }
        attempt { app.repo.catalog.home() }
            .onSuccess { fresh ->
                val cur = (_rows.value as? Load.Ok<List<Row>>)?.data
                if (cur == null || signature(cur) != signature(fresh)) {
                    // a row keeps the titles it loaded further along only if its own titles didn't change
                    val same = cur.orEmpty().associate { moreKey(it) to signature(listOf(it)) }
                    dropMore { k -> fresh.any { r -> moreKey(r) == k && same[k] == signature(listOf(r)) } }
                    _rows.value = Load.Ok(fresh)
                }
                prefetchImages(fresh)
                retry.worked()
            }
            .onFailure {
                if (_rows.value !is Load.Ok) _rows.value = Load.Err(it.friendly())
                retry.failed()
            }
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
        load()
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
            rows.flatMap { pictures(it, 0, 8) } + rows.flatMap { pictures(it, 8, Int.MAX_VALUE) }
        )
    }

    fun onSettings(key: String) {
        val prev = lastKey
        lastKey = key
        if (prev != null && prev != key) load(reset = true)
    }

    fun refreshHistory() = viewModelScope.launch {
        allHistory = attempt { app.repo.library.groupByShow(app.repo.library.watchHistory()) }.getOrDefault(allHistory)
        showHistory()
        // Recommendations follow the two most recent titles; only rebuilt when those change.
        val head = _history.value.take(3).joinToString(",") { it.showId }
        if (head.isNotBlank() && head != becauseFor) {
            becauseFor = head
            val recs = attempt { app.repo.recommendations.becauseYouWatched(_history.value) }.getOrDefault(emptyList())
            because.value = recs
        }
    }
}

/**
 * Tries something again after it failed (a bad connection): a few seconds later, a little longer each time
 * (a few times), and at once when the TV's connection comes back. [again] runs on the main thread.
 */
class Retry(private val scope: kotlinx.coroutines.CoroutineScope, private val again: () -> Unit) {
    private var tries = 0
    private var job: Job? = null

    init {
        scope.launch { com.cinematv.app.data.repo.Connection.back.collect { if (tries > 0) { job?.cancel(); again() } } }
    }

    fun failed() {
        tries++
        job?.cancel()
        if (tries > 8) return                  // then only when the connection comes back (or you ask)
        job = scope.launch { kotlinx.coroutines.delay(minOf(30_000L, 3_000L shl (tries - 1).coerceAtMost(4))); again() }
    }

    fun worked() { tries = 0; job?.cancel(); job = null }
}

/**
 * Generic endless list used by grids (browse, "see all", user lists, search). A page that fails to load (a bad
 * connection) never ends the list: it's asked again by itself ([Retry]), and when the grid nears its end.
 */
class PagedViewModel(private val loader: suspend (page: Int) -> List<Video>, private val firstPage: Int = 1) : ViewModel() {
    private val _items = MutableStateFlow<List<Video>>(emptyList())
    val items: StateFlow<List<Video>> = _items
    private val _state = MutableStateFlow<Load<Unit>>(Load.Loading)
    val state: StateFlow<Load<Unit>> = _state
    private var page = firstPage
    private var end = false
    private var job: Job? = null
    private var generation = 0   // results from an older (cancelled) load are ignored
    /** True while a new order / filter is loading (the old cards stay on screen meanwhile). */
    val refreshing = MutableStateFlow(false)
    /** Goes up each time the list is replaced by a new order / filter (the grid then scrolls to the top). */
    val replaced = MutableStateFlow(0)
    /** A reload failed (the cards on screen are the older list): it's the reload that's tried again. */
    private var reloadFailed = false
    private val retry: Retry = Retry(viewModelScope) { if (reloadFailed || _items.value.isEmpty()) reload(quietly = true) else loadMore() }

    init { loadMore() }

    /** Tests only (the screens' pictures): [items] as if loaded, nothing more to load. */
    internal fun seedForTests(items: List<Video>) {
        generation++; job?.cancel(); job = null; end = true
        _items.value = items; _state.value = Load.Ok(Unit)
    }

    fun loadMore() {
        if (end || job?.isActive == true) return
        if (reloadFailed) { reload(); return }
        val gen = generation
        job = viewModelScope.launch {
            try {
                val list = loader(page)
                if (gen != generation) return@launch
                val known = _items.value.map { it.id }.toHashSet()
                val fresh = list.filter { !it.nb.isNullOrBlank() && it.id !in known }
                if (fresh.isEmpty()) end = true
                _items.value = _items.value + fresh
                page++
                _state.value = Load.Ok(Unit)
                retry.worked()
            } catch (e: Exception) {
                stopIfCancelled()
                if (gen != generation) return@launch
                if (_items.value.isEmpty()) _state.value = Load.Err(e.friendly())
                retry.failed()
            }
        }
    }

    /**
     * Reload while keeping what's on screen until fresh data arrives (no flash of "empty", and the
     * highlight never loses its place). [newOrder]: a different sort / filter, so the grid goes back
     * to the top when the new list arrives.
     */
    fun reload(newOrder: Boolean = false, quietly: Boolean = false) {
        generation++
        job?.cancel(); job = null
        page = firstPage; end = false
        // (tried again by itself: the message stays until the list comes)
        if (_items.value.isEmpty() && !(quietly && _state.value is Load.Err)) _state.value = Load.Loading
        if (newOrder) refreshing.value = true
        val gen = generation
        job = viewModelScope.launch {
            try {
                val list = loader(page)
                if (gen != generation) return@launch
                _items.value = list.filter { !it.nb.isNullOrBlank() }.distinctBy { it.id }
                end = _items.value.isEmpty()
                page++
                _state.value = Load.Ok(Unit)
                if (newOrder) replaced.value++
                reloadFailed = false
                retry.worked()
            } catch (e: Exception) {
                stopIfCancelled()
                if (gen != generation) return@launch
                if (_items.value.isEmpty() || newOrder) { _items.value = emptyList(); _state.value = Load.Err(e.friendly()) }
                reloadFailed = true
                retry.failed()
            } finally {
                if (gen == generation) refreshing.value = false
            }
        }
    }

    /** A new sort / genre / filter: the old cards stay until the new ones are ready. */
    fun resetAndLoad() = reload(newOrder = true)
}

/** History: newest first; All / Movies / Series (Series = one card per show). */
class HistoryViewModel : ViewModel() {
    val filter = MutableStateFlow("all")
    private var shows: Map<String, String> = emptyMap()   // video id -> show id

    // One card per show everywhere (All and Series); movies as they are.
    val paged = PagedViewModel({ p ->
        if (p != 1) return@PagedViewModel emptyList()
        val all = app.repo.library.watchHistory()
        shows = all.associate { it.video.id to it.showId }
        when (filter.value) {
            "movies" -> all.filter { !it.video.isSeries && !it.video.isEpisode }
            "series" -> app.repo.library.groupByShow(all.filter { it.video.isSeries || it.video.isEpisode })
            else -> app.repo.library.groupByShow(all)
        }.map { it.video }
    })

    fun showIdOf(videoId: String): String = shows[videoId] ?: videoId

    init {
        // A fresh copy of the history arrived in the background: update quietly (what's on screen stays).
        viewModelScope.launch {
            app.repo.library.historyVersion.drop(1).collect { paged.reload() }
        }
    }

    /** Page to open for a History card: the show, already knowing the last episode watched. */
    fun detailsFor(videoId: String): String = showWithHint(showIdOf(videoId), videoId)

    fun setFilter(f: String) {
        if (f == filter.value) return
        filter.value = f
        paged.resetAndLoad()
    }
}

/**
 * Runs [work], showing what it has found so far with [show], on this coroutine's thread (the screen's) and only
 * while this coroutine runs. A search's finds arrive from away from the screen's thread (its matching runs there:
 * see CinemanaRepository.search); a search that's been replaced (a new letter typed) never shows what it found over
 * the new one's results, even when its last find arrives after it was replaced. When several arrive together, the
 * latest is shown.
 */
internal suspend fun <P : Any, R> showingFound(show: (P) -> Unit, work: suspend (found: (P) -> Unit) -> R): R = coroutineScope {
    val latest = MutableStateFlow<P?>(null)
    val showing = launch { latest.collect { p -> if (p != null) show(p) } }
    try { work { p -> latest.value = p } } finally { showing.cancel() }
}

class SearchViewModel : ViewModel() {
    /**
     * What the results area shows; the previous results stay on screen while new ones load. [shorter]:
     * nothing was found, but these shorter searches (the first words of it) do find something.
     */
    data class Results(
        val items: List<Video> = emptyList(), val loading: Boolean = false, val error: String? = null,
        val shorter: List<String> = emptyList(),
        val findingShorter: Boolean = false,     // nothing found: shorter searches are being tried
    )

    val query = MutableStateFlow("")
    private val _results = MutableStateFlow(Results())
    val results: StateFlow<Results> = _results
    private var job: Job? = null
    private var lastRun = ""
    // Every query is searched once (all types); Movies / Series are split locally, so nothing reloads.
    private val cache = object : LinkedHashMap<String, List<Video>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Video>>?) = size > 40
    }

    fun onQuery(q: String) {
        query.value = q
        run(debounce = true)
    }

    /** Search right away (keyboard's Search key, a recent search). */
    fun submit() = run(debounce = false)

    /** Tests only (the screens' pictures): what Cinemana finds for [query], as if it had been searched. */
    internal fun seedForTests(query: String, found: List<Video>) { cache[com.cinematv.app.ui.components.normalizeForSearch(query)] = found }

    /** Shorter searches found for a search with no results (kept like the results). */
    private val shorterFound = HashMap<String, List<String>>()
    /** A search that failed (a bad connection) is tried again by itself. */
    private val retry: Retry = Retry(viewModelScope) { if (_results.value.error != null) run(debounce = false) }

    private fun run(debounce: Boolean) {
        val q = query.value.trim()
        if (q.isBlank()) { job?.cancel(); lastRun = ""; _results.value = Results(); return }
        val key = com.cinematv.app.ui.components.normalizeForSearch(q)
        if (key == lastRun && _results.value.error == null) return
        cache[key]?.let { hit ->
            job?.cancel(); lastRun = key
            _results.value = Results(hit, shorter = if (hit.isEmpty()) shorterFound[key].orEmpty() else emptyList())
            return
        }
        job?.cancel()
        job = viewModelScope.launch {
            if (debounce) delay(300)
            lastRun = key
            _results.value = _results.value.copy(loading = true, error = null)
            try {
                val all = showingFound({ partial: List<Video> -> if (partial.isNotEmpty()) _results.value = Results(partial, loading = true) }) { found ->
                    app.repo.titleSearch.search(q, "all", onPartial = found)
                }.distinctBy { v -> v.id }
                cache[key] = all
                retry.worked()
                if (all.isNotEmpty()) { _results.value = Results(all); return@launch }
                // nothing found: say so at once, then look for shorter searches that do find something
                _results.value = Results(findingShorter = true)
                val shorter = shorterSearches(q)
                shorterFound[key] = shorter
                _results.value = Results(shorter = shorter)
            } catch (e: Exception) {
                stopIfCancelled()
                lastRun = ""
                _results.value = Results(_results.value.items, error = e.friendly())
                retry.failed()
            }
        }
    }

    /**
     * For a search that found nothing: its first words, ever fewer of them ("mobile suit gundam 08th ms
     * team" → "mobile suit gundam"), the first two that find something. At most four are tried.
     */
    private suspend fun shorterSearches(q: String): List<String> {
        val words = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        val out = ArrayList<String>()
        var n = words.size - 1
        var tries = 0
        while (n >= 1 && out.size < 2 && tries < 4) {
            val shorter = words.take(n).joinToString(" ")
            n--
            if (shorter.length < 2) continue
            tries++
            val k = com.cinematv.app.ui.components.normalizeForSearch(shorter)
            val hits = cache[k] ?: attempt { app.repo.titleSearch.search(shorter, "all", wordsToo = false).distinctBy { it.id } }
                .getOrNull()?.also { if (it.isNotEmpty()) cache[k] = it } ?: continue
            if (hits.isNotEmpty()) out += shorter
        }
        return out
    }
}

class BrowseViewModel(val kind: String) : ViewModel() {
    val categories = MutableStateFlow<List<Category>>(emptyList())
    val selected = MutableStateFlow("0")
    val sort = MutableStateFlow(SortOption.ADDED)
    /** "" every language, "9" titles in Arabic (Arabic-dubbed copies and Arabic titles). */
    val lang = MutableStateFlow("")
    /** With a language chosen, Cinemana's pages are read one after another here (some don't filter themselves). */
    private var serverPage = 0
    val paged = PagedViewModel({ p -> load(p) }, firstPage = 0)

    private suspend fun load(p: Int): List<Video> {
        val l = lang.value
        if (l.isEmpty()) return app.repo.catalog.browse(kind, selected.value, p, sort.value)
        if (p == 0) serverPage = 0
        // enough titles in that language for a good part of a screen, or the end of the list
        val out = ArrayList<Video>()
        var asked = 0
        while (out.size < 12 && asked < 8) {
            val raw = app.repo.catalog.browse(kind, selected.value, serverPage, sort.value, lang = l)
            serverPage++; asked++
            if (raw.isEmpty()) break
            out += raw.filter { it.isArabicAudio }
        }
        return out
    }

    fun setLang(l: String) {
        if (l == lang.value) return
        lang.value = l
        paged.resetAndLoad()
    }

    fun setSort(s: SortOption) {
        if (s == sort.value) return
        sort.value = s
        paged.resetAndLoad()
    }

    init { viewModelScope.launch { categories.value = app.repo.catalog.categories() } }

    fun select(cat: String) {
        if (cat == selected.value) return
        selected.value = cat
        paged.resetAndLoad()
    }
}

data class DetailsState(
    val video: Video,                       // the show (or movie) being displayed
    val episodes: List<Video> = emptyList(),
    val inMyList: Boolean = false,
    val favorite: Boolean = false,
    val focusEpisodeId: String? = null,     // set when the user opened a specific episode (e.g. from History)
    val watchedIds: Set<String> = emptySet(),
    val watchedEpisodes: Set<String> = emptySet(),   // "season:episode" keys of this show found in server history
    val complete: Boolean = true,           // false while only a quick preview (from cache) is shown
    val watchedLoaded: Boolean = false,     // history is known, so "Play" can point at the right episode
    val lastHint: String? = null,           // last watched episode, passed in from History / Recently watched
    val subscribed: Boolean? = null,        // a series: subscribed to its new episodes (null = not known / signed out)
    val extras: com.cinematv.app.data.repo.EpisodeExtras = com.cinematv.app.data.repo.EpisodeExtras(),   // TVmaze / TMDB names and stills
    val minutes: Map<String, Int> = emptyMap(),    // episode id -> its length in minutes (TMDB), where Cinemana gives none
) {
    /** An episode's length in seconds: Cinemana's, else as measured when it was played here, else TMDB's. 0 = not known. */
    fun lengthOf(ep: Video, progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>): Long =
        ep.durationSeconds.takeIf { it > 0 }
            ?: progress[ep.id]?.durationMs?.takeIf { it > 60_000 }?.div(1000)
            ?: minutes[ep.id]?.takeIf { it > 0 }?.times(60L)
            ?: 0L

    fun isWatchedOnServer(ep: Video): Boolean =
        ep.id in watchedIds || (ep.episodeNo > 0 && "${ep.seasonNo}:${ep.episodeNo}" in watchedEpisodes)

    /**
     * The shared rule: this TV's own record first, the Cinemana history otherwise — except the episode
     * [startedElsewhere] gives back.
     */
    fun isWatched(ep: Video, progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>): Boolean =
        ep.id != startedElsewhere(progress) && com.cinematv.app.data.repo.WatchedRule.isWatched(progress[ep.id], isWatchedOnServer(ep))

    private var elsewhereFor: Any? = null
    private var elsewhereId: String? = null

    /**
     * The furthest episode in the Cinemana history when this TV has no record of it, nor of any later
     * one. Cinemana adds an episode to the history as soon as it starts playing (on the phone or the
     * website), not when it's finished, and keeps no position: so it isn't counted as watched, and Play
     * offers it again. The ones before it stay watched.
     */
    fun startedElsewhere(progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>): String? {
        if (elsewhereFor === progress) return elsewhereId
        val i = episodes.indexOfLast { isWatchedOnServer(it) }
        val found = if (i < 0) null else {
            val ownLater = (i until episodes.size).any { k -> progress[episodes[k].id]?.let { it.durationMs > 0 } == true }
            episodes[i].id.takeIf { !ownLater }
        }
        elsewhereFor = progress; elsewhereId = found
        return found
    }
}

class DetailsViewModel(private val id: String, private val lastHint: String? = null) : ViewModel() {
    private val _state = MutableStateFlow<Load<DetailsState>>(Load.Loading)
    val state: StateFlow<Load<DetailsState>> = _state
    /** The page (or its episodes) couldn't load (a bad connection): loaded again by itself. */
    private val retry: Retry = Retry(viewModelScope) { load(quietly = true) }
    val selectedSeason = MutableStateFlow(-1)
    /** "More like this"; stays empty — row hidden — if there aren't enough good matches. */
    val similar = MutableStateFlow<List<Video>>(emptyList())
    /** The title's trailer (null: none, or not known yet); the page has a Trailer button while there is one. */
    val trailer = MutableStateFlow<com.cinematv.app.data.repo.Trailer?>(null)
    private var trailerOf: String? = null
    /**
     * Photos of the cast and crew on TMDB, matched by name: for the people Cinemana has no photo of, and for
     * those whose photo doesn't load (its link may be broken). Empty until found. (Everything the page's
     * loading touches is made before it starts: a title opened again finds its details and photos in memory
     * at once, before the rest of this model would be made — 1.38's crash.)
     */
    val castPhotos = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Their full names on TMDB (one person Cinemana lists as two is joined: joinSplitNames). */
    val castNames = MutableStateFlow<Map<String, String>>(emptyMap())
    private var castPhotosOf: String? = null

    init {
        seed(); load()
        // Episode names changed from an episode's menu: the names come again, lined up the new way
        viewModelScope.launch {
            app.repo.backdrops.episodes.episodeNamesChanged.drop(1).collect {
                val cur = (_state.value as? Load.Ok<DetailsState>)?.data ?: return@collect
                if (cur.episodes.isEmpty()) return@collect
                val show = cur.video
                _state.value = Load.Ok(cur.copy(extras = app.repo.episodeLooks.cachedEpisodeExtras(show, cur.episodes)))
                attempt { app.repo.episodeLooks.episodeExtras(show, cur.episodes) }.getOrNull()?.let { found ->
                    (_state.value as? Load.Ok<DetailsState>)?.let { now -> _state.value = Load.Ok(now.data.copy(extras = found)) }
                }
            }
        }
        // the Subscribe button follows the shared list (also while a change is on its way)
        viewModelScope.launch {
            app.repo.subscriptions.subscribedShows.collect { set ->
                val cur = (_state.value as? Load.Ok<DetailsState>)?.data ?: return@collect
                if (set != null && cur.video.isSeries) _state.value = Load.Ok(cur.copy(subscribed = cur.video.id in set))
            }
        }
        // My List / Favourite buttons follow changes made anywhere (quick options, other pages).
        for (kind in listOf(UserListKind.WATCH_LATER, UserListKind.FAVORITES)) viewModelScope.launch {
            app.repo.library.listFlow(kind).collect { list ->
                val cur = (_state.value as? Load.Ok<DetailsState>)?.data ?: return@collect
                val on = list?.any { it.id == cur.video.id } ?: return@collect
                _state.value = Load.Ok(if (kind == UserListKind.WATCH_LATER) cur.copy(inMyList = on) else cur.copy(favorite = on))
            }
        }
    }

    /** Show the page instantly from what was already loaded (e.g. while the card was highlighted). */
    private fun seed() {
        val v = app.repo.catalog.cachedInfo(app.repo.people.standInFor(id) ?: id) ?: return
        val rootId = v.rootSeries?.takeIf { it.isNotBlank() && it != "0" }
        val isEpisode = rootId != null && rootId != v.id
        val show = if (isEpisode) app.repo.catalog.cachedInfo(rootId) ?: return else v
        val series = v.isSeries || show.isSeries || isEpisode
        val eps = if (series) app.repo.catalog.cachedEpisodes(rootId ?: v.id) else emptyList()
        val loggedIn = app.stores.cachedSession != null
        val watched = if (loggedIn) app.repo.library.cachedList(UserListKind.WATCHED) else emptyList()
        findTrailer(show, series)
        val d = withLists(
            DetailsState(
                show, eps.orEmpty(), focusEpisodeId = if (isEpisode) v.id else null,
                complete = eps != null, lastHint = lastHint,
                // the episodes' lengths, when already looked up (usually while the show's card was highlighted)
                minutes = eps?.let { knownMinutes(show, it) }.orEmpty(),
            ),
            rootId, watched, app.repo.library.cachedList(UserListKind.WATCH_LATER), app.repo.library.cachedList(UserListKind.FAVORITES),
        )
        _state.value = Load.Ok(d.copy(watchedIds = d.watchedIds + app.repo.library.cachedWatchedInShow(rootId ?: v.id)))
    }

    /**
     * The title's details. An entry Cinemana answers with nothing (it still lists entries it no longer has: a person's
     * page named one of The Last Man on Earth, 24–25 Dec) opens as the same title's other entry, when there is one.
     */
    private suspend fun opened(): Video {
        app.repo.people.standInFor(id)?.let { return app.repo.catalog.info(it) }
        return try {
            app.repo.catalog.info(id)
        } catch (e: java.io.IOException) {
            if (!emptyAnswer(e)) throw e
            // when it was looked for and isn't there, the line under the message says so
            app.repo.people.standIn(id) ?: throw if (app.repo.people.isListed(id)) LoadFailed("no other copy found", e) else e
        }
    }

    fun load(quietly: Boolean = false) = viewModelScope.launch {
        // (tried again by itself: the message stays until the page comes)
        if (_state.value !is Load.Ok && !(quietly && _state.value is Load.Err)) _state.value = Load.Loading
        try {
            val v = opened()
            val rootId = v.rootSeries?.takeIf { it.isNotBlank() && it != "0" }
            val isEpisode = rootId != null && rootId != v.id
            val show = if (isEpisode) attempt { app.repo.catalog.info(rootId) }.getOrDefault(v) else v
            val series = v.isSeries || show.isSeries || isEpisode
            // episode names / stills start loading now, alongside Cinemana's own episode list
            if (series) app.repo.episodeInfo.warm(show)
            findTrailer(show, series)
            findCastPhotos(show, series)
            val prev = (_state.value as? Load.Ok<DetailsState>)?.data
            // episodes that didn't come: the ones already shown stay (else the page waits for them), asked again
            val loaded = if (series) attempt { app.repo.catalog.episodes(rootId ?: v.id) }.getOrNull() else emptyList()
            val eps = loaded ?: prev?.episodes?.takeIf { prev.video.id == show.id }.orEmpty()
            if (loaded == null) retry.failed() else retry.worked()
            val focusEp = if (isEpisode) v.id else null
            _state.value = Load.Ok(
                (prev ?: DetailsState(show)).copy(
                    video = show, episodes = eps, focusEpisodeId = focusEp, complete = loaded != null || eps.isNotEmpty(), lastHint = lastHint,
                    extras = prev?.extras?.takeIf { !it.isEmpty() } ?: app.repo.episodeLooks.cachedEpisodeExtras(show, eps),
                    minutes = prev?.minutes?.takeIf { it.isNotEmpty() } ?: knownMinutes(show, eps),
                )
            )
            // Episode names and pictures (looked up once per show, kept on the TV); the page doesn't wait for them.
            if (eps.isNotEmpty()) launch {
                val found = attempt { app.repo.episodeLooks.episodeExtras(show, eps) }.getOrNull()
                if (found != null && !found.isEmpty()) (_state.value as? Load.Ok<DetailsState>)?.let { cur ->
                    _state.value = Load.Ok(cur.data.copy(extras = found))
                }
            }
            // How long the episodes run, when Cinemana doesn't say (TMDB, by season); not waited for either.
            if (eps.any { it.durationSeconds <= 0 }) launch {
                val found = attempt { app.repo.backdrops.episodes.episodeMinutes(show, eps.map { it.seasonNo }.toSet()) }.getOrNull()
                val mins = episodeMinutes(eps, found.orEmpty())
                if (mins.isNotEmpty()) (_state.value as? Load.Ok<DetailsState>)?.let { cur ->
                    _state.value = Load.Ok(cur.data.copy(minutes = mins))
                }
            }
            // Lists come afterwards (from a recent copy when possible) so the page shows instantly.
            launch { similar.value = attempt { app.repo.recommendations.similar(show) }.getOrDefault(emptyList()) }
            val lists = kotlinx.coroutines.coroutineScope {
                val myList = async { attempt { app.repo.library.userListCached(UserListKind.WATCH_LATER, 3) }.getOrDefault(emptyList()) }
                val fav = async { attempt { app.repo.library.userListCached(UserListKind.FAVORITES, 3) }.getOrDefault(emptyList()) }
                val watched = async { attempt { app.repo.library.watchedServer() }.getOrDefault(emptyList()) }
                // a show: exactly which of its episodes Cinemana counts as watched
                val inShow = async { if (series) app.repo.library.watchedInShow(rootId ?: show.id) else emptySet() }
                val subs = async { if (series) attempt { app.repo.subscriptions.subscriptions() }.getOrNull() else null }
                Triple(myList.await(), fav.await(), watched.await()) to (inShow.await() to subs.await())
            }
            (_state.value as? Load.Ok<DetailsState>)?.let { cur ->
                val (l, extra) = lists
                val (inShow, subs) = extra
                val d = withLists(cur.data, rootId, l.third, l.first, l.second)
                _state.value = Load.Ok(d.copy(
                    watchedIds = d.watchedIds + inShow,
                    subscribed = if (series && subs != null) d.video.id in subs || show.id in subs else d.subscribed,
                ))
            }
        } catch (e: Exception) {
            stopIfCancelled()
            if (_state.value !is Load.Ok) _state.value = Load.Err(e.friendly())
            retry.failed()
        }
    }

    /** The episodes' lengths already known (no waiting). */
    private fun knownMinutes(show: Video, eps: List<Video>): Map<String, Int> =
        app.repo.backdrops.episodes.cachedMinutes(show.id)?.let { episodeMinutes(eps, it) }.orEmpty()

    private fun episodeMinutes(eps: List<Video>, byKey: Map<String, Int>): Map<String, Int> = app.repo.episodeLooks.minutesById(eps, byKey)

    private fun findCastPhotos(show: Video, series: Boolean) {
        if (castPhotosOf == show.id || runCatching { show.cast.isEmpty() }.getOrDefault(true)) return
        castPhotosOf = show.id
        viewModelScope.launch {
            val photos = attempt { app.repo.backdrops.extras.castPhotos(show, series) }.getOrNull() ?: return@launch
            if (photos.isNotEmpty()) castPhotos.value = photos
            app.repo.backdrops.extras.castNames(show.showId)?.takeIf { it.isNotEmpty() }?.let { castNames.value = it }
        }
    }

    /**
     * Looks for the title's trailer once (what's known already shows at once). A button that is on
     * screen stays: a later look that finds nothing never takes it away from under the highlight.
     */
    private fun findTrailer(show: Video, series: Boolean) {
        if (trailerOf == show.id) return
        trailerOf = show.id
        app.repo.trailers.cached(show)?.let { trailer.value = it }
        viewModelScope.launch {
            attempt { app.repo.trailers.forTitle(show, series) }.getOrNull()?.let { trailer.value = it }
        }
    }

    /** Adds My List / Favourite / watched information (any of them may still be unknown = null). */
    private fun withLists(
        d: DetailsState, rootId: String?, watchedServer: List<Video>?, myList: List<Video>?, fav: List<Video>?,
    ): DetailsState {
        val show = d.video
        val showId = show.id
        val watched = watchedServer.orEmpty()
        return d.copy(
            inMyList = myList?.any { it.id == showId } ?: d.inMyList,
            favorite = fav?.any { it.id == showId } ?: d.favorite,
            watchedIds = watched.map { it.id }.toSet(),
            // History entries from the phone/website may be different copies of the same
            // episode, so also match by this show + season + episode number.
            watchedEpisodes = watched.filter { h ->
                val hRoot = h.rootSeries?.takeIf { it.isNotBlank() && it != "0" }
                h.episodeNo > 0 && (hRoot == (rootId ?: show.id) || hRoot == show.id ||
                    (h.title(false).isNotBlank() && h.title(false) == show.title(false)))
            }.map { "${it.seasonNo}:${it.episodeNo}" }.toSet(),
            watchedLoaded = d.watchedLoaded || watchedServer != null,
        )
    }

    /** Subscribe to this series' new episodes, or stop (the official app's Subscribe). */
    fun toggleSubscription() = viewModelScope.launch {
        val cur = (_state.value as? Load.Ok<DetailsState>)?.data ?: return@launch
        val on = cur.subscribed != true
        if (app.repo.subscriptions.setSubscribed(cur.video.id, on)) {
            com.cinematv.app.ui.components.Toaster.show(
                if (on) com.cinematv.app.ui.t("Subscribed to new episodes") else com.cinematv.app.ui.t("Subscription cancelled"),
            )
        } else com.cinematv.app.ui.components.Toaster.show(com.cinematv.app.ui.t("Couldn't change the subscription. Try again."))
    }

    fun toggle(kind: UserListKind) = viewModelScope.launch {
        val cur = (_state.value as? Load.Ok<DetailsState>)?.data ?: return@launch
        val on = if (kind == UserListKind.WATCH_LATER) cur.inMyList else cur.favorite
        // optimistic update, reverted if the server call fails
        _state.value = Load.Ok(if (kind == UserListKind.WATCH_LATER) cur.copy(inMyList = !on) else cur.copy(favorite = !on))
        val ok = app.repo.library.setInList(kind, cur.video, add = !on)
        if (!ok) (_state.value as? Load.Ok<DetailsState>)?.let { now ->
            _state.value = Load.Ok(if (kind == UserListKind.WATCH_LATER) now.data.copy(inMyList = on) else now.data.copy(favorite = on))
        }
    }
}

class LoginViewModel : ViewModel() {
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    fun login(user: String, pass: String, onDone: () -> Unit) {
        if (user.isBlank() || pass.isBlank()) { error.value = com.cinematv.app.ui.t("Enter your Shabakaty username and password"); return }
        viewModelScope.launch {
            busy.value = true; error.value = null
            app.auth.login(user, pass)
                .onSuccess { onDone() }
                .onFailure { error.value = it.friendly().substringBefore('\n') }   // (one line in red: no reason line)
            busy.value = false
        }
    }

}
