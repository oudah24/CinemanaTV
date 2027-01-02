@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import androidx.compose.foundation.background
import com.cinematv.app.ui.t
import androidx.compose.foundation.layout.*
import androidx.compose.ui.relocation.bringIntoView as askParentToShow
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Ui
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.layout.onPlaced

private fun sortPicker(selected: com.cinematv.app.data.model.SortOption, allowServerOnly: Boolean, onPick: (com.cinematv.app.data.model.SortOption) -> Unit) =
    Picker(
        t("Sort by"),
        com.cinematv.app.data.model.SortOption.entries.filter { allowServerOnly || !it.serverOnly }.map { it.name to t(it.label) },
        selected.name,
    ) { v -> onPick(com.cinematv.app.data.model.SortOption.valueOf(v)) }

// ------------------------------------------------------------------ SEARCH

@Composable
fun BrowseSection(kind: String, title: String, appState: AppStateViewModel, openDetails: (String) -> Unit) {
    val vm: BrowseViewModel = viewModel(key = "browse_$kind") { BrowseViewModel(kind) }
    val cats by vm.categories.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val lang by vm.lang.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val refreshing by vm.paged.refreshing.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles
    var picker by remember { mutableStateOf<Picker?>(null) }
    val genres = remember(cats, ar) {
        listOf("0" to t("All")) + cats.filter { !it.nb.isNullOrBlank() }.distinctBy { it.nb }
            .map { c -> c.nb!! to (if (ar) c.arTitle ?: c.enTitle else c.enTitle ?: c.arTitle).orEmpty() }
    }
    Box(Modifier.fillMaxSize()) {
        PagedGrid(vm.paged, appState, openDetails, focusKeyPrefix = (if (kind == "2") "series" else "movies") + "|grid", emptyText = if (selected == "0" && lang.isEmpty()) t("Nothing here yet") else t("No titles in this genre yet"), header = {
            GridHeader(title) {
                FilterButton(t("Genre"), genres.firstOrNull { it.first == selected }?.second ?: t("All")) {
                    picker = Picker(t("Genre"), genres, selected) { vm.select(it) }
                }
                FilterButton(t("Sort by"), t(sort.label)) { picker = sortPicker(sort, true) { vm.setSort(it) } }
                // the titles you can watch in Arabic: Arabic-dubbed copies (handy for children) and Arabic titles
                val langs = listOf("" to t("All"), "9" to t("Arabic (dubbed and Arabic titles)"))
                FilterButton(t("Audio"), if (lang.isEmpty()) t("All") else t("Arabic")) {
                    picker = Picker(t("Audio"), langs, lang) { vm.setLang(it) }
                }
                if (refreshing) InlineSpinner()
            }
        })
        PickerOverlay(picker) { picker = null }
    }
}

// ------------------------------------------------------------------ a collection's titles (Home → Collections)

@Composable
fun GroupGridScreen(groupId: String, title: String, openDetails: (String) -> Unit) {
    val appState: AppStateViewModel = viewModel()
    val vm: PagedViewModel = viewModel(key = "group_$groupId") {
        PagedViewModel({ p -> CinemaApp.instance.repo.catalog.groupPage(groupId, p) }, firstPage = 0)
    }
    // (placed: the staged move back from a title's page opened here knows the page is there)
    Box(Modifier.fillMaxSize().background(C.Bg).onPlaced { com.cinematv.app.ui.components.PageMove.placed("group/$groupId") }) {
        // a page of its own (no side menu): its content still starts where every page's does
        PagedGrid(vm, appState, openDetails, focusKeyPrefix = "group/$groupId|grid", header = { GridHeader(title) }, edgeStart = Ui.PageStart)
    }
}

// ------------------------------------------------------------------ server lists

@Composable
fun UserListSection(kind: UserListKind, title: String, appState: AppStateViewModel, openDetails: (String) -> Unit, signIn: () -> Unit) {
    val session by appState.session.collectAsStateWithLifecycle()
    if (session == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(if (kind == UserListKind.WATCH_LATER) Icons.Default.Bookmark else Icons.Default.Favorite, t("Sign in to see") + " $title", t("Sign in"), onAction = signIn)
        }
        return
    }
    val vm: PagedViewModel = viewModel(key = "list_${kind.code}") {
        PagedViewModel({ p -> if (p == 1) CinemaApp.instance.repo.library.userListCached(kind, maxPages = 10, maxAgeMs = 30_000L) else emptyList() })
    }
    LaunchedEffect(Unit) { vm.shown() }
    // The live copy: a title removed (here or anywhere else) disappears at once, an added one appears.
    val live by CinemaApp.instance.repo.library.listFlow(kind).collectAsStateWithLifecycle()
    DisposableEffect(kind) {
        QuickOptions.onListPage = kind
        onDispose { if (QuickOptions.onListPage == kind) QuickOptions.onListPage = null }
    }
    var sort by rememberSaveable { mutableStateOf(com.cinematv.app.data.model.SortOption.ADDED) }
    var picker by remember { mutableStateOf<Picker?>(null) }
    Box(Modifier.fillMaxSize()) {
        PagedGrid(vm, appState, openDetails, sortLocal = sort, liveItems = live, focusKeyPrefix = (if (kind == UserListKind.WATCH_LATER) "mylist" else "favorites") + "|grid", emptyText = if (kind == UserListKind.WATCH_LATER) t("My List is empty") else t("No favourites yet"), header = {
            GridHeader(title) {
                FilterButton(t("Sort by"), t(sort.label)) { picker = sortPicker(sort, false) { sort = it } }
            }
        })
        PickerOverlay(picker) { picker = null }
    }
}

@Composable
fun HistorySection(appState: AppStateViewModel, openDetails: (String) -> Unit) {
    val vm: HistoryViewModel = viewModel()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val session by appState.session.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    // Where you are in each title, on its card as on the Continue watching cards: UP NEXT · S1 · E20,
    // S1 · E19 · 18m left, WATCHED.
    val state = remember(progress) {
        val latest = latestByShow(progress);
        { v: Video -> historyState(v, vm.showIdOf(v.id), progress, latest) }
    }
    var picker by remember { mutableStateOf<Picker?>(null) }
    val shows = listOf("all" to t("All"), "movies" to t("Movies"), "series" to t("Series"))
    LaunchedEffect(Unit) { vm.paged.shown() }
    Box(Modifier.fillMaxSize()) {
        PagedGrid(
            vm.paged, appState,
            // A show opens its page already knowing the last episode watched (next one ready to play).
            openDetails = { id -> openDetails(vm.detailsFor(id)) },
            focusKeyPrefix = "history|grid",
            emptyText = t("Nothing watched yet"),
            signsOf = state,
            header = {
                GridHeader(
                    t("History"),
                    sub = if (session == null) t("Showing what was watched on this TV. Sign in to include the website and phone app.") else null,
                ) {
                    FilterButton(t("Show"), shows.first { it.first == filter }.second) {
                        picker = Picker(t("Show"), shows, filter) { vm.setFilter(it) }
                    }
                }
            },
        )
        PickerOverlay(picker) { picker = null }
    }
}

/** Each show's current episode, of all that's kept (up to 1,000), found once for all of History's cards (until 1.67 once for each, as it was made). */
internal fun latestByShow(progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>): Map<String, com.cinematv.app.data.repo.ProgressEntry> {
    val out = HashMap<String, com.cinematv.app.data.repo.ProgressEntry>()
    for (e in progress.values) {
        val show = e.seriesId ?: continue
        if (e.standsForShow() && (out[show]?.let { e.updatedAt > it.updatedAt } != false)) out[show] = e
    }
    return out
}

/** What a History card says (on its picture), from the shared watched / continue / next rules. */
internal fun historyState(
    v: Video, showId: String, progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>,
    latestOf: Map<String, com.cinematv.app.data.repo.ProgressEntry>,
): CardSigns {
    val L = com.cinematv.app.ui.Labels
    val isShow = v.isEpisode || v.isSeries
    if (!isShow) {
        val p = progress[v.id]
        return when {
            p?.isInProgress == true -> CardSigns(time = L.minutesLeft(p), progress = p.fraction)
            p?.isFinished == true -> CardSigns(badge = t("WATCHED"), watched = true)
            else -> CardSigns()
        }
    }
    val latest = latestOf[showId]
    // the same signs as the Continue watching cards: the episode at the start, the bar and the time left
    return when {
        // nothing under way on this TV: the episode watched last
        latest == null -> CardSigns(label = v.takeIf { it.episodeNo > 0 }?.let { L.episode(it.seasonNo, it.episodeNo) })
        latest.upNext -> CardSigns(badge = t("UP NEXT"), label = L.episode(latest.season, latest.episode))
        latest.isInProgress -> CardSigns(label = L.episode(latest.season, latest.episode), time = L.minutesLeft(latest), progress = latest.fraction)
        else -> CardSigns(label = L.episode(latest.season, latest.episode))
    }
}
