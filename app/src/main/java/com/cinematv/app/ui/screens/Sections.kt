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
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.relocation.bringIntoView as askParentToShow
import com.cinematv.app.ui.components.GlidingSpec
import com.cinematv.app.ui.components.goTo
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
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
import com.cinematv.app.ui.components.tryFocus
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onPlaced

// (compiled once: suggestions are worked out for every title found at every key pressed)
private val IN_BRACKETS = Regex("""\(.*?\)|\[.*?\]""")
private val DOTS_APOSTROPHES = Regex("""[.'’]""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

// ------------------------------------------------------------------ shared grid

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
private fun rememberGridPivot(): androidx.compose.foundation.gestures.BringIntoViewSpec {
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
private fun rememberGridState(): androidx.compose.foundation.lazy.grid.LazyGridState {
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
    // the page's posters are got ready in the background (the ones further down before you get there)
    LaunchedEffect(items) { PosterWarmer.warm(items, cardLogos = signsOf != null) }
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
            runCatching { state.scrollToItem(0) }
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
            // ▶ on the very last card stays (else it climbs to a card of the line above)
            if (i == items.lastIndex) m = m.focusProperties { end = FocusRequester.Cancel }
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
private fun GridHeader(title: String, sub: String? = null, filters: @Composable RowScope.() -> Unit = {}) {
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
            t("Search"), color = C.TextFaint, style = com.cinematv.app.ui.theme.Txt.pageHeading.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        else {
            // A long search shows its end (the letters being typed), faded where it's cut off.
            val rtlText = remember(query) { startsRightToLeft(query) }
            val cut = remember { IntArray(1) }
            val fade = with(androidx.compose.ui.platform.LocalDensity.current) { 28.dp.toPx() }
            Text(
                query, color = C.Text,
                maxLines = 1, softWrap = false,
                style = com.cinematv.app.ui.theme.Txt.pageHeading.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, textDirection = androidx.compose.ui.text.style.TextDirection.Content,
                ),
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
        Box(Modifier.padding(start = 2.dp).width(2.dp).height(28.dp).graphicsLayer { alpha = a }.background(C.Accent))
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
 * A suggestion above the results (the word you typed, an earlier search, or a completion): plain words
 * after a small icon (an earlier search: the clock; the others: the magnifier), what you typed in normal
 * weight and the rest in bold; highlighted, a white pill. OK searches it.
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
        if (focused) Color.White else Color.Transparent, androidx.compose.animation.core.tween(Motion.HIGHLIGHT_MS), label = "suggestionBg",
    )
    Row(
        modifier.clip(Ui.Pill).drawBehind { drawRect(bg) }
            .pageSpot().clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (recent) Icons.Default.History else Icons.Default.Search, null, tint = if (focused) Color.Black else C.TextDim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            label, color = fg, maxLines = 1, softWrap = false,
            style = com.cinematv.app.ui.theme.Txt.listLine.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
        )
    }
}

/**
 * One of All / Movies / Series above the results: plain words with the count, as Settings' list of
 * pages: the chosen one white, the others grey; the tabs' one highlight ([glide]) slides onto the
 * highlighted one, its words dark on it.
 */
@Composable
private fun FilterTab(text: String, selected: Boolean, glide: GlideHighlight, key: String, onClick: () -> Unit) {
    Text(
        text, maxLines = 1, softWrap = false,
        color = if (selected) C.Text else C.TextDim,
        style = com.cinematv.app.ui.theme.Txt.listLine.copy(
            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
        ),
        modifier = Modifier.glideItem(glide, key)
            .pageSpot().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** Title text reduced to plain words for suggestions: lower case, no punctuation ("House M.D." → "house md"). */
private fun suggestionWords(title: String): List<String> =
    title.lowercase()
        .replace(IN_BRACKETS, " ")
        .replace(DOTS_APOSTROPHES, "")
        .split(NON_WORD)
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
            if (fieldFocus.tryFocus() && fieldHadFocus) {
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
    // completions come only from titles really found (nothing is suggested from loosely related ones);
    // a search that found nothing offers the shorter searches that do find something
    val completions = remember(items, typed, recentMatches, results.shorter) {
        if (typed.length < 2) emptyList()
        else (results.shorter + completionsFor(typed, items)).filter { c -> recentMatches.none { it.equals(c, true) } }.take(5 - recentMatches.size)
    }
    val chips = remember(typed, recentMatches, completions) {
        (listOfNotNull(typed.takeIf { it.isNotBlank() }?.let { it to false }) + recentMatches.map { it to true } + completions.map { it to false })
            .distinctBy { it.first.lowercase() }
    }
    // Titles with the same name (a show and its film, two versions): their year on the card tells them apart.
    val sameNames = remember(items, ar) {
        items.groupBy { it.title(ar).trim().lowercase() }.filterValues { it.size > 1 }.values.flatten().mapTo(HashSet()) { it.id }
    }
    val movies = remember(items) { items.filter { !(it.isSeries || it.isEpisode) } }
    val series = remember(items) { items.filter { it.isSeries || it.isEpisode } }
    val shown = when (tab) { "movies" -> movies; "series" -> series; else -> items }
    // the first results' posters are got ready once the results settle (not for every letter typed)
    LaunchedEffect(shown) { kotlinx.coroutines.delay(400); PosterWarmer.warm(shown.take(12)) }
    val showTabs = typed.isNotBlank() && items.isNotEmpty()
    // Back from the suggestions or results returns to the keyboard; the next Back goes Home.
    var resultsFocused by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = resultsFocused) {
        if (!kbMemory.requestLast()) runCatching { firstKey.requestFocus() }
    }
    val gridState = rememberGridState()
    LaunchedEffect(tab, typed) { runCatching { gridState.scrollToItem(0) } }
    // Before anything is typed: what's popular on Cinemana now (its Featured titles, then its first row)
    val home: HomeViewModel = viewModel()
    val homeRows by home.rows.collectAsStateWithLifecycle()
    val popular = remember(homeRows) {
        val rows = (homeRows as? Load.Ok<List<com.cinematv.app.data.repo.Row>>)?.data.orEmpty()
        (rows.firstOrNull { it.wide }?.items.orEmpty() + rows.firstOrNull { !it.wide && it.collections == null }?.items.orEmpty())
            .filter { !it.nb.isNullOrBlank() }.distinctBy { it.showId }.take(18)
    }
    LaunchedEffect(popular) { if (popular.isNotEmpty()) PosterWarmer.warm(popular.take(12)) }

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
                SearchLineKeys(
                    arabic = arabic,
                    onToggleLanguage = { appState.update { it.copy(keyboardLang = if (arabic) "en" else "ar") } },
                    onSystemKeyboard = { system = true },
                    systemKey = systemKey,
                    memory = kbMemory,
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
                    onExit = {
                        when (requestedFocusDirection) {
                            (if (rtl) FocusDirection.Right else FocusDirection.Left) -> goTo(kbMemory.target("K0:0"))
                            FocusDirection.Up, FocusDirection.Down -> cancelFocusChange()
                            else -> Unit
                        }
                    }
                }
                .focusGroup()
        ) {
            // one row of suggestions (always the same height, so the results never move up or down); like
            // every row, the highlighted one comes to the start and the others slide along
            Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.CenterStart) {
                if (chips.isNotEmpty()) CompositionLocalProvider(
                    androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides remember(rtl) { ItemPinToStart(0f, rtl) },
                ) { Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).steadyHold(HORIZONTAL_ARROWS).padding(end = Ui.Edge),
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
                } }
            }
            // a small heading over the results: All / Movies / Series with how many of each (nothing typed yet:
            // "Popular now")
            // (one white highlight slides from tab to tab: GlideHighlight)
            val tabGlide = rememberGlideHighlight(18.dp)
            Row(
                Modifier.fillMaxWidth().height(44.dp).padding(top = 6.dp).glideGroup(tabGlide),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (typed.isBlank() && popular.isNotEmpty()) Text(
                    t("Popular now"), style = com.cinematv.app.ui.theme.Txt.rowTitle, modifier = Modifier.padding(start = 14.dp),
                )
                if (showTabs) {
                    listOf("all" to t("All"), "movies" to t("Movies"), "series" to t("Series")).forEach { (k, label) ->
                        val count = when (k) { "movies" -> movies.size; "series" -> series.size; else -> items.size }
                        FilterTab("$label \u2066$count\u2069", tab == k, tabGlide, k) { tab = k }
                    }
                    if (results.loading) InlineSpinner(Modifier.padding(start = 6.dp))
                }
            }
            Box(Modifier.weight(1f)) {
                when {
                    typed.isBlank() && popular.isNotEmpty() -> SearchGrid(popular, gridState, ar, emptySet(), "search|popular") { open(it) }
                    typed.isBlank() -> EmptyState(Icons.Default.Search, t("Type a title to search Cinemana"))
                    items.isEmpty() && results.loading -> Column(Modifier.padding(end = Ui.Edge, top = 12.dp)) { SkeletonGrid() }
                    // one letter: too little to search well; the suggestions and recent searches help instead
                    items.isEmpty() && typed.length < 2 -> EmptyState(Icons.Default.Search, t("Keep typing to search"))
                    items.isEmpty() && results.error != null -> EmptyState(Icons.Default.CloudOff, results.error.orEmpty())
                    // Nothing found: said as such (never unrelated titles). A shorter search that does find
                    // something is offered (also among the suggestions above).
                    items.isEmpty() -> {
                        val shorter = results.shorter.firstOrNull()
                        EmptyState(
                            Icons.Default.SearchOff,
                            t("Nothing found for") + " " + com.cinematv.app.ui.Labels.quoted(typed) +
                                (if (!results.findingShorter && shorter == null) "\n" + t("Try fewer words, or check the spelling.") else ""),
                            actionLabel = shorter?.let { t("Search") + " " + com.cinematv.app.ui.Labels.quoted(it) },
                            onAction = shorter?.let { sh -> { vm.onQuery(sh); vm.submit() } },
                        )
                    }
                    // the chosen tab has nothing while the others do: say so (the heading shows the counts)
                    shown.isEmpty() -> EmptyState(Icons.Default.SearchOff, (if (tab == "movies") t("No movies for") else t("No series for")) + " " + com.cinematv.app.ui.Labels.quoted(typed))
                    else -> SearchGrid(shown, gridState, ar, sameNames, "search|grid") { open(it) }
                }
            }
        }
    }
}

/**
 * The search page's cards (results, or what's popular before anything is typed): titles' wide cards,
 * as many across as fit. A title whose name another one shares says its year ([sameNames]).
 */
@Composable
private fun SearchGrid(
    items: List<Video>, state: androidx.compose.foundation.lazy.grid.LazyGridState, ar: Boolean, sameNames: Set<String>,
    keyPrefix: String, onOpen: (String) -> Unit,
) {
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberGridPivot()) {
        LazyVerticalGrid(
            columns = WideCells,
            state = state,
            modifier = Modifier.fillMaxSize().steadyHold(),
            contentPadding = PaddingValues(end = Ui.Edge, bottom = Ui.Edge, top = 16.dp),     // room for the highlight ring
            horizontalArrangement = Arrangement.spacedBy(Ui.Gap),
            verticalArrangement = Arrangement.spacedBy(Ui.RowGap),
        ) {
            itemsIndexed(items, key = { _, v -> v.id }) { i, v ->
                BannerCard(
                    v, ar, width = null,
                    note = v.year?.takeIf { v.id in sameNames && it.isNotBlank() && it != "0" },
                    modifier = if (i == items.lastIndex) Modifier.focusProperties { end = FocusRequester.Cancel } else Modifier,
                    focusKey = "$keyPrefix/${v.id}", onClick = { onOpen(v.id) },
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
    LaunchedEffect(Unit) { vm.reload() }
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

/** What a History card says (on its picture), from the shared watched / continue / next rules. */
private fun historyState(v: Video, showId: String, progress: Map<String, com.cinematv.app.data.repo.ProgressEntry>): CardSigns {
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
    val entries = progress.values.filter { it.seriesId == showId }
    val latest = entries.filter { it.inContinue || it.upNext }.maxByOrNull { it.updatedAt }
    // the same signs as the Continue watching cards: the episode at the start, the bar and the time left
    return when {
        // nothing under way on this TV: the episode watched last
        latest == null -> CardSigns(label = v.takeIf { it.episodeNo > 0 }?.let { L.episode(it.seasonNo, it.episodeNo) })
        latest.upNext -> CardSigns(badge = t("UP NEXT"), label = L.episode(latest.season, latest.episode))
        latest.isInProgress -> CardSigns(label = L.episode(latest.season, latest.episode), time = L.minutesLeft(latest), progress = latest.fraction)
        else -> CardSigns(label = L.episode(latest.season, latest.episode))
    }
}
