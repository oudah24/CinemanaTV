@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.screens

import com.cinematv.app.attempt
import com.cinematv.app.ui.t
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.relocation.bringIntoView as askParentToShow
import com.cinematv.app.ui.components.GlidingSpec
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.components.tryFocus
import com.cinematv.app.ui.components.*
import com.cinematv.app.ui.theme.Ui
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onPlaced

// The grid of titles every list page uses (Browse, a category, My List, History, a person's page): its rows, how it
// glides, its header, its pages loaded as you go. Until 1.65 in Sections.kt.

/**
 * How a grid follows the highlight: every line comes to rest at the same place ([gridPark]: 12 % down, at least
 * the room a card needs above its picture: it grows when highlighted, with the ring around it, and TVs often
 * hide a sliver of the screen's edges), so each press up or down moves the page by one line, as Home's rows move
 * (#262). Until 1.50 the page stood still while the highlight went down the lines on screen, then jumped most of
 * a screen at once: two or three lines of cards had to be made in the middle of that glide, and it stuttered.
 * The first line and the header bring the page back to its very top ([FromPageTop]); at the end, where the grid
 * can't go further, the last lines stay as they are, whole (the grid's bottom padding).
 */
private class GridPivot(private val roomAbove: Float) : GlidingSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        offset - gridPark(containerSize, roomAbove)
}

/** Where a grid parks what it brings into view: 12 % down from its top, at least the room above a card. */
private fun gridPark(containerSize: Float, roomAbove: Float) = maxOf(containerSize * 0.12f, roomAbove)

@Composable
internal fun rememberGridPivot(): androidx.compose.foundation.gestures.BringIntoViewSpec {
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(density) { with(density) { GridPivot(GRID_ROOM_ABOVE.toPx()) } }
}

/**
 * A grid's scroll state that makes the lines ahead (a screen's worth) in the quiet moments between presses,
 * their pictures included, and keeps the ones just passed (half a screen): a line arriving on screen is ready,
 * so the glide doesn't stall while it's being made (#262).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun rememberGridState(): androidx.compose.foundation.lazy.grid.LazyGridState {
    val window = remember { com.cinematv.app.ui.components.aheadWindow(keepPassed = true) }
    return rememberLazyGridState(cacheWindow = window)
}

/** Room a highlighted grid card needs above its picture: its growth, the ring, and a margin for the TV's edge. */
private val GRID_ROOM_ABOVE = 24.dp
/** A grid page's top padding above its header. */
private val GRID_PAD_TOP = 12.dp

/**
 * The top of a grid page comes back whole. When the page's header (its title and buttons) or a card
 * of the first row asks to be brought into view, the grid is asked for the page itself, from its top
 * ([pageTop]: where the page's top is, from this item's top): it glides right back to where the page
 * started, and eases out exactly there. The grid parks what it brings into view a little way down
 * ([park]: that place, less the grid's top padding), so the rect starts that far below the page's
 * top; it's taller than the screen, so it never counts as already in view (except at the very top,
 * where there's nothing to move). Without it the grid parked the buttons or the first row like any
 * other card, a little higher than where they start, and the title stayed cut off.
 */
private class FromPageTop(var pageTop: () -> Float, var park: () -> Float) : androidx.compose.ui.Modifier.Node(),
    androidx.compose.ui.relocation.BringIntoViewModifierNode, androidx.compose.ui.node.LayoutAwareModifierNode {
    // Nothing to scroll here: the grid above does it, asked for the page's top instead of the item (done as Compose's
    // own `BringIntoViewResponderNode` passed a responder's rect on, which this was until 1.65: nothing before it's
    // first placed, then the item's rect in this node's space, its top and bottom replaced; read in the 1.10.3 classes).
    override val shouldAutoInvalidate: Boolean get() = false
    private var placed = false
    override fun onPlaced(coordinates: androidx.compose.ui.layout.LayoutCoordinates) { placed = true }
    override suspend fun bringIntoView(
        childCoordinates: androidx.compose.ui.layout.LayoutCoordinates, boundsProvider: () -> androidx.compose.ui.geometry.Rect?,
    ) = askParentToShow bounds@{
        if (!isAttached || !placed || !childCoordinates.isAttached) return@bounds null
        val rect = boundsProvider() ?: return@bounds null
        val own = rect.translate(requireLayoutCoordinates().localBoundingBoxOf(childCoordinates, false).topLeft)
        val top = pageTop() + park()
        androidx.compose.ui.geometry.Rect(own.left, top, own.right, top + 100_000f)
    }
}

private data class FromPageTopElement(val pageTop: () -> Float, val park: () -> Float) :
    androidx.compose.ui.node.ModifierNodeElement<FromPageTop>() {
    override fun create() = FromPageTop(pageTop, park)
    override fun update(node: FromPageTop) { node.pageTop = pageTop; node.park = park }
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
    if (lineOf(firstVisibleItemIndex) > GLIDE_LINES_MAX) attempt { scrollToItem(firstOf(GLIDE_FROM_LINE)) }
    val info = layoutInfo
    val spacing = info.mainAxisItemSpacing
    val cardH = info.visibleItemsInfo.firstOrNull { it.index >= lead }?.size?.height ?: 0
    val line = lineOf(firstVisibleItemIndex)
    // everything above the first line on screen, and the part of that line already scrolled past
    val above = (if (lead > 0 && line >= lead) headerPx + spacing else 0) + (line - lead).coerceAtLeast(0) * (cardH + spacing)
    val distance = above + firstVisibleItemScrollOffset
    if (distance > 0) attempt {
        animateScrollBy(
            -distance.toFloat(),
            androidx.compose.animation.core.tween((260 + line * 40).coerceAtMost(600), easing = androidx.compose.animation.core.FastOutSlowInEasing),
        )
    }
    attempt { scrollToItem(0) }
}

/** A grid's sizes its top needs (the header's height, the grid's size), kept as they're measured. */
private class GridTop { var headerPx = 0; var heightPx = 0; var widthPx by mutableIntStateOf(0) }

/**
 * What a grid card says on its picture besides the title (nothing is written under the cards), as the
 * Continue watching cards do: a badge in the top corner (UP NEXT, WATCHED) and, at the bottom, where
 * you are: the episode ([label]) at the start, the bar of a title under way ([progress]) and the time
 * left at the far end.
 */
class CardSigns(
    val badge: String? = null, val time: String? = null, val watched: Boolean = false,
    val progress: Float = 0f, val label: String? = null,
)

/**
 * A page's grid of titles' wide cards (see [BannerCard]), as many across as fit at about Home's card
 * size. [signsOf]: what a card says on its picture (History: where you are in each show).
 */
@Composable
fun VideoGrid(
    items: List<Video>,
    ar: Boolean,
    onClick: (Video) -> Unit,
    modifier: Modifier = Modifier,
    onNearEnd: () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    firstFocus: FocusRequester? = null,
    footer: (@Composable () -> Unit)? = null,
    focusKeyPrefix: String? = null,
    edgeStart: androidx.compose.ui.unit.Dp = Ui.Edge,
    signsOf: ((Video) -> CardSigns)? = null,
    replaced: Int = 0,                       // changes when a new order / filter replaced the list
) {
    val state = rememberGridState()
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    // the page's posters are got ready in the background (the ones further down before you get there)
    LaunchedEffect(items) { PosterWarmer.warm(items, cardLogos = signsOf != null, soon = 12) }
    var seenReplaced by remember { mutableIntStateOf(replaced) }
    LaunchedEffect(replaced) {
        if (replaced != seenReplaced) { seenReplaced = replaced; attempt { state.scrollToItem(0) } }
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
                if (refocus.tryFocus() && gridHasFocus) { refocusIndex = -1; return@LaunchedEffect }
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
            attempt { state.scrollToItem(0) }
            runCatching { top.requestFocus() }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (count > 0 && last >= count - 12) nearEnd() }
    }
    // The header and the first row always bring the page back to its very top (see FromPageTop).
    val density = androidx.compose.ui.platform.LocalDensity.current
    val top0 = remember { GridTop() }
    val headerTop = remember(density) {
        val park = { with(density) { gridPark(top0.heightPx.toFloat(), GRID_ROOM_ABOVE.toPx()) - GRID_PAD_TOP.toPx() } }
        FromPageTopElement(pageTop = { 0f }, park = park)
    }
    val rowTop = remember(density) {
        val park = { with(density) { gridPark(top0.heightPx.toFloat(), GRID_ROOM_ABOVE.toPx()) - GRID_PAD_TOP.toPx() } }
        // the page's top is the header and one gap above the first row
        FromPageTopElement(pageTop = { -(top0.headerPx + with(density) { Ui.RowGap.toPx() }) }, park = park)
    }
    // as many cards in the first row as the grid has columns (the same sums as WideCells)
    val firstRow = remember(top0.widthPx, edgeStart, density) {
        if (top0.widthPx <= 0) 0 else with(density) {
            WideCells.columns(top0.widthPx - edgeStart.roundToPx() - Ui.Edge.roundToPx(), Ui.Gap.roundToPx(), Ui.Wide.roundToPx())
        }
    }
    // Back while scrolled down: the page glides back up to its top (as a Home row glides back to its
    // first card) and the highlight lands on the first card; the next Back goes Home.
    val scrolled by remember { derivedStateOf { state.firstVisibleItemIndex > 2 } }
    var returning by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = (scrolled || returning) && items.isNotEmpty()) {
        if (returning) return@BackHandler
        returning = true
        scope.launch {
            try {
                state.glideToTop(lead = if (header != null) 1 else 0, columns = firstRow, headerPx = top0.headerPx)
                repeat(10) {
                    if (top.tryFocus()) return@launch
                    androidx.compose.runtime.withFrameNanos { }
                }
            } finally {
                returning = false
            }
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberGridPivot()) {
    LazyVerticalGrid(
        // About the Home card size, as many columns as fit, filling the whole width.
        columns = WideCells,
        state = state,
        modifier = modifier.fillMaxSize().onFocusChanged { gridHasFocus = it.hasFocus }
            .onSizeChanged { top0.widthPx = it.width; top0.heightPx = it.height }
            // (while it glides back up, the arrows and OK wait: the highlight is about to land on the first card)
            .onPreviewKeyEvent { returning && it.nativeKeyEvent.keyCode in GLIDE_KEYS }
            .steadyHold(),
        // (without a header the first row is at the very top: room for its ring and the TV's edge)
        contentPadding = PaddingValues(start = edgeStart, end = Ui.Edge, top = if (header != null) GRID_PAD_TOP else 24.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(Ui.Gap),
        verticalArrangement = Arrangement.spacedBy(Ui.RowGap),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.onSizeChanged { top0.headerPx = it.height }.then(headerTop)) { header() }
        }
        itemsIndexed(items, key = { _, v -> v.id }) { i, v ->
            var m: Modifier = Modifier.animateItem(fadeInSpec = null)
            if (header != null && i < firstRow) m = m.then(rowTop)
            m = m.onFocusChanged { if (it.hasFocus) { focusedId = v.id; focusedIndex = i } }
            if (i == 0) { m = m.focusRequester(top); if (firstFocus != null) m = m.focusRequester(firstFocus) }
            if (i == refocusIndex) m = m.focusRequester(refocus)
            // ▶ on the very last card stays (else it climbs to a card of the line above); ◀ in Arabic
            if (i == items.lastIndex) m = m.focusProperties { towardEnd(rtl, FocusRequester.Cancel) }
            val signs = signsOf?.invoke(v)
            BannerCard(
                v, ar, modifier = m, width = null,
                badge = signs?.badge, time = signs?.time, label = signs?.label, progress = signs?.progress ?: 0f, titleTop = signs != null,
                badgeIcon = if (signs?.watched == true) Icons.Default.CheckCircle else null,
                focusKey = focusKeyPrefix?.let { "$it/${v.id}" }, onClick = { onClick(v) },
            )
        }
        if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { footer() }
    }
    }
}

/** Page title + one bar of filter buttons ("Genre: All ▾", "Sort by: Newest ▾"). */
@Composable
internal fun GridHeader(title: String, sub: String? = null, filters: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.padding(top = 20.dp, bottom = 6.dp)) {
        Text(title, style = com.cinematv.app.ui.theme.Txt.pageHeading)
        sub?.let { Text(it, style = com.cinematv.app.ui.theme.Txt.listNote, modifier = Modifier.padding(top = 2.dp)) }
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
    sortLocal: com.cinematv.app.data.model.SortOption? = null,
    emptyText: String = t("Nothing here yet"),
    focusKeyPrefix: String? = null,
    signsOf: ((Video) -> CardSigns)? = null,
    edgeStart: androidx.compose.ui.unit.Dp = Ui.Edge,
    liveItems: List<Video>? = null,      // when known, shown instead of the loaded pages (My List / Favourites)
) {
    val loaded by vm.items.collectAsStateWithLifecycle()
    val items = liveItems ?: loaded
    val replaced by vm.replaced.collectAsStateWithLifecycle()
    val st by vm.state.collectAsStateWithLifecycle()
    val settings by appState.settings.collectAsStateWithLifecycle()
    val shown = remember(items, sortLocal) { sortLocal?.local(items) ?: items }
    val s = st
    if (s is Load.Err && items.isEmpty()) {
        Column(Modifier.padding(start = edgeStart)) { header?.invoke(); ErrorState(s.message) { vm.reload() } }
        return
    }
    // The grid (and its header with the filters) stays on screen while loading, so focus is never lost.
    val loadingFooter: @Composable () -> Unit = { SkeletonGrid() }
    val emptyFooter: @Composable () -> Unit = { EmptyState(Icons.Default.Movie, emptyText) }
    val footer: (@Composable () -> Unit)? =
        if (items.isNotEmpty()) null else if (s is Load.Loading) loadingFooter else emptyFooter
    VideoGrid(
        shown, settings.preferArabicTitles, { openDetails(it.id) },
        onNearEnd = { vm.loadMore() }, header = header, footer = footer,
        focusKeyPrefix = focusKeyPrefix, signsOf = signsOf, replaced = replaced, edgeStart = edgeStart,
    )
}
