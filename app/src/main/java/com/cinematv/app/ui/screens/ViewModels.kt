package com.cinematv.app.ui.screens

import com.cinematv.app.stopIfCancelled

import com.cinematv.app.attempt
import com.cinematv.app.emptyAnswer
import com.cinematv.app.reasonLine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Category
import com.cinematv.app.data.model.SortOption
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.data.repo.ProgressEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    // (each starts as last read: the first screen is made once, not once empty and again a moment later)
    val settings: StateFlow<AppSettings> = app.stores.settings.stateIn(viewModelScope, SharingStarted.Eagerly, app.stores.settingsNow ?: AppSettings())
    val progress: StateFlow<Map<String, ProgressEntry>> = app.stores.progress.stateIn(viewModelScope, SharingStarted.Eagerly, app.stores.progressNow())
    val session = app.stores.session.stateIn(viewModelScope, SharingStarted.Eagerly, app.stores.cachedSession)
    val seriesWatch = app.stores.seriesWatch.stateIn(viewModelScope, SharingStarted.Eagerly, app.stores.seriesWatchNow())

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

    /** The page is shown (again): a fresh copy, unless its first one is on its way already (it was asked for twice until 1.67). */
    fun shown() { reload() }

    /** A new sort / genre / filter: the old cards stay until the new ones are ready. */
    fun resetAndLoad() = reload(newOrder = true)
}

/** History: newest first; All / Movies / Series (Series = one card per show). */
class HistoryViewModel : ViewModel() {
    val filter = MutableStateFlow("all")
    @Volatile private var shows: Map<String, String> = emptyMap()   // video id -> show id

    // One card per show everywhere (All and Series); movies as they are.
    val paged = PagedViewModel({ p ->
        // (hundreds of titles put in order: away from the screen's own thread, as Home's are)
        if (p != 1) emptyList() else withContext(Dispatchers.Default) {
            val all = app.repo.library.watchHistory()
            shows = all.associate { it.video.id to it.showId }
            when (filter.value) {
                "movies" -> all.filter { !it.video.isSeries && !it.video.isEpisode }
                "series" -> app.repo.library.groupByShow(all.filter { it.video.isSeries || it.video.isEpisode })
                else -> app.repo.library.groupByShow(all)
            }.map { it.video }
        }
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
    internal fun seedForTests(query: String, found: List<Video>) { cache[com.cinematv.app.data.repo.normalizeForSearch(query)] = found }

    /** Shorter searches found for a search with no results (kept like the results). */
    private val shorterFound = HashMap<String, List<String>>()
    /** A search that failed (a bad connection) is tried again by itself. */
    private val retry: Retry = Retry(viewModelScope) { if (_results.value.error != null) run(debounce = false) }

    private fun run(debounce: Boolean) {
        val q = query.value.trim()
        if (q.isBlank()) { job?.cancel(); lastRun = ""; _results.value = Results(); return }
        val key = com.cinematv.app.data.repo.normalizeForSearch(q)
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
            val k = com.cinematv.app.data.repo.normalizeForSearch(shorter)
            val hits = cache[k] ?: attempt { app.repo.titleSearch.search(shorter, "all", wordsToo = false).distinctBy { it.id } }
                .getOrNull()?.also { if (it.isNotEmpty()) cache[k] = it } ?: continue
            if (hits.isNotEmpty()) out += shorter
        }
        return out
    }
}

/**
 * Cinemana's pages from [from] on, one after another, until 12 titles to [keep] are found (at most 8 pages), and the page
 * to go on from. A page that doesn't come fails it whole: the same pages are then read again (they're remembered a
 * while), and none of their titles is missed (until 1.67 those before it were never shown).
 */
internal suspend fun filteredPages(from: Int, keep: (Video) -> Boolean, page: suspend (Int) -> List<Video>): Pair<List<Video>, Int> {
    val out = ArrayList<Video>()
    var at = from
    while (out.size < 12 && at - from < 8) {
        val raw = runCatching { page(at++) }.getOrElse { if (at - from > 1) return emptyList<Video>() to at; throw it }
        if (raw.isEmpty()) break
        out += raw.filter(keep)
    }
    return out to at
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
        // enough titles in that language for a good part of a screen, or the end of the list
        val (out, next) = filteredPages(if (p == 0) 0 else serverPage, keep = { it.isArabicAudio }) { n ->
            app.repo.catalog.browse(kind, selected.value, n, sort.value, lang = l)
        }
        serverPage = next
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

    /** The genres didn't come (a bad connection): asked again by itself, as the titles are. */
    private val genres: Retry = Retry(viewModelScope) { loadGenres() }

    init { loadGenres() }

    private fun loadGenres() {
        viewModelScope.launch { attempt { app.repo.catalog.categories() }.onSuccess { categories.value = it; genres.worked() } }
    }

    fun select(cat: String) {
        if (cat == selected.value) return
        selected.value = cat
        paged.resetAndLoad()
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
