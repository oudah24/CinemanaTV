package com.cinematv.app.ui.screens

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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** Details route argument for a show, carrying the last watched episode when known. */
fun showWithHint(showId: String, lastEpisode: String?): String =
    if (lastEpisode.isNullOrBlank() || lastEpisode == showId) showId else "$showId?last=$lastEpisode"

/** Details route that opens the show and starts the right episode by itself (banner "Play" on a series). */
fun autoPlayRoute(showId: String): String = "$showId?play=1"

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val data: T) : Load<T>
    data class Err(val message: String) : Load<Nothing>
}

private fun Throwable.friendly(): String = when (this) {
    is java.net.UnknownHostException -> "No connection to Cinemana. Check your internet (Cinemana is only reachable on supported Iraqi networks)."
    is java.net.SocketTimeoutException -> "Cinemana took too long to respond. Try again."
    else -> message ?: "Something went wrong"
}

private val app get() = CinemaApp.instance

class AppStateViewModel : ViewModel() {
    val settings: StateFlow<AppSettings> = app.stores.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val progress: StateFlow<Map<String, ProgressEntry>> = app.stores.progress.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val session = app.stores.session.stateIn(viewModelScope, SharingStarted.Eagerly, app.stores.cachedSession)
    val seriesWatch = app.stores.seriesWatch.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun update(t: (AppSettings) -> AppSettings) = viewModelScope.launch { app.stores.updateSettings(t) }
    fun logout(done: () -> Unit) = viewModelScope.launch { app.auth.logout(); done() }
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

    init {
        load()
        viewModelScope.launch { app.repo.historyVersion.drop(1).collect { refreshHistory() } }
    }

    /**
     * Shows the saved copy of Home straight away, then swaps in the fresh one from Cinemana
     * (only if it actually changed, so nothing moves under the highlight for no reason).
     */
    fun load(reset: Boolean = false) = viewModelScope.launch {
        if (reset || _rows.value !is Load.Ok) {
            val cached = runCatching { app.repo.cachedHome() }.getOrNull()
            _rows.value = if (cached != null) Load.Ok(cached) else Load.Loading
        }
        runCatching { app.repo.home() }
            .onSuccess { fresh ->
                val cur = (_rows.value as? Load.Ok<List<Row>>)?.data
                if (cur == null || signature(cur) != signature(fresh)) _rows.value = Load.Ok(fresh)
                prefetchImages(fresh)
            }
            .onFailure { if (_rows.value !is Load.Ok) _rows.value = Load.Err(it.friendly()) }
        refreshHistory()
        // new season / new episode alerts (cheap: at most every 6 hours per show)
        app.appScope.launch { runCatching { app.repo.checkNewEpisodes() } }
    }

    private fun signature(rows: List<Row>) = rows.joinToString("|") { r -> r.id + ":" + r.title + ":" + r.items.joinToString(",") { it.id } }

    /** Downloads the first posters of every row in the background, so scrolling Home is instant. */
    private fun prefetchImages(rows: List<Row>) {
        app.appScope.launch {
            delay(2_500)
            val loader = coil.Coil.imageLoader(app)
            rows.drop(2).forEach { r ->
                r.items.take(7).forEach { v ->
                    (if (r.wide) v.poster else v.thumb)?.let { url ->
                        loader.enqueue(
                            coil.request.ImageRequest.Builder(app).data(url).size(200, 300)
                                .memoryCachePolicy(coil.request.CachePolicy.DISABLED).build()
                        )
                    }
                }
            }
        }
    }

    private var lastKey: String? = null
    fun onSettings(key: String) {
        val prev = lastKey
        lastKey = key
        if (prev != null && prev != key) load(reset = true)
    }

    fun refreshHistory() = viewModelScope.launch {
        _history.value = runCatching { app.repo.groupByShow(app.repo.watchHistory()).take(20) }.getOrDefault(_history.value)
        // Recommendations follow the two most recent titles; only rebuilt when those change.
        val head = _history.value.take(3).joinToString(",") { it.showId }
        if (head.isNotBlank() && head != becauseFor) {
            becauseFor = head
            val recs = runCatching { app.repo.becauseYouWatched(_history.value) }.getOrDefault(emptyList())
            because.value = recs
        }
    }
}

/** Generic endless list used by grids (browse, "see all", user lists, search). */
class PagedViewModel(private val loader: suspend (page: Int) -> List<Video>, private val firstPage: Int = 1) : ViewModel() {
    private val _items = MutableStateFlow<List<Video>>(emptyList())
    val items: StateFlow<List<Video>> = _items
    private val _state = MutableStateFlow<Load<Unit>>(Load.Loading)
    val state: StateFlow<Load<Unit>> = _state
    private var page = firstPage
    private var end = false
    private var job: Job? = null
    private var generation = 0   // results from an older (cancelled) load are ignored

    init { loadMore() }

    fun loadMore() {
        if (end || job?.isActive == true) return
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
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                if (_items.value.isEmpty()) _state.value = Load.Err(e.friendly()) else end = true
            }
        }
    }

    /** Reload while keeping what's on screen until fresh data arrives (no flash of "empty"). */
    fun reload() {
        generation++
        job?.cancel(); job = null
        page = firstPage; end = false
        if (_items.value.isEmpty()) _state.value = Load.Loading
        val gen = generation
        job = viewModelScope.launch {
            try {
                val list = loader(page)
                if (gen != generation) return@launch
                _items.value = list.filter { !it.nb.isNullOrBlank() }.distinctBy { it.id }
                end = _items.value.isEmpty()
                page++
                _state.value = Load.Ok(Unit)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                if (_items.value.isEmpty()) _state.value = Load.Err(e.friendly())
            }
        }
    }

    /** For filters (genres): clear immediately and show the spinner. */
    fun resetAndLoad() {
        generation++
        job?.cancel(); job = null
        page = firstPage; end = false
        _items.value = emptyList(); _state.value = Load.Loading
        loadMore()
    }
}

/** History: newest first; All / Movies / Series (Series = one card per show). */
class HistoryViewModel : ViewModel() {
    val filter = MutableStateFlow("all")
    private var shows: Map<String, String> = emptyMap()   // video id -> show id

    // One card per show everywhere (All and Series); movies as they are.
    val paged = PagedViewModel({ p ->
        if (p != 1) return@PagedViewModel emptyList()
        val all = app.repo.watchHistory()
        shows = all.associate { it.video.id to it.showId }
        when (filter.value) {
            "movies" -> all.filter { !it.video.isSeries && !it.video.isEpisode }
            "series" -> app.repo.groupByShow(all.filter { it.video.isSeries || it.video.isEpisode })
            else -> app.repo.groupByShow(all)
        }.map { it.video }
    })

    fun showIdOf(videoId: String): String = shows[videoId] ?: videoId

    init {
        // A fresh copy of the history arrived in the background: update quietly (what's on screen stays).
        viewModelScope.launch {
            app.repo.historyVersion.drop(1).collect { paged.reload() }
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

class SearchViewModel : ViewModel() {
    /** What the results area shows; the previous results stay on screen while new ones load. */
    data class Results(val items: List<Video> = emptyList(), val loading: Boolean = false, val error: String? = null)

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

    private fun run(debounce: Boolean) {
        val q = query.value.trim()
        if (q.isBlank()) { job?.cancel(); lastRun = ""; _results.value = Results(); return }
        val key = com.cinematv.app.ui.components.normalizeForSearch(q)
        if (key == lastRun && _results.value.error == null) return
        cache[key]?.let { hit -> job?.cancel(); lastRun = key; _results.value = Results(hit); return }
        job?.cancel()
        job = viewModelScope.launch {
            if (debounce) delay(300)
            lastRun = key
            _results.value = _results.value.copy(loading = true, error = null)
            try {
                val all = app.repo.search(q, "all") { partial ->
                    if (partial.isNotEmpty()) _results.value = Results(partial, loading = true)
                }.distinctBy { v -> v.id }
                cache[key] = all
                _results.value = Results(all)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                lastRun = ""
                _results.value = Results(_results.value.items, error = e.friendly())
            }
        }
    }
}

class BrowseViewModel(val kind: String) : ViewModel() {
    val categories = MutableStateFlow<List<Category>>(emptyList())
    val selected = MutableStateFlow("0")
    val sort = MutableStateFlow(SortOption.ADDED)
    var paged = PagedViewModel({ p -> app.repo.browse(kind, selected.value, p, sort.value) }, firstPage = 0)
        private set

    fun setSort(s: SortOption) {
        if (s == sort.value) return
        sort.value = s
        paged.resetAndLoad()
    }

    init { viewModelScope.launch { categories.value = app.repo.categories() } }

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
) {
    fun isWatchedOnServer(ep: Video): Boolean =
        ep.id in watchedIds || (ep.episodeNo > 0 && "${ep.seasonNo}:${ep.episodeNo}" in watchedEpisodes)
}

class DetailsViewModel(private val id: String, private val lastHint: String? = null) : ViewModel() {
    private val _state = MutableStateFlow<Load<DetailsState>>(Load.Loading)
    val state: StateFlow<Load<DetailsState>> = _state
    val selectedSeason = MutableStateFlow(-1)
    /** "More like this"; stays empty — row hidden — if there aren't enough good matches. */
    val similar = MutableStateFlow<List<Video>>(emptyList())

    init { seed(); load() }

    /** Show the page instantly from what was already loaded (e.g. while the card was highlighted). */
    private fun seed() {
        val v = app.repo.cachedInfo(id) ?: return
        val rootId = v.rootSeries?.takeIf { it.isNotBlank() && it != "0" }
        val isEpisode = rootId != null && rootId != v.id
        val show = if (isEpisode) app.repo.cachedInfo(rootId!!) ?: return else v
        val series = v.isSeries || show.isSeries || isEpisode
        val eps = if (series) app.repo.cachedEpisodes(rootId ?: v.id) else emptyList()
        val loggedIn = app.stores.cachedSession != null
        val watched = if (loggedIn) app.repo.cachedList(UserListKind.WATCHED) else emptyList()
        _state.value = Load.Ok(
            withLists(
                DetailsState(
                    show, eps.orEmpty(), focusEpisodeId = if (isEpisode) v.id else null,
                    complete = eps != null, lastHint = lastHint,
                ),
                rootId, watched, app.repo.cachedList(UserListKind.WATCH_LATER), app.repo.cachedList(UserListKind.FAVORITES),
            )
        )
    }

    fun load() = viewModelScope.launch {
        if (_state.value !is Load.Ok) _state.value = Load.Loading
        try {
            val v = app.repo.info(id)
            val rootId = v.rootSeries?.takeIf { it.isNotBlank() && it != "0" }
            val isEpisode = rootId != null && rootId != v.id
            val show = if (isEpisode) runCatching { app.repo.info(rootId!!) }.getOrDefault(v) else v
            val series = v.isSeries || show.isSeries || isEpisode
            val eps = if (series) runCatching { app.repo.episodes(rootId ?: v.id) }.getOrDefault(emptyList()) else emptyList()
            val focusEp = if (isEpisode) v.id else null
            val prev = (_state.value as? Load.Ok<DetailsState>)?.data
            _state.value = Load.Ok(
                (prev ?: DetailsState(show)).copy(video = show, episodes = eps, focusEpisodeId = focusEp, complete = true, lastHint = lastHint)
            )
            // Lists come afterwards (from a recent copy when possible) so the page shows instantly.
            launch { similar.value = runCatching { app.repo.similar(show) }.getOrDefault(emptyList()) }
            val lists = kotlinx.coroutines.coroutineScope {
                val myList = async { runCatching { app.repo.userListCached(UserListKind.WATCH_LATER, 3) }.getOrDefault(emptyList()) }
                val fav = async { runCatching { app.repo.userListCached(UserListKind.FAVORITES, 3) }.getOrDefault(emptyList()) }
                val watched = async { runCatching { app.repo.watchedServer() }.getOrDefault(emptyList()) }
                Triple(myList.await(), fav.await(), watched.await())
            }
            (_state.value as? Load.Ok<DetailsState>)?.let { cur ->
                val log = runCatching { app.stores.historyLog.first().keys }.getOrDefault(emptySet())
                _state.value = Load.Ok(withLists(cur.data, rootId, lists.third, lists.first, lists.second, log))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (_state.value !is Load.Ok) _state.value = Load.Err(e.friendly())
        }
    }

    /** Adds My List / Favourite / watched information (any of them may still be unknown = null). */
    private fun withLists(
        d: DetailsState, rootId: String?, watchedServer: List<Video>?, myList: List<Video>?, fav: List<Video>?,
        localLog: Set<String> = emptySet(),
    ): DetailsState {
        val show = d.video
        val showId = show.id
        val local = localLog.mapNotNull { lid -> d.episodes.firstOrNull { it.id == lid } }
        val watched = watchedServer.orEmpty() + local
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

    fun toggle(kind: UserListKind) = viewModelScope.launch {
        val cur = (_state.value as? Load.Ok<DetailsState>)?.data ?: return@launch
        val showId = cur.video.id
        val on = if (kind == UserListKind.WATCH_LATER) cur.inMyList else cur.favorite
        // optimistic update, reverted if the server call fails
        _state.value = Load.Ok(if (kind == UserListKind.WATCH_LATER) cur.copy(inMyList = !on) else cur.copy(favorite = !on))
        val ok = if (on) app.repo.removeFrom(kind, showId) else app.repo.addTo(kind, showId)
        if (!ok) (_state.value as? Load.Ok<DetailsState>)?.let { now ->
            _state.value = Load.Ok(if (kind == UserListKind.WATCH_LATER) now.data.copy(inMyList = on) else now.data.copy(favorite = on))
        }
    }
}

sealed interface DeviceUi {
    data object Idle : DeviceUi
    data object Starting : DeviceUi
    data class Code(val code: String, val expiresAt: Long, val message: String? = null) : DeviceUi
    data class Unavailable(val message: String, val unsupported: Boolean) : DeviceUi
}

class LoginViewModel : ViewModel() {
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val device = MutableStateFlow<DeviceUi>(DeviceUi.Idle)
    private var pollJob: Job? = null

    fun login(user: String, pass: String, onDone: () -> Unit) {
        if (user.isBlank() || pass.isBlank()) { error.value = "Enter your Shabakaty username and password"; return }
        viewModelScope.launch {
            busy.value = true; error.value = null
            app.auth.login(user, pass)
                .onSuccess { onDone() }
                .onFailure { error.value = it.friendly() }
            busy.value = false
        }
    }

    /** Starts the phone ("QR Login") sign-in and polls until the phone approves it. */
    fun startDevice(onDone: () -> Unit) {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            device.value = DeviceUi.Starting
            val dc = app.auth.startDeviceLogin().getOrElse { e ->
                device.value = DeviceUi.Unavailable(
                    if (e is com.cinematv.app.data.repo.DeviceLoginUnsupported) e.message.orEmpty() else e.friendly(),
                    unsupported = e is com.cinematv.app.data.repo.DeviceLoginUnsupported,
                )
                return@launch
            }
            device.value = DeviceUi.Code(dc.userCode, dc.expiresAt)
            var interval = dc.intervalMs
            while (System.currentTimeMillis() < dc.expiresAt) {
                delay(interval)
                when (val r = app.auth.pollDevice(dc)) {
                    com.cinematv.app.data.repo.DevicePoll.Pending -> Unit
                    com.cinematv.app.data.repo.DevicePoll.SlowDown -> interval += 5_000
                    com.cinematv.app.data.repo.DevicePoll.Done -> { onDone(); return@launch }
                    is com.cinematv.app.data.repo.DevicePoll.Failed -> {
                        device.value = DeviceUi.Code(dc.userCode, dc.expiresAt, r.message); return@launch
                    }
                }
            }
            device.value = DeviceUi.Code(dc.userCode, dc.expiresAt, "The code expired. Get a new one.")
        }
    }

    fun stopDevice() { pollJob?.cancel(); device.value = DeviceUi.Idle }
}
