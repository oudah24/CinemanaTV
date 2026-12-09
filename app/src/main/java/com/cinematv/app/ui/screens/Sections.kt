@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import androidx.compose.foundation.background
import com.cinematv.app.ui.t
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.layout.onPlaced
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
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
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.input.key.onPreviewKeyEvent

// ------------------------------------------------------------------ shared grid

/**
 * How a grid of posters follows the highlight, the way Home's rows do. The grid draws the highlight
 * ring itself (the cards only grow): moving to another line, the page slides that line under the
 * ring, which stays where it is (every line comes to rest at the same height, [park]; the first line
 * brings the page back to its very top); along a line, the ring glides to the next card. Holding
 * ▲/▼ slides the page along evenly ([PageGlide]). (The grid used to move only when the highlighted
 * card wasn't fully on screen: the highlight jumped down a line, then the page jumped up.)
 */
@Stable
private class GridGlide(
    /** Where a line comes to rest, from the grid's top (px). */
    val park: () -> Float,
    /** Where the first line of cards is with the page at its top (px). */
    val firstTop: () -> Float,
    /** Where the page's header is with the page at its top (px). */
    val headerTop: () -> Float,
) {
    val page = PageGlide()
    var grid: androidx.compose.ui.layout.LayoutCoordinates? = null
    private var focusedKey: Any? = null
    /** The highlighted card's picture, where it is now (in the grid). */
    private val card = mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    /** How far the ring still is from its place (it glides there along a line). Set at once, then animated. */
    private var error by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
    /** 0..1: the ring grows with the card you enter the grid on. */
    private var grow by mutableFloatStateOf(0f)
    private var shown by mutableStateOf(false)
    private var drawnAt: androidx.compose.ui.geometry.Offset? = null
    private var ringJob: kotlinx.coroutines.Job? = null

    /** A poster card's picture: the top of its cell, as wide as the cell, 3:2 tall. */
    private fun pictureOf(c: androidx.compose.ui.layout.LayoutCoordinates): androidx.compose.ui.geometry.Rect? {
        val g = grid ?: return null
        if (!g.isAttached || !c.isAttached) return null
        val r = g.localBoundingBoxOf(c, clipBounds = false)
        return androidx.compose.ui.geometry.Rect(r.left, r.top, r.right, r.top + r.width * 1.5f)
    }

    /** A highlighted card not laid out yet when it got the highlight: what to do once it is. */
    private var arrival: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null

    /** A card was laid out (each frame while the page moves): the highlighted one is followed. */
    fun placed(key: Any, c: androidx.compose.ui.layout.LayoutCoordinates) {
        if (key != focusedKey) return
        val r = pictureOf(c) ?: return
        card.value = r
        arrival?.let { arrival = null; it(r) }
    }

    /** The highlight came to a card: the page slides its line to its place, the ring goes to it. */
    fun focused(key: Any, c: androidx.compose.ui.layout.LayoutCoordinates?, firstLine: Boolean, state: androidx.compose.foundation.lazy.grid.LazyGridState, scope: kotlinx.coroutines.CoroutineScope) {
        focusedKey = key
        val go: (androidx.compose.ui.geometry.Rect) -> Unit = { r -> arrive(r, firstLine, state, scope) }
        val r = c?.let { pictureOf(it) }
        if (r == null) arrival = go else { arrival = null; go(r) }
    }

    private fun arrive(r: androidx.compose.ui.geometry.Rect, firstLine: Boolean, state: androidx.compose.foundation.lazy.grid.LazyGridState, scope: kotlinx.coroutines.CoroutineScope) {
        val before = drawnAt.takeIf { shown }
        card.value = r
        page.glide(scope, state, r.top - if (firstLine) firstTop() else park())
        val rest = androidx.compose.ui.geometry.Offset(r.left, r.top - page.remaining)
        ringJob?.cancel()
        // (set here, so the very next frame already draws the ring where it was)
        if (before == null) { error = androidx.compose.ui.geometry.Offset.Zero; grow = 0f; shown = true }
        else error = before - rest
        ringJob = scope.launch {
            launch { if (grow < 1f) androidx.compose.animation.core.animate(grow, 1f, animationSpec = Motion.Grow) { v, _ -> grow = v } }
            val from = error
            if (from != androidx.compose.ui.geometry.Offset.Zero) androidx.compose.animation.core.animate(
                androidx.compose.ui.geometry.Offset.VectorConverter, from, androidx.compose.ui.geometry.Offset.Zero, animationSpec = Motion.GlideOffset,
            ) { v, _ -> error = v }
        }
    }

    /** The highlight went to the page's header: no ring, and the page glides back to its top. */
    fun toHeader(c: androidx.compose.ui.layout.LayoutCoordinates?, state: androidx.compose.foundation.lazy.grid.LazyGridState, scope: kotlinx.coroutines.CoroutineScope) {
        hide()
        val g = grid ?: return
        if (c == null || !c.isAttached || !g.isAttached) return
        page.glide(scope, state, g.localBoundingBoxOf(c, clipBounds = false).top - headerTop())
    }

    /** No card of the grid is highlighted. */
    fun hide() {
        shown = false
        drawnAt = null
        focusedKey = null
        arrival = null
        ringJob?.cancel()
    }

    fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRing() {
        if (!shown) return
        val r = card.value ?: return
        val at = androidx.compose.ui.geometry.Offset(r.left, r.top - page.remaining) + error
        drawnAt = at
        val scale = 1f + (Motion.GROW - 1f) * grow
        val stroke = Ui.Ring.toPx()
        val out = Ui.RingGap.toPx() + stroke / 2
        val w = r.width * scale
        val h = r.height * scale
        val cx = at.x + r.width / 2
        val cy = at.y + r.height / 2
        val radius = Ui.RadiusM.toPx() * scale + out
        drawRoundRect(
            C.Focus,
            topLeft = androidx.compose.ui.geometry.Offset(cx - w / 2 - out, cy - h / 2 - out),
            size = androidx.compose.ui.geometry.Size(w + 2 * out, h + 2 * out),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke),
        )
    }
}

/** Where a grid's lines come to rest: 12 % down from its top, at least the room above a card. */
private fun gridPark(containerSize: Float, roomAbove: Float) = maxOf(containerSize * 0.12f, roomAbove)

/** Room a highlighted grid card needs above its picture: its growth, the ring, and a margin for the TV's edge. */
private val GRID_ROOM_ABOVE = 24.dp
/** A grid page's top padding above its header. */
private val GRID_PAD_TOP = 12.dp

/** A grid moves only as its [GridGlide] says (the toolkit's own "bring into view" would move it too). */
private object GridStill : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** Back glides over at most this many lines of cards; from further down the grid first jumps to [GLIDE_FROM_LINE]. */
private const val GLIDE_LINES_MAX = 8
private const val GLIDE_FROM_LINE = 4
/** Keys that wait while a grid glides back to its top. */
private val GLIDE_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_LEFT,
    android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
    android.view.KeyEvent.KEYCODE_NUMPAD_ENTER,
)

/**
 * Glides a grid back to its top the way a Home row glides back to its first card: quickly, slowing down
 * at the top (from far down it first jumps to a few lines from the top: no blur of dozens of rows).
 * [lead]: the lines before the cards (the header's), [columns]: cards in a line, [headerPx]: the
 * header's height. It ends exactly at the top.
 */
private suspend fun androidx.compose.foundation.lazy.grid.LazyGridState.glideToTop(lead: Int, columns: Int, headerPx: Int) {
    val cols = columns.coerceAtLeast(1)
    fun lineOf(index: Int) = if (index < lead) index else lead + (index - lead) / cols
    fun firstOf(line: Int) = if (line < lead) line else lead + (line - lead) * cols
    if (lineOf(firstVisibleItemIndex) > GLIDE_LINES_MAX) runCatching { scrollToItem(firstOf(GLIDE_FROM_LINE)) }
    val info = layoutInfo
    val spacing = info.mainAxisItemSpacing
    val cardH = info.visibleItemsInfo.firstOrNull { it.index >= lead }?.size?.height ?: 0
    val line = lineOf(firstVisibleItemIndex)
    // everything above the first line on screen, and the part of that line already scrolled past
    val above = (if (lead > 0 && line >= lead) headerPx + spacing else 0) + (line - lead).coerceAtLeast(0) * (cardH + spacing)
    val distance = above + firstVisibleItemScrollOffset
    if (distance > 0) runCatching {
        animateScrollBy(
            -distance.toFloat(),
            androidx.compose.animation.core.tween((260 + line * 40).coerceAtMost(600), easing = androidx.compose.animation.core.FastOutSlowInEasing),
        )
    }
    runCatching { scrollToItem(0) }
}

/** A grid's sizes its top needs (the header's height, the grid's size), kept as they're measured. */
private class GridTop { var headerPx = 0; var heightPx = 0; var widthPx by mutableIntStateOf(0) }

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
    replaced: Int = 0,                       // changes when a new order / filter replaced the list
) {
    val state = rememberLazyGridState()
    // the page's posters are got ready in the background (the ones further down before you get there)
    LaunchedEffect(items) { PosterWarmer.warm(items) }
    var seenReplaced by remember { mutableIntStateOf(replaced) }
    LaunchedEffect(replaced) {
        if (replaced != seenReplaced) { seenReplaced = replaced; runCatching { state.scrollToItem(0) } }
    }
    val count by rememberUpdatedState(items.size)
    // When the highlighted card disappears (removed from My List…), the highlight moves to its neighbour.
    var focusedId by remember { mutableStateOf<String?>(null) }
    var focusedIndex by remember { mutableIntStateOf(-1) }
    var gridHasFocus by remember { mutableStateOf(false) }
    var refocusIndex by remember { mutableIntStateOf(-1) }
    val refocus = remember { FocusRequester() }
    LaunchedEffect(items) {
        val gone = focusedId
        if (gone != null && items.none { it.id == gone } && items.isNotEmpty() && focusedIndex >= 0) {
            refocusIndex = focusedIndex.coerceAtMost(items.lastIndex)
            focusedId = null
            repeat(10) {
                kotlinx.coroutines.delay(60)
                if (runCatching { refocus.requestFocus() }.isSuccess && gridHasFocus) { refocusIndex = -1; return@LaunchedEffect }
            }
            refocusIndex = -1
        }
    }
    val nearEnd by rememberUpdatedState(onNearEnd)
    val scope = rememberCoroutineScope()
    val top = remember { FocusRequester() }
    // Chosen in the side menu: the highlight goes to the first card (as soon as the page has one).
    // Only the page that was chosen reacts (never the one fading out).
    val entry = PageEntry.stamp
    val section = LocalSection.current
    if (section != null) DisposableEffect(section) {
        PageEntry.grids += section
        onDispose { }
    }
    LaunchedEffect(entry, items.isNotEmpty()) {
        if (!PageEntry.pendingFor(section) || items.isEmpty()) return@LaunchedEffect
        repeat(20) { i ->
            kotlinx.coroutines.delay(if (i == 0) 60 else 100)
            if (!PageEntry.pendingFor(section)) return@LaunchedEffect      // you went back to the menu meanwhile
            if (gridHasFocus) { PageEntry.done(); return@LaunchedEffect }
            runCatching { state.scrollToItem(0) }
            runCatching { top.requestFocus() }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (count > 0 && last >= count - 12) nearEnd() }
    }
    // The page follows the highlight as Home's rows do (see GridGlide); the header and the first line
    // bring it back to its very top.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val top0 = remember { GridTop() }
    val hasHeader = header != null
    val padTop = if (hasHeader) GRID_PAD_TOP else 24.dp
    val gg = remember(density, hasHeader) {
        with(density) {
            GridGlide(
                park = { gridPark(top0.heightPx.toFloat(), GRID_ROOM_ABOVE.toPx()) },
                // the first line sits under the header and one gap
                firstTop = { padTop.toPx() + if (hasHeader) top0.headerPx + Ui.RowGap.toPx() else 0f },
                headerTop = { padTop.toPx() },
            )
        }
    }
    // as many cards in the first row as the grid has columns (the same sums as PosterCells)
    val firstRow = remember(top0.widthPx, edgeStart, density) {
        if (top0.widthPx <= 0) 0 else with(density) {
            PosterCells.columns(top0.widthPx - edgeStart.roundToPx() - Ui.Edge.roundToPx(), Ui.Gap.roundToPx(), Ui.Poster.roundToPx())
        }
    }
    // Back while scrolled down: the page glides back up to its top (as a Home row glides back to its
    // first card) and the highlight lands on the first card; the next Back goes Home.
    val scrolled by remember { derivedStateOf { state.firstVisibleItemIndex > 2 } }
    var returning by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = (scrolled || returning) && items.isNotEmpty()) {
        if (returning) return@BackHandler
        returning = true
        gg.hide()      // (the ring comes back on the first card)
        scope.launch {
            try {
                state.glideToTop(lead = if (header != null) 1 else 0, columns = firstRow, headerPx = top0.headerPx)
                repeat(10) {
                    if (runCatching { top.requestFocus() }.isSuccess) return@launch
                    androidx.compose.runtime.withFrameNanos { }
                }
            } finally {
                returning = false
            }
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides GridStill) {
    LazyVerticalGrid(
        // About the Home poster size, as many columns as fit, filling the whole width.
        columns = PosterCells,
        state = state,
        modifier = modifier.fillMaxSize()
            .onPlaced { gg.grid = it }
            .onFocusChanged { gridHasFocus = it.hasFocus; if (!it.hasFocus) gg.hide() }
            .onSizeChanged { top0.widthPx = it.width; top0.heightPx = it.height }
            // the grid's highlight ring, over the cards
            .drawWithContent { drawContent(); with(gg) { drawRing() } }
            // (while it glides back up, the arrows and OK wait: the highlight is about to land on the first card)
            .onPreviewKeyEvent { returning && it.nativeKeyEvent.keyCode in GLIDE_KEYS }
            .steadyHold(),
        // (without a header the first row is at the very top: room for its ring and the TV's edge)
        contentPadding = PaddingValues(start = edgeStart, end = Ui.Edge, top = padTop, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(Ui.Gap),
        verticalArrangement = Arrangement.spacedBy(Ui.RowGap),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) {
            val at = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
            Box(
                Modifier.onSizeChanged { top0.headerPx = it.height }
                    .onPlaced { at[0] = it }
                    .onFocusChanged { if (it.hasFocus) gg.toHeader(at[0], state, scope) }
            ) { header() }
        }
        itemsIndexed(items, key = { _, v -> v.id }) { i, v ->
            val at = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
            var m: Modifier = Modifier.animateItem(fadeInSpec = null)
                .onPlaced { at[0] = it; gg.placed(v.id, it) }
            m = m.onFocusChanged {
                if (it.hasFocus) {
                    focusedId = v.id; focusedIndex = i
                    gg.focused(v.id, at[0], firstLine = i < firstRow.coerceAtLeast(1), state, scope)
                }
            }
            if (i == 0) { m = m.focusRequester(top); if (firstFocus != null) m = m.focusRequester(firstFocus) }
            if (i == refocusIndex) m = m.focusRequester(refocus)
            // ▶ on the very last card stays (else it climbs to a card of the line above)
            if (i == items.lastIndex) m = m.focusProperties { end = FocusRequester.Cancel }
            // (the grid draws the ring: the card only grows)
            CompositionLocalProvider(LocalRowRing provides true) {
                PosterCard(
                    v, ar, modifier = m, width = null,
                    progress = progressOf(v.id), showEpisode = showEpisode, episodePrefix = episodePrefix,
                    subtitle = subtitleOf?.invoke(v),
                    focusKey = focusKeyPrefix?.let { "$it/${v.id}" }, onClick = { onClick(v) },
                )
            }
        }
        if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { footer() }
    }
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

/** Grid that pages through a loader (Movies / Series, a collection's titles). */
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
    liveItems: List<Video>? = null,      // when known, shown instead of the loaded pages (My List / Favourites)
) {
    val loaded by vm.items.collectAsStateWithLifecycle()
    val items = liveItems ?: loaded
    val replaced by vm.replaced.collectAsStateWithLifecycle()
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
        focusKeyPrefix = focusKeyPrefix, subtitleOf = subtitleOf, replaced = replaced,
    )
}

private fun sortPicker(selected: com.cinematv.app.data.model.SortOption, allowServerOnly: Boolean, onPick: (com.cinematv.app.data.model.SortOption) -> Unit) =
    Picker(
        t("Sort by"),
        com.cinematv.app.data.model.SortOption.entries.filter { allowServerOnly || !it.serverOnly }.map { it.name to t(it.label) },
        selected.name,
    ) { v -> onPick(com.cinematv.app.data.model.SortOption.valueOf(v)) }

// ------------------------------------------------------------------ SEARCH

/** What you've typed, on one plain line with a blinking cursor (display only: never highlighted). */
@Composable
private fun SearchText(query: String, modifier: Modifier = Modifier) {
    val blink = androidx.compose.animation.core.rememberInfiniteTransition(label = "cursor")
    val a by blink.animateFloat(1f, 0f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(600), androidx.compose.animation.core.RepeatMode.Reverse), label = "cursorA")
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (query.isEmpty()) Text(
            t("Search"), color = C.TextFaint, fontSize = 22.sp, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        else {
            // A long search shows its end (the letters being typed), faded where it's cut off.
            val rtlText = remember(query) { startsRightToLeft(query) }
            val cut = remember { IntArray(1) }
            val fade = with(androidx.compose.ui.platform.LocalDensity.current) { 28.dp.toPx() }
            Text(
                query, color = C.Text, fontSize = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                maxLines = 1, softWrap = false,
                style = MaterialTheme.typography.titleLarge.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                modifier = Modifier.weight(1f, fill = false)
                    .graphicsLayer { clip = true; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        if (cut[0] > 0 && size.width > 0f) {
                            val f = (fade / size.width).coerceIn(0f, 1f)
                            drawRect(
                                if (rtlText) Brush.horizontalGradient(0f to Color.Black, 1f - f to Color.Black, 1f to Color.Transparent)
                                else Brush.horizontalGradient(0f to Color.Transparent, f to Color.Black, 1f to Color.Black),
                                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                            )
                        }
                    }
                    // measured at its full length; what doesn't fit is cut at the start (the left for
                    // English, the right for Arabic)
                    .layout { m, c ->
                        val p = m.measure(c.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
                        val w = minOf(p.width, c.maxWidth)
                        cut[0] = p.width - w
                        layout(w, p.height) { p.place(if (rtlText) 0 else w - p.width, 0) }
                    },
            )
        }
        Box(Modifier.padding(start = 2.dp).width(2.dp).height(24.dp).graphicsLayer { alpha = a }.background(C.Accent))
    }
}

/** Whether a text reads right to left: its first letter is Arabic (as the text's own direction is decided). */
private fun startsRightToLeft(s: String): Boolean {
    for (ch in s) when (Character.getDirectionality(ch)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
    }
    return false
}

/**
 * A suggestion above the results (the word you typed, an earlier search, or a completion): what you
 * typed in normal text, the rest in bold. OK searches it.
 */
@Composable
private fun SuggestionChip(text: String, typed: String, recent: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val fg = if (focused) Color.Black else C.Text
    val label = remember(text, typed) {
        androidx.compose.ui.text.buildAnnotatedString {
            val n = if (typed.isNotBlank() && text.startsWith(typed, ignoreCase = true)) typed.length else 0
            append(text.substring(0, n))
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
            append(text.substring(n))
            pop()
        }
    }
    val bg by androidx.compose.animation.animateColorAsState(
        if (focused) Color.White else C.SurfaceHi, androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "suggestionBg",
    )
    Row(
        modifier.clip(Ui.Pill).background(bg)
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (recent) {
            Icon(Icons.Default.History, null, tint = if (focused) Color.Black else C.TextDim, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label, color = fg, maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.labelLarge.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
        )
    }
}

/** One of All / Movies / Series above the results: plain words with the count; the chosen one is white. */
@Composable
private fun FilterTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val bg by androidx.compose.animation.animateColorAsState(
        if (focused) Color.White else Color.Transparent, androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "tabBg",
    )
    Text(
        text, maxLines = 1, softWrap = false,
        color = when { focused -> Color.Black; selected -> C.Text; else -> C.TextDim },
        style = MaterialTheme.typography.titleSmall.copy(
            fontWeight = if (selected || focused) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Medium,
        ),
        modifier = modifier.clip(Ui.Pill).background(bg)
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Title text reduced to plain words for suggestions: lower case, no punctuation ("House M.D." → "house md"). */
private fun suggestionWords(title: String): List<String> =
    title.lowercase()
        .replace(Regex("""\(.*?\)|\[.*?\]"""), " ")
        .replace(Regex("""[.'’]"""), "")
        .split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.isNotBlank() }

/**
 * Search-engine style suggestions that complete what you're typing ("hou" → "house",
 * "house of the dragon", "house md"…), built from the words of the titles found so far: first the
 * completed word, then the phrases that start with it, best matches first. At most 4 words each.
 */
private fun completionsFor(query: String, items: List<Video>): List<String> {
    val typed = suggestionWords(query)
    if (typed.isEmpty()) return emptyList()
    val qNorm = typed.map { normalizeForSearch(it) }
    val lastPartial = qNorm.last()
    val words = mutableMapOf<String, Int>()          // completed word → how often
    val phrases = LinkedHashMap<String, Int>()       // phrase → best (lowest) result rank
    items.take(40).forEachIndexed { rank, v ->
        for (title in listOf(v.title(false), v.title(true)).distinct()) {
            val w = suggestionWords(title)
            val n = w.map { normalizeForSearch(it) }
            for (start in n.indices) {
                if (start + qNorm.size > n.size) break
                // earlier words must match exactly, the last one only needs to start the same
                val ok = qNorm.indices.all { k -> if (k < qNorm.lastIndex) n[start + k] == qNorm[k] else n[start + k].startsWith(lastPartial) }
                if (!ok) continue
                val wordEnd = start + qNorm.size
                val completedWord = w.subList(start, wordEnd).joinToString(" ")
                words[completedWord] = (words[completedWord] ?: 0) + 1
                // one phrase per title: the typed words plus up to 3 more ("house of the dragon")
                val end = minOf(w.size, wordEnd + 3)
                if (end > wordEnd) {
                    val phrase = w.subList(start, end).joinToString(" ")
                    phrases[phrase] = minOf(phrases[phrase] ?: Int.MAX_VALUE, rank)
                }
                break
            }
        }
    }
    val q = query.trim().lowercase()
    val out = LinkedHashSet<String>()
    words.entries.sortedByDescending { it.value }.take(2).forEach { out += it.key }
    phrases.entries.sortedBy { it.value }.forEach { out += it.key }
    // Nothing completes the word (e.g. it only appears inside titles): suggest the best titles found.
    if (out.isEmpty()) items.take(4).forEach { v -> suggestionWords(v.title(false)).take(4).joinToString(" ").takeIf { it.isNotBlank() }?.let { out += it } }
    return out.filter { it != q && !oddWords(it) }.take(5)
}

/** Transliterations with accents ("ja õigus") look like typos as suggestions: left out. */
private fun oddWords(phrase: String): Boolean = phrase.any { it in '\u00C0'..'\u024F' }

@Composable
fun SearchSection(appState: AppStateViewModel, openDetails: (String) -> Unit) {
    val vm: SearchViewModel = viewModel()
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val progress by appState.progress.collectAsStateWithLifecycle()
    val ar = settings.preferArabicTitles
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val firstKey = remember { FocusRequester() }
    val systemKey = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    // the key used last (only keys on screen; the first letter when none is known)
    val kbMemory = remember { FocusMemory() }
    // Keyboard letters: the ones used last, else the app's language.
    val arabic = when (settings.keyboardLang) { "ar" -> true; "en" -> false; else -> settings.arabicUi }
    // The TV's own keyboard (voice typing), only from the ⌨ key: a text field takes the place of the
    // typed line, gets the highlight and opens the keyboard; leaving it puts the typed line back.
    var system by remember { mutableStateOf(false) }
    var fieldHadFocus by remember { mutableStateOf(false) }
    // All / Movies / Series: just a view of the same results (instant, nothing reloads).
    var tab by rememberSaveable { mutableStateOf("all") }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (!FocusRestore.pendingFor("search")) { kotlinx.coroutines.delay(60); runCatching { firstKey.requestFocus() } } }
    LaunchedEffect(system) {
        if (!system) return@LaunchedEffect
        fieldHadFocus = false
        // the field appears on the next frame: it takes the highlight as soon as it's there, then the keyboard opens
        repeat(20) {
            kotlinx.coroutines.delay(50)
            if (runCatching { fieldFocus.requestFocus() }.isSuccess && fieldHadFocus) {
                keyboard?.show()
                return@LaunchedEffect
            }
        }
        system = false     // (never happens: the field couldn't take the highlight)
    }
    fun closeSystem() { keyboard?.hide(); system = false; vm.submit(); runCatching { systemKey.requestFocus() } }
    fun saveRecent(q: String) {
        val clean = q.trim()
        if (clean.length >= 2) appState.update { it.copy(recentSearches = (listOf(clean) + it.recentSearches.filter { r -> !r.equals(clean, true) }).take(8)) }
    }
    val open: (String) -> Unit = { id -> saveRecent(query); openDetails(id) }
    val items = results.items
    val typed = query.trim()
    // Suggestions, in one row: the word you typed first, then your own earlier searches that start the
    // same way, then completions from the titles found. Nothing typed: your recent searches.
    val recentMatches = remember(settings.recentSearches, typed) {
        if (typed.isBlank()) settings.recentSearches.take(6)
        else settings.recentSearches.filter { it.startsWith(typed, ignoreCase = true) && !it.equals(typed, true) }.take(2)
    }
    val completions = remember(items, typed, recentMatches) {
        if (typed.length < 2) emptyList()
        else completionsFor(typed, items).filter { c -> recentMatches.none { it.equals(c, true) } }.take(5 - recentMatches.size)
    }
    val chips = remember(typed, recentMatches, completions) {
        (listOfNotNull(typed.takeIf { it.isNotBlank() }?.let { it to false }) + recentMatches.map { it to true } + completions.map { it to false })
            .distinctBy { it.first.lowercase() }
    }
    val movies = remember(items) { items.filter { !(it.isSeries || it.isEpisode) } }
    val series = remember(items) { items.filter { it.isSeries || it.isEpisode } }
    val shown = when (tab) { "movies" -> movies; "series" -> series; else -> items }
    // the first results' posters are got ready once the results settle (not for every letter typed)
    LaunchedEffect(shown) { kotlinx.coroutines.delay(400); PosterWarmer.warm(shown.take(12)) }
    val prog: (String) -> Float? = { progress[it]?.takeIf { p -> p.isInProgress }?.fraction }
    val showTabs = typed.isNotBlank() && items.isNotEmpty()
    // Back from the suggestions or results returns to the keyboard; the next Back goes Home.
    var resultsFocused by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = resultsFocused) {
        if (!kbMemory.requestLast()) runCatching { firstKey.requestFocus() }
    }
    val gridState = rememberLazyGridState()
    LaunchedEffect(tab, typed) { runCatching { gridState.scrollToItem(0) } }

    Row(Modifier.fillMaxSize().padding(start = Ui.Edge, top = Ui.EdgeTop)) {
        // ---------- what you typed, and the keyboard ----------
        // Coming back from the results lands on the key you used last (see [kbMemory]).
        Column(Modifier.width(KEYBOARD_WIDTH).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (system) OutlinedTextField(
                        value = query, onValueChange = vm::onQuery, singleLine = true,
                        placeholder = { Text(t("Search")) },
                        colors = tvTextFieldColors(), shape = Ui.ShapeM,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { closeSystem() }, onNext = { closeSystem() }, onDone = { closeSystem() }, onGo = { closeSystem() },
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus)
                            // (its first report, before it ever had the highlight, isn't a "left the field")
                            .onFocusChanged {
                                if (it.isFocused) fieldHadFocus = true
                                else if (fieldHadFocus && system) { system = false; vm.submit() }
                            },
                    )
                    else SearchText(query, Modifier.padding(horizontal = 6.dp))
                }
                Spacer(Modifier.width(8.dp))
                val phoneKey = remember { FocusRequester() }
                SearchLineKeys(
                    arabic = arabic,
                    onToggleLanguage = { appState.update { it.copy(keyboardLang = if (arabic) "en" else "ar") } },
                    onSystemKeyboard = { system = true },
                    systemKey = systemKey,
                    memory = kbMemory,
                    // what's typed on the phone shows here as it's typed; its Search key searches
                    onPhone = {
                        PhoneTyping.open(PhoneRequest(PhoneKind.SEARCH, returnTo = phoneKey, onEvent = { e ->
                            when (e) {
                                is PhoneEvent.Text -> vm.onQuery(e.text)
                                PhoneEvent.Done -> { PhoneTyping.close(); vm.submit() }
                                else -> Unit
                            }
                        }))
                    },
                    phoneKey = phoneKey,
                )
            }
            Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(1.dp).background(C.TextFaint.copy(alpha = 0.6f)))
            Spacer(Modifier.height(16.dp))
            SearchKeyboard(
                arabic = arabic,
                onType = { k -> vm.onQuery(query + k) },
                onBackspace = { if (query.isNotEmpty()) vm.onQuery(query.dropLast(1)) },
                onClear = { vm.onQuery("") },
                firstKey = firstKey,
                memory = kbMemory,
            )
        }
        Spacer(Modifier.width(36.dp))
        // ---------- suggestions and results ----------
        // ◀ (▶ in Arabic) out of them always goes back to the keyboard, never past it to the side menu.
        Column(
            Modifier.weight(1f).fillMaxHeight().onFocusChanged { resultsFocused = it.hasFocus }
                .focusProperties {
                    exit = { dir ->
                        when (dir) {
                            (if (rtl) FocusDirection.Right else FocusDirection.Left) -> kbMemory.target("K0:0")
                            FocusDirection.Up, FocusDirection.Down -> FocusRequester.Cancel
                            else -> FocusRequester.Default
                        }
                    }
                }
                .focusGroup()
        ) {
            // one row of suggestions (always the same height, so the results never move up or down)
            Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.CenterStart) {
                if (chips.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(end = Ui.Edge),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    chips.forEach { (c, recent) ->
                        key(c) {
                            SuggestionChip(c, typed, recent) {
                                if (c != typed) vm.onQuery(c)
                                vm.submit()
                            }
                        }
                    }
                }
            }
            // a small heading over the results: All / Movies / Series with how many of each
            Row(
                Modifier.fillMaxWidth().height(44.dp).padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showTabs) {
                    listOf("all" to t("All"), "movies" to t("Movies"), "series" to t("Series")).forEach { (k, label) ->
                        val count = when (k) { "movies" -> movies.size; "series" -> series.size; else -> items.size }
                        FilterTab("$label \u2066$count\u2069", tab == k) { tab = k }
                    }
                    if (results.loading) InlineSpinner(Modifier.padding(start = 6.dp))
                }
            }
            Box(Modifier.weight(1f)) {
                when {
                    typed.isBlank() -> EmptyState(Icons.Default.Search, t("Type a title to search Cinemana"))
                    items.isEmpty() && results.loading -> Column(Modifier.padding(end = Ui.Edge, top = 12.dp)) { SkeletonGrid() }
                    // one letter: too little to search well; the suggestions and recent searches help instead
                    items.isEmpty() && typed.length < 2 -> EmptyState(Icons.Default.Search, t("Keep typing to search"))
                    items.isEmpty() && results.error != null -> EmptyState(Icons.Default.CloudOff, results.error.orEmpty())
                    items.isEmpty() -> EmptyState(Icons.Default.SearchOff, t("No results for") + " “$typed”")
                    // the chosen tab has nothing while the others do: say so (the heading shows the counts)
                    shown.isEmpty() -> EmptyState(Icons.Default.SearchOff, (if (tab == "movies") t("No movies for") else t("No series for")) + " “$typed”")
                    else -> CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides GridStill) {
                        // the results follow the highlight as every grid does (see GridGlide)
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val scope = rememberCoroutineScope()
                        val size = remember { intArrayOf(0, 0) }
                        val gg = remember(density) {
                            with(density) {
                                GridGlide(park = { gridPark(size[1].toFloat(), GRID_ROOM_ABOVE.toPx()) }, firstTop = { 16.dp.toPx() }, headerTop = { 16.dp.toPx() })
                            }
                        }
                        // how many cards a line holds (the same sums as PosterCells)
                        fun columns() = with(density) {
                            if (size[0] <= 0) 1 else PosterCells.columns(size[0] - Ui.Edge.roundToPx(), Ui.Gap.roundToPx(), Ui.Poster.roundToPx())
                        }
                        LazyVerticalGrid(
                            columns = PosterCells,
                            state = gridState,
                            modifier = Modifier.fillMaxSize()
                                .onPlaced { gg.grid = it }
                                .onSizeChanged { size[0] = it.width; size[1] = it.height }
                                .onFocusChanged { if (!it.hasFocus) gg.hide() }
                                .drawWithContent { drawContent(); with(gg) { drawRing() } }
                                .steadyHold(),
                            contentPadding = PaddingValues(end = Ui.Edge, bottom = Ui.Edge, top = 16.dp),     // room for the highlight ring
                            horizontalArrangement = Arrangement.spacedBy(Ui.Gap),
                            verticalArrangement = Arrangement.spacedBy(Ui.RowGap),
                        ) {
                            itemsIndexed(shown, key = { _, v -> v.id }) { i, v ->
                                val at = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
                                CompositionLocalProvider(LocalRowRing provides true) {
                                    PosterCard(
                                        v, ar, width = null, progress = prog(v.id),
                                        modifier = Modifier
                                            .onPlaced { at[0] = it; gg.placed(v.id, it) }
                                            .onFocusChanged { if (it.hasFocus) gg.focused(v.id, at[0], firstLine = i < columns(), gridState, scope) }
                                            .then(if (i == shown.lastIndex) Modifier.focusProperties { end = FocusRequester.Cancel } else Modifier),
                                        focusKey = "search|grid/${v.id}", onClick = { open(v.id) },
                                    )
                                }
                            }
                        }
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
        PagedViewModel({ p -> if (p == 1) CinemaApp.instance.repo.userListCached(kind, maxPages = 10, maxAgeMs = 30_000L) else emptyList() })
    }
    LaunchedEffect(Unit) { vm.reload() }
    // The live copy: a title removed (here or anywhere else) disappears at once, an added one appears.
    val live by CinemaApp.instance.repo.listFlow(kind).collectAsStateWithLifecycle()
    DisposableEffect(kind) {
        QuickOptions.onListPage = kind
        onDispose { if (QuickOptions.onListPage == kind) QuickOptions.onListPage = null }
    }
    var sort by rememberSaveable { mutableStateOf(com.cinematv.app.data.model.SortOption.ADDED) }
    var picker by remember { mutableStateOf<Picker?>(null) }
    Box(Modifier.fillMaxSize()) {
        PagedGrid(vm, appState, openDetails, sortLocal = sort, liveItems = live, focusKeyPrefix = (if (kind == UserListKind.WATCH_LATER) "mylist" else "favorites") + "|grid", emptyText = if (title == t("My List")) t("Your My List is empty") else t("Your Favourites is empty"), header = {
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
    // Where you are in each show, as on the Continue watching cards: "Up next: S1 · E20", "S1 · E19 · 18m left", "Watched".
    val state = remember(progress) { { v: Video -> historyState(v, vm.showIdOf(v.id), progress) } }
    val histItems by vm.paged.items.collectAsStateWithLifecycle()
    val byId = remember(histItems) { histItems.associateBy { it.id } }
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
            progressOf = { id -> byId[id]?.let { state(it).second } },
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
            p?.isInProgress == true -> com.cinematv.app.ui.Labels.minutesLeft(p) to p.fraction
            p?.isFinished == true -> t("Watched") to null
            else -> null to null
        }
    }
    val entries = progress.values.filter { it.seriesId == showId }
    val latest = entries.filter { it.isInProgress || it.upNext }.maxByOrNull { it.updatedAt }
    // the same lines as the Continue watching cards
    val ep = com.cinematv.app.ui.Labels.episode(latest?.season ?: 0, latest?.episode ?: 0)
    return when {
        latest == null -> null to null
        latest.upNext -> (t("Up next") + ": " + ep) to null
        else -> (ep + com.cinematv.app.ui.Labels.SEP + com.cinematv.app.ui.Labels.minutesLeft(latest)) to latest.fraction
    }
}
