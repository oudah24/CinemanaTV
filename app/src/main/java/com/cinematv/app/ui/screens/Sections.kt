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
import com.cinematv.app.ui.theme.Txt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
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
    subtitleOf: ((Video) -> String?)? = null,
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
        // Same poster size and gaps as the rows on Home: posters never stretch to fill the width.
        columns = GridCells.FixedSize(Ui.Poster),
        state = state,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = edgeStart, end = Ui.Edge, top = 12.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(Ui.Gap, Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(Ui.RowGap),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        itemsIndexed(items, key = { _, v -> v.id }) { i, v ->
            var m: Modifier = Modifier
            if (i == 0) { m = m.focusRequester(top); if (firstFocus != null) m = m.focusRequester(firstFocus) }
            PosterCard(
                v, ar, modifier = m,
                progress = progressOf(v.id), showEpisode = showEpisode, episodePrefix = episodePrefix,
                subtitle = subtitleOf?.invoke(v),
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
    subtitleOf: ((Video) -> String?)? = null,
    progressOf: ((String) -> Float?)? = null,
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
        shown, settings.preferArabicTitles, progressOf ?: { progress[it]?.takeIf { p -> p.isInProgress }?.fraction }, { openDetails(it.id) },
        onNearEnd = { vm.loadMore() }, header = header, showEpisode = showEpisode, footer = footer, episodePrefix = episodePrefix,
        focusKeyPrefix = focusKeyPrefix, subtitleOf = subtitleOf,
    )
}

private fun sortPicker(selected: com.cinematv.app.data.model.SortOption, allowServerOnly: Boolean, onPick: (com.cinematv.app.data.model.SortOption) -> Unit) =
    Picker(
        t("Sort by"),
        com.cinematv.app.data.model.SortOption.entries.filter { allowServerOnly || !it.serverOnly }.map { it.name to t(it.label) },
        selected.name,
    ) { v -> onPick(com.cinematv.app.data.model.SortOption.valueOf(v)) }

// ------------------------------------------------------------------ SEARCH

/**
 * The search bar. Highlighting it does nothing by itself (no surprise system keyboard);
 * pressing OK on it opens the TV's own keyboard (voice typing etc.).
 */
@Composable
private fun SearchBar(query: String, modifier: Modifier, onOpenSystem: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val blink = androidx.compose.animation.core.rememberInfiniteTransition(label = "cursor")
    val a by blink.animateFloat(1f, 0f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(600), androidx.compose.animation.core.RepeatMode.Reverse), label = "cursorA")
    Row(
        modifier.fillMaxWidth().height(52.dp)
            .clip(Ui.Pill)
            .background(if (focused) Color.White else C.Surface)
            .clickable(interactionSource = source, indication = null, onClick = onOpenSystem)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (focused) Color.Black else C.Text
        Icon(Icons.Default.Search, null, tint = if (focused) Color.Black else C.TextDim, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (query.isEmpty()) Text(
                t("Search movies, series, actors…"), color = if (focused) Color.Black.copy(alpha = 0.55f) else C.TextDim,
                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            else Text(
                query, color = fg, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                modifier = Modifier.weight(1f, fill = false),
            )
            if (!focused) Box(Modifier.padding(start = 2.dp).width(2.dp).height(22.dp).graphicsLayer { alpha = a }.background(C.Accent))
        }
        Icon(Icons.Default.Keyboard, t("System keyboard"), tint = if (focused) Color.Black else C.TextFaint, modifier = Modifier.size(22.dp))
    }
}

/** One suggestion under the search bar: small poster + title + year/type. */
@Composable
private fun SuggestionRow(v: Video, ar: Boolean, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        Modifier.fillMaxWidth().clip(Ui.ShapeM).background(if (focused) Color.White else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        coil.compose.AsyncImage(
            v.imgThumbObjUrl ?: v.poster, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.width(28.dp).aspectRatio(2f / 3f).clip(Ui.ShapeS).background(C.Surface),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            v.title(ar), color = if (focused) Color.Black else C.Text, style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        val meta = listOfNotNull(v.year?.takeIf { it.isNotBlank() }, if (v.isSeries || v.isEpisode) t("Series") else t("Movie")).joinToString(" · ")
        Text("  $meta", color = if (focused) Color.Black.copy(alpha = 0.6f) else C.TextDim, fontSize = 13.sp, maxLines = 1)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SearchSection(appState: AppStateViewModel, openDetails: (String) -> Unit) {
    val vm: SearchViewModel = viewModel()
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles
    val firstKey = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val barFocus = remember { FocusRequester() }
    // Keyboard layout: the one used last, else the app's language.
    val arabic = when (settings.keyboardLang) { "ar" -> true; "en" -> false; else -> settings.arabicUi }
    // The Fire TV system keyboard, only after OK on the search bar.
    var system by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (!FocusRestore.pendingFor("search")) { kotlinx.coroutines.delay(60); runCatching { firstKey.requestFocus() } } }
    LaunchedEffect(system) {
        kotlinx.coroutines.delay(60)
        if (system) runCatching { fieldFocus.requestFocus() }
    }
    fun closeSystem() { keyboard?.hide(); system = false; vm.submit(); runCatching { barFocus.requestFocus() } }
    fun saveRecent(q: String) {
        val clean = q.trim()
        if (clean.length >= 2) appState.update { it.copy(recentSearches = (listOf(clean) + it.recentSearches.filter { r -> !r.equals(clean, true) }).take(8)) }
    }
    val open: (String) -> Unit = { id -> saveRecent(query); openDetails(id) }
    val items = results.items
    val movies = remember(items) { items.filter { !(it.isSeries || it.isEpisode) } }
    val series = remember(items) { items.filter { it.isSeries || it.isEpisode } }
    val prog: (String) -> Float? = { progress[it]?.takeIf { p -> p.isInProgress }?.fraction }

    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 26.dp, bottom = 40.dp),
    ) {
        // ---------- search bar + suggestions | keyboard ----------
        item(key = "band") {
            Row(Modifier.fillMaxWidth().padding(start = Ui.Edge, end = Ui.Edge, bottom = 22.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(end = 28.dp)) {
                    if (system) {
                        OutlinedTextField(
                            value = query, onValueChange = vm::onQuery, singleLine = true,
                            placeholder = { Text(t("Search movies, series, actors…")) },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            colors = tvTextFieldColors(), shape = Ui.Pill,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { closeSystem() }, onNext = { closeSystem() }, onDone = { closeSystem() }, onGo = { closeSystem() },
                            ),
                            modifier = Modifier.fillMaxWidth().height(56.dp).focusRequester(fieldFocus)
                                .onFocusChanged { if (!it.isFocused && system) { system = false; vm.submit() } },
                        )
                    } else SearchBar(query, Modifier.focusRequester(barFocus)) { system = true }
                    Spacer(Modifier.height(14.dp))
                    when {
                        query.isBlank() && settings.recentSearches.isNotEmpty() -> {
                            Text(t("Recent searches"), style = Txt.cardMeta, color = C.TextDim, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                settings.recentSearches.forEach { q -> Chip(q, false) { vm.onQuery(q); vm.submit() } }
                            }
                        }
                        query.isBlank() -> Text(
                            t("Type a title to search Cinemana"), style = MaterialTheme.typography.bodyLarge, color = C.TextDim,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                        items.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items.take(5).forEach { v -> key(v.id) { SuggestionRow(v, ar) { open(v.id) } } }
                        }
                        results.loading -> Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.CircularProgressIndicator(color = C.Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(t("Searching…"), color = C.TextDim)
                        }
                        results.error != null -> Text(results.error.orEmpty(), color = C.TextDim, modifier = Modifier.padding(start = 6.dp))
                        else -> Text(t("No results for") + " “$query”", color = C.TextDim, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                SearchKeyboard(
                    arabic = arabic,
                    onType = { k -> vm.onQuery(query + k) },
                    onBackspace = { if (query.isNotEmpty()) vm.onQuery(query.dropLast(1)) },
                    onClear = { vm.onQuery("") },
                    onToggleLanguage = { appState.update { it.copy(keyboardLang = if (arabic) "en" else "ar") } },
                    firstKey = firstKey,
                    upTarget = if (system) null else barFocus,
                )
            }
        }
        // ---------- results: rows, the whole page scrolls ----------
        if (query.isNotBlank()) {
            if (items.isEmpty() && results.loading) item(key = "skeleton") { SkeletonRows(rows = 2) }
            if (items.isNotEmpty()) {
                item(key = "top") {
                    MediaRow(
                        t("Top results"), items.take(16), ar, prog, onFocus = { Prefetch.onFocus(it) }, onClick = { open(it.id) },
                        focusKeyPrefix = "search|top",
                    )
                }
                if (movies.isNotEmpty() && series.isNotEmpty()) {
                    item(key = "movies") {
                        MediaRow(t("Movies"), movies, ar, prog, onFocus = { Prefetch.onFocus(it) }, onClick = { open(it.id) }, focusKeyPrefix = "search|movies")
                    }
                    item(key = "series") {
                        MediaRow(t("Series"), series, ar, prog, onFocus = { Prefetch.onFocus(it) }, onClick = { open(it.id) }, focusKeyPrefix = "search|series")
                    }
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
    val progress by appState.progress.collectAsStateWithLifecycle()
    // Where you are in each show: "Next: S1 · E20", "Continue: S1 · E19 · 18m left", "Watched".
    val state = remember(progress) { { v: Video -> historyState(v, vm.showIdOf(v.id), progress) } }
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
            subtitleOf = { v -> state(v).first },
            progressOf = { id -> vm.paged.items.value.firstOrNull { it.id == id }?.let { state(it).second } },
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

/** History card line + progress for a title, from the shared watched/continue/next rules. */
private fun historyState(v: Video, showId: String, progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>): Pair<String?, Float?> {
    val isShow = v.isEpisode || v.isSeries
    if (!isShow) {
        val p = progress[v.id]
        return when {
            p?.isInProgress == true -> ("${((p.durationMs - p.positionMs) / 60_000).coerceAtLeast(1)}" + t("m left")) to p.fraction
            p?.isFinished == true -> t("Watched") to null
            else -> null to null
        }
    }
    val entries = progress.values.filter { it.seriesId == showId }
    val latest = entries.filter { it.isInProgress || it.upNext }.maxByOrNull { it.updatedAt }
    val ep: (Int, Int) -> String = { s, e -> "\u2066S$s · E$e\u2069" }
    return when {
        latest == null -> null to null
        latest.upNext -> (t("Next") + ": " + ep(latest.season, latest.episode)) to null
        else -> (t("Continue") + ": " + ep(latest.season, latest.episode) + " · " +
            ((latest.durationMs - latest.positionMs) / 60_000).coerceAtLeast(1) + t("m left")) to latest.fraction
    }
}
