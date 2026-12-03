@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.screens

import androidx.compose.foundation.background
import com.cinematv.app.ui.t
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.UserListKind
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Ui
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat

// ------------------------------------------------------------------ shared grid

/** Scrolls only when the focused card isn't fully on screen, then parks it near the top: no bobbing. */
private object GridPivot : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val fullyVisible = offset >= 0f && offset + size <= containerSize
        return if (fullyVisible) 0f else offset - containerSize * 0.12f
    }
}

@Composable
fun VideoGrid(
    items: List<Video>,
    ar: Boolean,
    progressOf: (String) -> Float?,
    onClick: (Video) -> Unit,
    modifier: Modifier = Modifier,
    onNearEnd: () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    showEpisode: Boolean = false,
    firstFocus: FocusRequester? = null,
    footer: (@Composable () -> Unit)? = null,
    episodePrefix: String = "",
    focusKeyPrefix: String? = null,
    edgeStart: androidx.compose.ui.unit.Dp = Ui.Edge,
) {
    val state = rememberLazyGridState()
    val count by rememberUpdatedState(items.size)
    val nearEnd by rememberUpdatedState(onNearEnd)
    val scope = rememberCoroutineScope()
    val top = remember { FocusRequester() }
    LaunchedEffect(state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (count > 0 && last >= count - 12) nearEnd() }
    }
    // Back while scrolled down: jump to the top first (the next Back goes Home).
    val scrolled by remember { derivedStateOf { state.firstVisibleItemIndex > 2 } }
    androidx.activity.compose.BackHandler(enabled = scrolled && items.isNotEmpty()) {
        scope.launch {
            runCatching { state.scrollToItem(0) }
            kotlinx.coroutines.delay(60)
            runCatching { top.requestFocus() }
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides GridPivot) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = state,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = edgeStart, end = Ui.Edge, top = 12.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        itemsIndexed(items, key = { _, v -> v.id }) { i, v ->
            var m: Modifier = Modifier
            if (i == 0) { m = m.focusRequester(top); if (firstFocus != null) m = m.focusRequester(firstFocus) }
            PosterCard(
                v, ar, modifier = m,
                progress = progressOf(v.id), showEpisode = showEpisode, episodePrefix = episodePrefix,
                focusKey = focusKeyPrefix?.let { "$it/${v.id}" }, onClick = { onClick(v) },
            )
        }
        if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { footer() }
    }
    }
}

@Composable
fun SectionTitle(text: String, sub: String? = null) {
    Column(Modifier.padding(start = Ui.Edge, top = Ui.EdgeTop, bottom = 8.dp)) {
        Text(text, style = MaterialTheme.typography.headlineSmall)
        sub?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** Page title + one bar of filter buttons ("Genre: All ▾", "Sort by: Newest ▾"). */
@Composable
private fun GridHeader(title: String, sub: String? = null, filters: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.padding(top = 20.dp, bottom = 6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        sub?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp)) }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, content = filters)
    }
}

/** Grid that pages through a loader (used for Movies/Series and t("See all")). */
@Composable
fun PagedGrid(
    vm: PagedViewModel,
    appState: AppStateViewModel,
    openDetails: (String) -> Unit,
    header: (@Composable () -> Unit)? = null,
    showEpisode: Boolean = false,
    sortLocal: com.cinematv.app.data.model.SortOption? = null,
    emptyText: String = t("Nothing here yet"),
    episodePrefix: String = "",
    focusKeyPrefix: String? = null,
) {
    val items by vm.items.collectAsStateWithLifecycle()
    val st by vm.state.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val shown = remember(items, sortLocal) { sortLocal?.local(items) ?: items }
    val s = st
    if (s is Load.Err && items.isEmpty()) {
        Column(Modifier.padding(start = Ui.Edge)) { header?.invoke(); ErrorState(s.message) { vm.reload() } }
        return
    }
    // The grid (and its header with the filters) stays on screen while loading, so focus is never lost.
    val loadingFooter: @Composable () -> Unit = { SkeletonGrid() }
    val emptyFooter: @Composable () -> Unit = { EmptyState(Icons.Default.Movie, emptyText) }
    val footer: (@Composable () -> Unit)? =
        if (items.isNotEmpty()) null else if (s is Load.Loading) loadingFooter else emptyFooter
    VideoGrid(
        shown, settings.preferArabicTitles, { progress[it]?.fraction }, { openDetails(it.id) },
        onNearEnd = { vm.loadMore() }, header = header, showEpisode = showEpisode, footer = footer, episodePrefix = episodePrefix,
        focusKeyPrefix = focusKeyPrefix,
    )
}

private fun sortPicker(selected: com.cinematv.app.data.model.SortOption, allowServerOnly: Boolean, onPick: (com.cinematv.app.data.model.SortOption) -> Unit) =
    Picker(
        t("Sort by"),
        com.cinematv.app.data.model.SortOption.entries.filter { allowServerOnly || !it.serverOnly }.map { it.name to t(it.label) },
        selected.name,
    ) { v -> onPick(com.cinematv.app.data.model.SortOption.valueOf(v)) }

// ------------------------------------------------------------------ SEARCH

/** The text you've typed, shown above the keyboard (right-to-left for Arabic). */
@Composable
private fun QueryLine(query: String) {
    val blink = androidx.compose.animation.core.rememberInfiniteTransition(label = "cursor")
    val a by blink.animateFloat(1f, 0f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(600), androidx.compose.animation.core.RepeatMode.Reverse), label = "cursorA")
    Row(
        Modifier.fillMaxWidth().height(56.dp).background(C.Surface, Ui.ShapeM).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Search, null, tint = C.TextDim)
        Spacer(Modifier.width(12.dp))
        if (query.isEmpty()) Text(t("Search movies, series, actors…"), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        else Text(
            query, color = C.Text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
            modifier = Modifier.weight(1f, fill = false),
        )
        Box(Modifier.padding(start = 2.dp).width(2.dp).height(26.dp).graphicsLayer { alpha = a }.background(C.Accent))
    }
}

@Composable
fun SearchSection(appState: AppStateViewModel, openDetails: (String) -> Unit) {
    val vm: SearchViewModel = viewModel()
    val query by vm.query.collectAsStateWithLifecycle()
    val type by vm.type.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    val firstKey = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    // Keyboard layout: the one used last, else the app's language.
    val arabic = when (settings.keyboardLang) { "ar" -> true; "en" -> false; else -> settings.arabicUi }
    // Fallback: the Fire TV system keyboard (e.g. for voice typing).
    var system by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (!FocusRestore.pendingFor("search")) { kotlinx.coroutines.delay(60); runCatching { firstKey.requestFocus() } } }
    LaunchedEffect(system) {
        kotlinx.coroutines.delay(60)
        if (system) runCatching { fieldFocus.requestFocus() } else runCatching { firstKey.requestFocus() }
    }
    fun saveRecent(q: String) {
        val clean = q.trim()
        if (clean.length >= 2) appState.update { it.copy(recentSearches = (listOf(clean) + it.recentSearches.filter { r -> !r.equals(clean, true) }).take(8)) }
    }
    val open: (String) -> Unit = { id -> saveRecent(query); openDetails(id) }

    Row(Modifier.fillMaxSize()) {
        // ---------- left: what you typed + keyboard + type ----------
        Column(Modifier.width(Ui.Edge + 300.dp).fillMaxHeight().padding(start = Ui.Edge, top = 28.dp)) {
            if (system) {
                OutlinedTextField(
                    value = query, onValueChange = vm::onQuery, singleLine = true,
                    placeholder = { Text(t("Search movies, series, actors…")) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    colors = tvTextFieldColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { keyboard?.hide(); system = false; vm.submit() }, onNext = { keyboard?.hide(); system = false; vm.submit() },
                        onDone = { keyboard?.hide(); system = false; vm.submit() }, onGo = { keyboard?.hide(); system = false; vm.submit() },
                    ),
                    modifier = Modifier.fillMaxWidth().height(56.dp).focusRequester(fieldFocus),
                )
            } else QueryLine(query)
            Spacer(Modifier.height(14.dp))
            SearchKeyboard(
                arabic = arabic,
                onType = { k -> vm.onQuery(query + k) },
                onBackspace = { if (query.isNotEmpty()) vm.onQuery(query.dropLast(1)) },
                onClear = { vm.onQuery("") },
                onToggleLanguage = { appState.update { it.copy(keyboardLang = if (arabic) "en" else "ar") } },
                onSystemKeyboard = { system = true },
                firstKey = firstKey,
            )
        }
        // ---------- right: type filter + live results ----------
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 28.dp)) {
            Row(Modifier.padding(start = 28.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip(t("All"), type == "all") { vm.setType("all") }
                Chip(t("Movies"), type == "movies") { vm.setType("movies") }
                Chip(t("Series"), type == "series") { vm.setType("series") }
            }
            when (val r = results) {
                is Load.Loading -> Box(Modifier.padding(start = 28.dp)) { SkeletonGrid() }
                is Load.Err -> ErrorState(r.message) { vm.submit() }
                is Load.Ok -> when {
                    query.isBlank() && settings.recentSearches.isNotEmpty() -> Column(
                        Modifier.padding(start = 28.dp, end = Ui.Edge, top = 18.dp).widthIn(max = 520.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(t("Recent searches"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                        settings.recentSearches.forEach { q ->
                            OptionRow(q, icon = Icons.Default.History) { vm.onQuery(q); vm.submit() }
                        }
                    }
                    query.isBlank() -> EmptyState(Icons.Default.Search, t("Type a title to search Cinemana"))
                    r.data.isEmpty() -> EmptyState(Icons.Default.SearchOff, t("No results for") + " “$query”")
                    else -> VideoGrid(
                        r.data, settings.preferArabicTitles, { progress[it]?.fraction }, { open(it.id) },
                        focusKeyPrefix = "search|grid", edgeStart = 28.dp,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ BROWSE (movies / series)

@Composable
fun BrowseSection(kind: String, title: String, appState: AppStateViewModel, openDetails: (String) -> Unit) {
    val vm: BrowseViewModel = viewModel(key = "browse_$kind") { BrowseViewModel(kind) }
    val cats by vm.categories.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles
    var picker by remember { mutableStateOf<Picker?>(null) }
    val genres = remember(cats, ar) {
        listOf("0" to t("All")) + cats.filter { !it.nb.isNullOrBlank() }.distinctBy { it.nb }
            .map { c -> c.nb!! to (if (ar) c.arTitle ?: c.enTitle else c.enTitle ?: c.arTitle).orEmpty() }
    }
    Box(Modifier.fillMaxSize()) {
        PagedGrid(vm.paged, appState, openDetails, focusKeyPrefix = (if (kind == "2") "series" else "movies") + "|grid", emptyText = if (selected == "0") t("Nothing here yet") else t("No titles in this genre yet"), header = {
            GridHeader(title) {
                FilterButton(t("Genre"), genres.firstOrNull { it.first == selected }?.second ?: t("All")) {
                    picker = Picker(t("Genre"), genres, selected) { vm.select(it) }
                }
                FilterButton(t("Sort by"), t(sort.label)) { picker = sortPicker(sort, true) { vm.setSort(it) } }
            }
        })
        PickerOverlay(picker) { picker = null }
    }
}

// ------------------------------------------------------------------ "See all" for a home row

@Composable
fun GroupGridScreen(groupId: String, title: String, openDetails: (String) -> Unit) {
    val appState: AppStateViewModel = viewModel()
    val vm: PagedViewModel = viewModel(key = "group_$groupId") {
        PagedViewModel({ p -> CinemaApp.instance.repo.groupPage(groupId, p) }, firstPage = 0)
    }
    Box(Modifier.fillMaxSize().background(C.Bg)) {
        PagedGrid(vm, appState, openDetails, focusKeyPrefix = "group/$groupId|grid", header = { GridHeader(title) })
    }
}

// ------------------------------------------------------------------ server lists

@Composable
fun UserListSection(kind: UserListKind, title: String, appState: AppStateViewModel, openDetails: (String) -> Unit, signIn: () -> Unit) {
    val session by appState.session.collectAsStateWithLifecycle()
    if (session == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(if (kind == UserListKind.WATCH_LATER) Icons.Default.Bookmark else Icons.Default.Favorite, t("Sign in to see your") + " $title", t("Sign in"), onAction = signIn)
        }
        return
    }
    val vm: PagedViewModel = viewModel(key = "list_${kind.code}") {
        PagedViewModel({ p -> if (p == 1) CinemaApp.instance.repo.userList(kind, maxPages = 10) else emptyList() })
    }
    LaunchedEffect(Unit) { vm.reload() }
    var sort by rememberSaveable { mutableStateOf(com.cinematv.app.data.model.SortOption.ADDED) }
    var picker by remember { mutableStateOf<Picker?>(null) }
    Box(Modifier.fillMaxSize()) {
        PagedGrid(vm, appState, openDetails, sortLocal = sort, focusKeyPrefix = (if (kind == UserListKind.WATCH_LATER) "mylist" else "favorites") + "|grid", emptyText = if (title == t("My List")) t("Your My List is empty") else t("Your Favourites is empty"), header = {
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
    var picker by remember { mutableStateOf<Picker?>(null) }
    val shows = listOf("all" to t("All"), "movies" to t("Movies"), "series" to t("Series"))
    LaunchedEffect(Unit) { vm.paged.reload() }
    Box(Modifier.fillMaxSize()) {
        PagedGrid(
            vm.paged, appState,
            // A show opens its page already knowing the last episode watched (next one ready to play).
            openDetails = { id -> openDetails(vm.detailsFor(id)) },
            focusKeyPrefix = "history|grid",
            emptyText = t("Nothing watched yet"),
            showEpisode = true,
            episodePrefix = if (filter != "movies") t("Last watched") + ": " else "",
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
