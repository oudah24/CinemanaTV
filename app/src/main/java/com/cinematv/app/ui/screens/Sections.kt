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
) {
    val state = rememberLazyGridState()
    val count by rememberUpdatedState(items.size)
    val nearEnd by rememberUpdatedState(onNearEnd)
    LaunchedEffect(state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (count > 0 && last >= count - 12) nearEnd() }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides GridPivot) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = state,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        itemsIndexed(items, key = { _, v -> v.id }) { i, v ->
            PosterCard(
                v, ar,
                modifier = if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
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
    Column(Modifier.padding(start = 48.dp, top = 32.dp, bottom = 8.dp)) {
        Text(text, style = MaterialTheme.typography.headlineSmall)
        sub?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun EmptyState(text: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
        action?.invoke()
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
        Column { header?.invoke(); ErrorState(s.message) { vm.reload() } }
        return
    }
    // The grid (and its header with the chips) stays on screen while loading, so focus is never lost.
    val loadingFooter: @Composable () -> Unit = { SkeletonGrid() }
    val emptyFooter: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
            Text(emptyText, style = MaterialTheme.typography.bodyLarge)
        }
    }
    val footer: (@Composable () -> Unit)? =
        if (items.isNotEmpty()) null else if (s is Load.Loading) loadingFooter else emptyFooter
    VideoGrid(
        shown, settings.preferArabicTitles, { progress[it]?.fraction }, { openDetails(it.id) },
        onNearEnd = { vm.loadMore() }, header = header, showEpisode = showEpisode, footer = footer, episodePrefix = episodePrefix,
        focusKeyPrefix = focusKeyPrefix,
    )
}

/** Row of sort chips. */
@Composable
fun SortRow(selected: com.cinematv.app.data.model.SortOption, allowServerOnly: Boolean, onPick: (com.cinematv.app.data.model.SortOption) -> Unit) {
    val options = com.cinematv.app.data.model.SortOption.entries.filter { allowServerOnly || !it.serverOnly }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.Sort, null, tint = C.TextDim, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(options, key = { it.name }) { o -> Chip(t(o.label), o == selected) { onPick(o) } }
        }
    }
}

// ------------------------------------------------------------------ SEARCH

/** Looks like a search field; opens the keyboard only when OK is pressed on it. */
@Composable
private fun SearchBox(query: String, modifier: Modifier, onOpen: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        modifier
            .width(420.dp).height(56.dp)
            .background(if (focused) C.SurfaceHi else C.Surface, RoundedCornerShape(6.dp))
            .border(if (focused) 2.dp else 1.dp, if (focused) androidx.compose.ui.graphics.Color.White else C.TextFaint, RoundedCornerShape(6.dp))
            .clickable(interactionSource = source, indication = null, onClick = onOpen)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Search, null, tint = if (focused) androidx.compose.ui.graphics.Color.White else C.TextDim)
        Spacer(Modifier.width(12.dp))
        Text(
            query.ifBlank { t("Search movies, series, actors…") },
            color = if (query.isBlank()) C.TextDim else C.Text, maxLines = 1,
            style = MaterialTheme.typography.bodyLarge,
        )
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
    val fieldFocus = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val typeFocus = remember { FocusRequester() }
    var jumpToResults by remember { mutableStateOf(false) }
    // The real text field (and the keyboard) only exists while editing: highlighting the box does nothing.
    var editing by remember { mutableStateOf(false) }
    val boxFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!FocusRestore.pendingFor("search")) runCatching { boxFocus.requestFocus() } }
    LaunchedEffect(editing) {
        kotlinx.coroutines.delay(40)
        if (editing) runCatching { fieldFocus.requestFocus() }
        else if (jumpToResults) runCatching { boxFocus.requestFocus() }   // hold focus here until results arrive
    }
    val keyboard = LocalSoftwareKeyboardController.current

    // Fire TV's keyboard shows "Next"/"Search"/"Done": all of them close it, search, and move to the results.
    fun submit() {
        keyboard?.hide()
        editing = false
        vm.submit()
        jumpToResults = true
    }
    // Once results arrive, put focus on the first one (or on the type filter if nothing was found).
    LaunchedEffect(results, jumpToResults) {
        if (!jumpToResults) return@LaunchedEffect
        val r = results
        if (r is Load.Ok && query.isNotBlank()) {
            kotlinx.coroutines.delay(120)
            val ok = runCatching { if (r.data.isNotEmpty()) firstResult.requestFocus() else typeFocus.requestFocus() }.isSuccess
            if (ok) jumpToResults = false
        } else if (r is Load.Err) jumpToResults = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(start = 48.dp, top = 32.dp, end = 48.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (editing) {
                var hadFocus by remember { mutableStateOf(false) }
                OutlinedTextField(
                    value = query, onValueChange = vm::onQuery, singleLine = true,
                    placeholder = { Text(t("Search movies, series, actors…")) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    colors = tvTextFieldColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { submit() }, onNext = { submit() },
                        onDone = { submit() }, onGo = { submit() },
                    ),
                    modifier = Modifier.width(420.dp).height(56.dp).focusRequester(fieldFocus)
                        .onFocusChanged {
                            if (it.isFocused) hadFocus = true
                            else if (hadFocus && editing) { editing = false; vm.submit() }   // left the field: keep the text, close the editor
                        },
                )
            } else {
                SearchBox(query, Modifier.focusRequester(boxFocus)) { editing = true }
            }
            Spacer(Modifier.width(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip(t("All"), type == "all", Modifier.focusRequester(typeFocus)) { vm.setType("all") }
                Chip(t("Movies"), type == "movies") { vm.setType("movies") }
                Chip(t("Series"), type == "series") { vm.setType("series") }
            }
        }
        when (val r = results) {
            is Load.Loading -> Box(Modifier.padding(start = 48.dp)) { SkeletonGrid() }
            is Load.Err -> ErrorState(r.message) { vm.submit() }
            is Load.Ok -> when {
                query.isBlank() -> EmptyState(t("Type a title to search Cinemana"))
                r.data.isEmpty() -> EmptyState(t("No results for") + " “$query”")
                else -> VideoGrid(
                    r.data, settings.preferArabicTitles, { progress[it]?.fraction }, { openDetails(it.id) },
                    firstFocus = firstResult, focusKeyPrefix = "search|grid",
                )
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
    PagedGrid(vm.paged, appState, openDetails, focusKeyPrefix = (if (kind == "2") "series" else "movies") + "|grid", emptyText = if (selected == "0") t("Nothing here yet") else t("No titles in this genre yet"), header = {
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 20.dp, bottom = 12.dp))
            if (cats.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                item { Chip(t("All"), selected == "0") { vm.select("0") } }
                items(cats.filter { !it.nb.isNullOrBlank() }.distinctBy { it.nb }, key = { it.nb!! }) { c ->
                    val name = (if (ar) c.arTitle ?: c.enTitle else c.enTitle ?: c.arTitle).orEmpty()
                    Chip(name, selected == c.nb) { vm.select(c.nb!!) }
                }
            }
            Spacer(Modifier.height(4.dp))
            SortRow(sort, allowServerOnly = true) { vm.setSort(it) }
        }
    })
}

// ------------------------------------------------------------------ "See all" for a home row

@Composable
fun GroupGridScreen(groupId: String, title: String, openDetails: (String) -> Unit) {
    val appState: AppStateViewModel = viewModel()
    val vm: PagedViewModel = viewModel(key = "group_$groupId") {
        PagedViewModel({ p -> CinemaApp.instance.repo.groupPage(groupId, p) }, firstPage = 0)
    }
    Box(Modifier.fillMaxSize().background(C.Bg)) {
        PagedGrid(vm, appState, openDetails, focusKeyPrefix = "group/$groupId|grid", header = {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
        })
    }
}

// ------------------------------------------------------------------ server lists

@Composable
fun UserListSection(kind: UserListKind, title: String, appState: AppStateViewModel, openDetails: (String) -> Unit, signIn: () -> Unit) {
    val session by appState.session.collectAsStateWithLifecycle()
    if (session == null) {
        EmptyState(t("Sign in to see your") + " $title") { TvButton(t("Sign in"), Icons.AutoMirrored.Filled.Login, primary = true, onClick = signIn) }
        return
    }
    val vm: PagedViewModel = viewModel(key = "list_${kind.code}") {
        PagedViewModel({ p -> if (p == 1) CinemaApp.instance.repo.userList(kind, maxPages = 10) else emptyList() })
    }
    LaunchedEffect(Unit) { vm.reload() }
    var sort by rememberSaveable { mutableStateOf(com.cinematv.app.data.model.SortOption.ADDED) }
    PagedGrid(vm, appState, openDetails, sortLocal = sort, focusKeyPrefix = (if (kind == UserListKind.WATCH_LATER) "mylist" else "favorites") + "|grid", emptyText = if (title == t("My List")) t("Your My List is empty") else t("Your Favourites is empty"), header = {
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            SortRow(sort, allowServerOnly = false) { sort = it }
        }
    })
}

@Composable
fun HistorySection(appState: AppStateViewModel, openDetails: (String) -> Unit) {
    val vm: HistoryViewModel = viewModel()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val session by appState.session.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.paged.reload() }
    PagedGrid(
        vm.paged, appState,
        // A show opens its page already knowing the last episode watched (next one ready to play).
        openDetails = { id -> openDetails(vm.detailsFor(id)) },
        focusKeyPrefix = "history|grid",
        emptyText = t("Nothing watched yet"),
        showEpisode = true,
        episodePrefix = if (filter != "movies") t("Last watched") + ": " else "",
        header = {
            Column {
                Text(t("History"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    Chip(t("All"), filter == "all") { vm.setFilter("all") }
                    Chip(t("Movies"), filter == "movies") { vm.setFilter("movies") }
                    Chip(t("Series"), filter == "series") { vm.setFilter("series") }
                }
                if (session == null) Text(
                    t("Showing what was watched on this TV. Sign in to include the website and phone app."),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
    )
}

