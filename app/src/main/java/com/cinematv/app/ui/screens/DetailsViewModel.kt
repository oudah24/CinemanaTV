package com.cinematv.app.ui.screens

import com.cinematv.app.CinemaApp
import com.cinematv.app.stopIfCancelled
import com.cinematv.app.attempt
import com.cinematv.app.emptyAnswer
import com.cinematv.app.LoadFailed
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ProgressEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

// A title's page: its details, episodes, seasons, signs and what Play starts. Until 1.65 in ViewModels.kt.

private val app get() = CinemaApp.instance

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
            // (a whole show lined up and named: away from the screen's own thread, 1.67)
            val (knownExtras, knownMins) = withContext(Dispatchers.Default) {
                (if (prev?.extras?.isEmpty() == false) null else app.repo.episodeLooks.cachedEpisodeExtras(show, eps)) to
                    (if (prev?.minutes?.isNotEmpty() == true) null else knownMinutes(show, eps))
            }
            val now = (_state.value as? Load.Ok<DetailsState>)?.data ?: prev ?: DetailsState(show)
            _state.value = Load.Ok(
                now.copy(
                    video = show, episodes = eps, focusEpisodeId = focusEp, complete = loaded != null || eps.isNotEmpty(), lastHint = lastHint,
                    extras = knownExtras ?: now.extras,
                    minutes = knownMins ?: now.minutes,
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
                val mins = withContext(Dispatchers.Default) { episodeMinutes(eps, found.orEmpty()) }
                if (mins.isNotEmpty()) (_state.value as? Load.Ok<DetailsState>)?.let { cur ->
                    _state.value = Load.Ok(cur.data.copy(minutes = mins))
                }
            }
            // Lists come afterwards (from a recent copy when possible) so the page shows instantly.
            launch { similar.value = attempt { withContext(Dispatchers.Default) { app.repo.recommendations.similar(show) } }.getOrDefault(emptyList()) }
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
