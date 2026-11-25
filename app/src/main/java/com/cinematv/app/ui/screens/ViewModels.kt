package com.cinematv.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Category
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.AppSettings
import com.cinematv.app.data.repo.ProgressEntry
import com.cinematv.app.data.repo.Row
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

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

    fun update(t: (AppSettings) -> AppSettings) = viewModelScope.launch { app.stores.updateSettings(t) }
    fun logout(done: () -> Unit) = viewModelScope.launch { app.auth.logout(); done() }
}

class HomeViewModel : ViewModel() {
    private val _rows = MutableStateFlow<Load<List<Row>>>(Load.Loading)
    val rows: StateFlow<Load<List<Row>>> = _rows
    private val _history = MutableStateFlow<List<Video>>(emptyList())
    val history: StateFlow<List<Video>> = _history

    init { load() }

    fun load() = viewModelScope.launch {
        _rows.value = Load.Loading
        _rows.value = runCatching { app.repo.home() }.fold({ Load.Ok(it) }, { Load.Err(it.friendly()) })
        _history.value = runCatching { app.repo.userList(UserListKind.WATCHED, maxPages = 1) }.getOrDefault(emptyList())
    }

    private var lastKey: String? = null
    fun onSettings(key: String) {
        val prev = lastKey
        lastKey = key
        if (prev != null && prev != key) load()
    }

    fun refreshHistory() = viewModelScope.launch {
        _history.value = runCatching { app.repo.userList(UserListKind.WATCHED, maxPages = 1) }.getOrDefault(_history.value)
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

    init { loadMore() }

    fun loadMore() {
        if (end || job?.isActive == true) return
        job = viewModelScope.launch {
            runCatching { loader(page) }.onSuccess { list ->
                val known = _items.value.map { it.id }.toHashSet()
                val fresh = list.filter { !it.nb.isNullOrBlank() && it.id !in known }
                if (fresh.isEmpty()) end = true
                _items.value = _items.value + fresh
                page++
                _state.value = Load.Ok(Unit)
            }.onFailure {
                if (_items.value.isEmpty()) _state.value = Load.Err(it.friendly()) else end = true
            }
        }
    }

    fun reload() { page = firstPage; end = false; _items.value = emptyList(); _state.value = Load.Loading; job?.cancel(); job = null; loadMore() }
}

class SearchViewModel : ViewModel() {
    val query = MutableStateFlow("")
    private val _results = MutableStateFlow<Load<List<Video>>>(Load.Ok(emptyList()))
    val results: StateFlow<Load<List<Video>>> = _results
    private var job: Job? = null

    fun onQuery(q: String) {
        query.value = q
        job?.cancel()
        if (q.isBlank()) { _results.value = Load.Ok(emptyList()); return }
        job = viewModelScope.launch {
            delay(550)
            _results.value = Load.Loading
            _results.value = runCatching { app.repo.search(q.trim()) }
                .fold({ Load.Ok(it.distinctBy { v -> v.id }) }, { Load.Err(it.friendly()) })
        }
    }
}

class BrowseViewModel(val kind: String) : ViewModel() {
    val categories = MutableStateFlow<List<Category>>(emptyList())
    val selected = MutableStateFlow("0")
    var paged = PagedViewModel({ p -> app.repo.browse(kind, selected.value, p) }, firstPage = 0)
        private set

    init { viewModelScope.launch { categories.value = app.repo.categories() } }

    fun select(cat: String) {
        selected.value = cat
        paged.reload()
    }
}

data class DetailsState(
    val video: Video,
    val episodes: List<Video> = emptyList(),
    val inMyList: Boolean = false,
    val favorite: Boolean = false,
)

class DetailsViewModel(private val id: String) : ViewModel() {
    private val _state = MutableStateFlow<Load<DetailsState>>(Load.Loading)
    val state: StateFlow<Load<DetailsState>> = _state
    val selectedSeason = MutableStateFlow(0)

    init { load() }

    fun load() = viewModelScope.launch {
        _state.value = Load.Loading
        runCatching {
            val v = app.repo.info(id)
            val root = v.rootSeries?.takeIf { it.isNotBlank() && it != "0" } ?: v.id
            val eps = if (v.isSeries) runCatching { app.repo.episodes(root) }.getOrDefault(emptyList()) else emptyList()
            DetailsState(v, eps)
        }.onSuccess { st ->
            _state.value = Load.Ok(st)
            selectedSeason.value = st.episodes.firstOrNull()?.seasonNo ?: 0
            // list membership is fetched afterwards so the page shows instantly
            val myList = runCatching { app.repo.isInList(UserListKind.WATCH_LATER, id) }.getOrDefault(false)
            val fav = runCatching { app.repo.isInList(UserListKind.FAVORITES, id) }.getOrDefault(false)
            (_state.value as? Load.Ok<DetailsState>)?.let { _state.value = Load.Ok(it.data.copy(inMyList = myList, favorite = fav)) }
        }.onFailure { _state.value = Load.Err(it.friendly()) }
    }

    fun toggle(kind: UserListKind) = viewModelScope.launch {
        val cur = (_state.value as? Load.Ok<DetailsState>)?.data ?: return@launch
        val on = if (kind == UserListKind.WATCH_LATER) cur.inMyList else cur.favorite
        val ok = if (on) app.repo.removeFrom(kind, id) else app.repo.addTo(kind, id)
        if (ok) _state.value = Load.Ok(
            if (kind == UserListKind.WATCH_LATER) cur.copy(inMyList = !on) else cur.copy(favorite = !on)
        )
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
