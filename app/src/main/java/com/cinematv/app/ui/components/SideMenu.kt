@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.components

import com.cinematv.app.ui.t
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui

// The side menu (Home, Search, Browse…): its rail, its opening and closing, its highlight. Until 1.65 in Components.kt.

/**
 * One entry of the side menu. [strip]: shown while the menu is closed too (the slim strip of icons:
 * Search, Home, Movies, Series; the page you're on also shows there). [bottom]: at the menu's bottom (Settings).
 */
data class RailItem(val key: String, val label: String, val icon: ImageVector, val strip: Boolean = false, val bottom: Boolean = false)

/** How far the pages start from the screen's edge (with their own margin, [Ui.PageStart]): the closed menu's strip fits there. */
val RAIL_COLLAPSED = Ui.PageStart - Ui.Edge

// the open menu: as wide as its longest name needs (its icon, the name and the highlight's room around them, the
// same margin after the longest highlight as before the first), between these (1.61 and before: 236 dp for any
// names, a wide empty band beside them: the owner, 24 Dec 08:53)
private val MENU_MIN = 168.dp
private val MENU_MAX = 280.dp
private val MENU_NAME_GAP = 16.dp    // between an entry's icon and its name
private val MENU_ICON = 20.dp
private val MENU_PILL_START = 8.dp   // the highlight from the panel's edge (closed: the icons' room from the screen's) …
private val MENU_PILL_PAD = 12.dp    // … and the icon inside it (closed, the icons' middle is 30 dp from the edge)
private val MENU_CLOSED = 60.dp      // the closed menu: just its strip of icons
// The menu opening: the strip grows into the panel, one motion with a long soft landing (closing, back into the strip)
private const val MENU_OPEN_MS = 340
/** The page you're on joining the strip waits this long: the strip makes room first. */
private const val MENU_JOIN_WAIT_MS = 120

private const val MENU_CLOSE_MS = 260
private val MenuEase = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val MENU_CAPSULE_X = 10.dp   // around the closed icons, the shape the panel grows from
private val MENU_CAPSULE_Y = 8.dp

/** 0 below [from], 1 above [to], easing in and out between (a part of the menu's opening). */
private fun ramp(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** The panel as it grows out of the strip: [r] in the menu's own coordinates, its corners [radius]. */
private class MenuShape(private val r: androidx.compose.ui.geometry.Rect, private val radius: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline = androidx.compose.ui.graphics.Outline.Rounded(
        androidx.compose.ui.geometry.RoundRect(r, androidx.compose.ui.geometry.CornerRadius(radius, radius)),
    )
    override fun equals(other: Any?) = other is MenuShape && other.r == r && other.radius == radius
    override fun hashCode() = r.hashCode() * 31 + radius.hashCode()
}
private val MENU_ITEM = 36.dp        // one entry's height (and the highlight's)
private val MENU_PITCH = 6.dp        // between entries
private val MENU_MARGIN = Ui.PanelInset + 20.dp   // above the first entry and below Settings (inside the open menu's panel)
private val MENU_PILL_END = 18.dp    // after the name
private val MENU_CORNER = 10.dp

/** The keys that open the menu when the highlight is stuck on its closed strip. */
private val ARROWS_AND_OK = setOf(
    android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_DPAD_UP,
    android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
)

/** Lets the main screen know whether the side menu is open, and close it (Back). */
class RailController {
    internal var closer: (() -> Unit)? = null
    /** On the page area (a focus group that remembers its last highlighted item). */
    val page = FocusRequester()
    var isOpen by mutableStateOf(false)
        internal set
    /** Gives the highlight back to the page. */
    fun close() { closer?.invoke() }
}

/**
 * The side menu, as on Prime Video. Closed: a slim strip of small icons at the screen's edge, centred on its height
 * (#176), no panel behind them (Search, Home, Movies, Series, and the page you're on under them).
 * Open (◀, ▶ in Arabic): it doesn't push the page. The strip itself becomes the menu, in one motion: a capsule around
 * its icons grows into the panel (full height, floating 16 dp from the edges, as every side panel), the icons riding
 * it to their places in the list, the other entries unfolding from behind the strip's last icon, the names uncovered
 * by the panel's edge as it widens, and the highlight settling on the page you're on; the page dims evenly behind.
 * Closing runs it back into the strip. (1.63: the icons rose from the middle while the panel slid in from the edge
 * and the names followed one after another, "a lot is going on"; the first 1.64 builds brought a second set of icons
 * in over the strip, then showed every icon all the time: the owner, 24 Dec.)
 * Back closes it, whatever page is behind.
 * One white highlight slides from entry to entry, the same width on every one, as in Settings, the words dark on it;
 * the page you're on has a white icon and name, the others grey.
 */
@Composable
fun SideRail(
    items: List<RailItem>,
    selected: String,
    onSelect: (String) -> Unit,
    controller: RailController? = null,
    onReselect: (String) -> Boolean = { false },     // the page you're on, chosen again: true when it starts over by itself
) {
    var railFocus by remember { mutableStateOf(false) }
    // The menu only opens when you press ◀ into it (▶ in Arabic). If the highlight lands on it any
    // other way (app starting, a page reloading, a card disappearing) it is handed straight back to
    // the page and the menu never opens.
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val towardMenu = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_RIGHT else android.view.KeyEvent.KEYCODE_DPAD_LEFT
    val toPage = if (rtl) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right
    val towardRail = if (rtl) androidx.compose.ui.focus.FocusDirection.Right else androidx.compose.ui.focus.FocusDirection.Left
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var userOpened by remember { mutableStateOf(false) }
    /**
     * Puts the highlight back on the page without imitating a key press: the item you were on (if it
     * is still on screen), else the page's top. False when the page has nothing to highlight yet.
     */
    fun backToPage(): Boolean =
        FocusMemories.page.requestLast() || controller?.page?.tryFocus() == true
    val scope = rememberCoroutineScope()
    var handOver by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val requesters = remember(items) { items.associate { it.key to FocusRequester() } }
    val currentSelected by rememberUpdatedState(selected)
    /** The menu opens, on the page you're on. */
    fun openHere() {
        userOpened = true
        requesters[currentSelected]?.tryFocus()
    }
    // Landed here by accident (a page reloading, a card disappearing): handed back. (An arrow into the menu opens it as it
    // comes in, below: [SideRail]'s onEnter. Until 1.67 it was told here, a frame later, by the last key and how long ago it
    // was: out of the menu and back in within a frame, or a busy moment, and the highlight was on the closed strip, out of
    // sight, its page's name and icon not lit: the owner, 1 Jan 2027.)
    LaunchedEffect(railFocus) {
        if (!railFocus || userOpened) return@LaunchedEffect
        if (KeyLog.recent(towardMenu)) { openHere(); return@LaunchedEffect }     // (you after all, by another way in)
        repeat(15) { i ->
            kotlinx.coroutines.delay(if (i == 0) 20 else 100)
            if (!railFocus || userOpened || handOver?.isActive == true) return@LaunchedEffect
            backToPage()
        }
    }
    val hasFocus = railFocus && userOpened && !FocusRestore.restoring
    /** The menu closes and the page has the highlight again; a page with nothing to take it yet is offered it until it has. */
    fun handBack() {
        userOpened = false
        if (backToPage() || focusManager.moveFocus(toPage)) return
        handOver?.cancel()
        handOver = scope.launch {
            repeat(150) {
                kotlinx.coroutines.delay(100)
                if (!railFocus || userOpened || backToPage()) return@launch
            }
        }
    }
    /**
     * A section was chosen: the menu closes at once. The page you're already on gets the highlight back
     * where you were; a new page takes it itself (its first card, Home's Play, Search's keyboard,
     * Settings' first category). Until the page has something to highlight (still loading) the app
     * keeps offering it the highlight, at its top, and stops for good once the page has it or you open
     * the menu again yourself. Nothing here imitates a key press.
     */
    fun choose(key: String) {
        userOpened = false
        // The page you're on, chosen again: Home starts over (back to its top, where it puts the highlight
        // itself); any other page gets the highlight back where you were.
        val startsOver = key == selected && onReselect(key)
        if (key == selected && !startsOver && FocusMemories.page.requestLast()) return
        PageEntry.request(key)
        if (key != selected) onSelect(key)
        handOver?.cancel()
        handOver = scope.launch {
            repeat(150) { i ->
                kotlinx.coroutines.delay(100)
                if (!railFocus || userOpened) return@launch
                // A poster page waits up to 3 s for its first poster (it takes the highlight itself);
                // other pages get offered their top after a moment.
                val after = if (PageEntry.isGrid(key)) 30 else 5
                if (i >= after && i % 3 == 2) runCatching { controller?.page?.requestFocus() }
            }
        }
    }
    // Opening the menu yourself cancels any pending "first card" for the page.
    LaunchedEffect(userOpened) { if (userOpened) PageEntry.done() }
    // (one motion, a little longer than a side panel's slide: more changes shape in it)
    val ease = MenuEase
    val ms = if (hasFocus) MENU_OPEN_MS else MENU_CLOSE_MS
    // as wide as the longest name needs (measured as the names are written, in the bolder weight)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val nameStyle = androidx.compose.material3.LocalTextStyle.current.merge(
        androidx.compose.ui.text.TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    )
    val names = items.map { t(it.label) }
    val nameDensity = androidx.compose.ui.platform.LocalDensity.current
    val openWidth = remember(names, nameStyle, nameDensity) {
        val widest = names.maxOfOrNull { measurer.measure(it, nameStyle, maxLines = 1, softWrap = false).size.width } ?: 0
        with(nameDensity) { widest.toDp() } + MENU_PILL_START + MENU_PILL_PAD + MENU_ICON + MENU_NAME_GAP + MENU_PILL_END + MENU_PILL_START
    }.coerceIn(MENU_MIN, MENU_MAX)
    val openState = animateFloatAsState(if (hasFocus) 1f else 0f, androidx.compose.animation.core.tween(ms, easing = ease), label = "railOpen")
    // (read only while drawing and laying out: the menu isn't built again on every frame as it opens)
    val open by openState
    val showing by remember { derivedStateOf { openState.value > 0.01f } }
    // the entries are laid out as wide as the open menu from the moment it starts opening until it has closed (closed,
    // as narrow as the strip: what's beside it on the page is found by the arrows as beside it)
    val wide by remember { derivedStateOf { openState.value > 0.001f } }
    // the one highlight sliding from entry to entry (it comes and goes with the open menu, as one with it)
    val glide = rememberGlideHighlight(MENU_CORNER)
    SideEffect {
        controller?.isOpen = hasFocus
        controller?.closer = { handBack() }
    }
    // Back closes the open menu, whatever page is behind it: added as the menu opens, so it comes before the page's
    // own (Home's "back to the top" used to answer first: the owner, 24 Dec)
    if (hasFocus) androidx.activity.compose.BackHandler { handBack() }
    // where each entry is placed in the open menu's list (counted from the top of the list, inside the menu's margin)
    val placedAt = remember { mutableStateMapOf<String, Float>() }
    val lastStrip = remember(items) { items.lastOrNull { it.strip }?.key }
    val firstStrip = remember(items) { items.firstOrNull { it.strip }?.key }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pitchPx = with(density) { (MENU_ITEM + MENU_PITCH).toPx() }
    val itemPx = with(density) { MENU_ITEM.toPx() }
    val marginPx = with(density) { MENU_MARGIN.toPx() }
    var menuHeight by remember { mutableIntStateOf(0) }
    // Closed, what shows (the strip, and the page you're on under it when it isn't one of them) is centred on the screen's
    // height: the hidden entries below it would otherwise push it up.
    val selectedOwn = items.firstOrNull { it.key == selected }?.let { !it.strip && !it.bottom } == true
    val stripTop = firstStrip?.let { placedAt[it] }
    val stripBottom = lastStrip?.let { placedAt[it] }?.plus(itemPx + if (selectedOwn) pitchPx else 0f)
    val centring = if (stripTop == null || stripBottom == null || menuHeight == 0) 0f
        else menuHeight / 2f - marginPx - (stripTop + stripBottom) / 2f
    // The page you're on joining the strip (History…) or leaving it (Back to Home): the strip glides to its new
    // centre instead of jumping (#261). Any other change (the menu first measured…) is taken at once.
    val centred = remember { androidx.compose.animation.core.Animatable(0f) }
    val centredYet = remember { BooleanArray(1) }
    val centredFor = remember { arrayOf<String?>(selected) }
    LaunchedEffect(centring) {
        val bySelection = centredFor[0] != selected
        // (the page you were on, under the strip, going away: the strip waits until it has gone, so nothing moves
        // while it fades and nothing crosses it: the owner, 25 Dec)
        val ownLeaving = items.firstOrNull { it.key == centredFor[0] }?.let { !it.strip && !it.bottom } == true
        centredFor[0] = selected
        if (!centredYet[0] || !bySelection) { centred.snapTo(centring); centredYet[0] = centring != 0f }
        else {
            if (ownLeaving) kotlinx.coroutines.delay(Motion.OUT_MS.toLong())
            centred.animateTo(centring, Motion.Glide)
        }
    }
    val bottomSelected = items.firstOrNull { it.key == selected }?.bottom == true
    val bottomKey = remember(items) { items.lastOrNull { it.bottom }?.key }
    val insetPx = with(density) { Ui.PanelInset.toPx() }
    // A page's own panel open beside the closed menu: the strip dims with the page (its icons, and the screen's edge
    // the page's dim doesn't reach), as everything behind a panel does ([LocalPageShade])
    val pageShaded = (LocalPageShade.current?.intValue ?: 0) > 0
    val shade = animateFloatAsState(if (pageShaded) 1f else 0f, tween(if (pageShaded) Motion.IN_MS else Motion.OUT_MS), label = "railShade")
    val besidePagePx = with(density) { RAIL_COLLAPSED.toPx() }
    val openWidthPx = with(density) { openWidth.toPx() }
    val iconClosedPx = with(density) { (MENU_PILL_START + MENU_PILL_PAD).toPx() }
    val iconPx = with(density) { MENU_ICON.toPx() }
    val capXPx = with(density) { MENU_CAPSULE_X.toPx() }
    val capYPx = with(density) { MENU_CAPSULE_Y.toPx() }
    val panelCornerPx = with(density) { Ui.PanelCorner.toPx() }
    /**
     * The panel at [e] (0: the capsule around the closed strip's icons; 1: the open panel), in the menu's own
     * coordinates ([w] wide, [h] high): read while drawing, so it follows the opening frame by frame.
     */
    fun panelAt(e: Float, w: Float, h: Float): androidx.compose.ui.geometry.Rect {
        val c = centred.value
        val top = marginPx + (stripTop ?: 0f) + c - capYPx
        val bottom = if (bottomSelected && bottomKey != null) marginPx + (placedAt[bottomKey] ?: 0f) + itemPx + capYPx
            else marginPx + (stripBottom ?: 0f) + c + capYPx
        val closed = androidx.compose.ui.geometry.Rect(iconClosedPx - capXPx, top, iconClosedPx + iconPx + capXPx, bottom)
        val open = androidx.compose.ui.geometry.Rect(insetPx, insetPx, insetPx + openWidthPx, h - insetPx)
        val r = androidx.compose.ui.geometry.lerp(closed, open, e)
        return if (rtl) androidx.compose.ui.geometry.Rect(w - r.right, r.top, w - r.left, r.bottom) else r
    }
    fun cornerAt(e: Float) = (iconPx / 2f + capXPx) + (panelCornerPx - (iconPx / 2f + capXPx)) * e
    // the highlight settles on the page you're on as the menu finishes opening, and follows its entry while it moves
    SideEffect {
        glide.groupAlpha = { ramp(0.6f, 1f, openState.value) }
        glide.follow = { openState.value; centred.value }
    }
    // the entries' order in the menu: the main ones in the middle, Settings at the bottom
    @Composable
    fun ColumnScope.inOrder(entry: @Composable (RailItem) -> Unit) {
        Spacer(Modifier.weight(1f))
        items.filter { !it.bottom }.forEachIndexed { i, item ->
            if (i > 0) Spacer(Modifier.height(MENU_PITCH))
            entry(item)
        }
        Spacer(Modifier.weight(1f))
        items.filter { it.bottom }.forEach { entry(it) }
    }

    Box(
        Modifier.fillMaxHeight()
            .onSizeChanged { menuHeight = it.height }
            // Open: the whole page dims evenly (as behind every side panel), under the panel too
            .drawBehind {
                if (open > 0.01f) {
                    val far = 20_000f
                    drawRect(
                        Ui.PanelDim.copy(alpha = Ui.PanelDim.alpha * open),
                        topLeft = androidx.compose.ui.geometry.Offset(-far, 0f),
                        size = androidx.compose.ui.geometry.Size(far * 2 + size.width, size.height),
                    )
                }
                val s = shade.value
                if (s > 0.01f) drawRect(
                    Ui.PanelDim.copy(alpha = Ui.PanelDim.alpha * s),
                    topLeft = androidx.compose.ui.geometry.Offset(if (rtl) size.width - besidePagePx else 0f, 0f),
                    size = androidx.compose.ui.geometry.Size(besidePagePx, size.height),
                )
            }
    ) {
        // One set of entries: closed, the strip; open, the menu. Each entry has one path between the two.
        Column(
            Modifier
                .fillMaxHeight()
                .layout { m, c ->
                    val w = (if (wide) Ui.PanelInset + openWidth else MENU_CLOSED).roundToPx().coerceIn(c.minWidth, c.maxWidth)
                    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
                    layout(w, p.height) { p.place(0, 0) }
                }
                // while it opens or closes, what's in it shows only inside the growing panel (the names come out
                // from under its edge as it widens)
                .graphicsLayer {
                    val e = openState.value
                    alpha = 1f - Ui.PanelDim.alpha * shade.value
                    clip = e > 0.001f && e < 0.999f
                    if (clip) shape = MenuShape(panelAt(e, size.width, size.height), cornerAt(e))
                }
                // the panel itself: it takes shape around the strip's icons as it starts to grow
                .drawBehind {
                    val e = openState.value
                    if (e > 0.001f) {
                        val r = panelAt(e, size.width, size.height)
                        val k = cornerAt(e)
                        val a = ramp(0f, 0.25f, e)
                        drawRoundRect(Ui.PanelBg.copy(alpha = Ui.PanelBg.alpha * a), r.topLeft, r.size, androidx.compose.ui.geometry.CornerRadius(k, k))
                        // its hairline of light, as every floating panel has
                        val half = 0.5.dp.toPx()
                        drawRoundRect(
                            Ui.PanelEdge.copy(alpha = Ui.PanelEdge.alpha * a), androidx.compose.ui.geometry.Offset(r.left + half, r.top + half),
                            androidx.compose.ui.geometry.Size(r.width - 2 * half, r.height - 2 * half),
                            androidx.compose.ui.geometry.CornerRadius(k - half, k - half), style = androidx.compose.ui.graphics.drawscope.Stroke(2 * half),
                        )
                    }
                }
                .onFocusChanged { railFocus = it.hasFocus; if (!it.hasFocus) userOpened = false }
                // Entering the menu with the arrows lands straight on the section you're in (no other item
                // lights up first); a request made by the app itself goes exactly where it was asked to.
                .focusProperties {
                    // (from the page's side it's you, with ◀, ▶ in Arabic: the menu opens; any other way in is no one's ask)
                    onEnter = {
                        if (requestedFocusDirection == towardRail) userOpened = true
                        if (requestedFocusDirection != androidx.compose.ui.focus.FocusDirection.Enter) goTo(requesters[currentSelected] ?: FocusRequester.Default)
                    }
                    // ▲ on the first entry and ▼ on Settings stay there (never into the page beside the menu)
                    onExit = {
                        if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Up || requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Down) cancelFocusChange()
                    }
                }
                .focusGroup()
                // If the highlight is stuck on the closed menu (the page had nothing to take it back),
                // any press other than "toward the page" opens the menu instead of moving an invisible highlight.
                .onPreviewKeyEvent { e ->
                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || !railFocus) return@onPreviewKeyEvent false
                    val code = e.nativeKeyEvent.keyCode
                    val towardPage = if (rtl) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                    when {
                        // ▶ out of the menu (open or not): back to the item you were on, else the page's top
                        code == towardPage -> { handBack(); true }
                        // The highlight is stuck on the closed menu: any other press opens the menu instead
                        // of moving an invisible highlight (on the page you're on, whatever the key).
                        !userOpened && code in ARROWS_AND_OK -> { openHere(); true }
                        else -> false
                    }
                }
                .glideGroup(glide)
                .padding(vertical = MENU_MARGIN),
        ) {
            inOrder { item ->
                val isSel = item.key == selected
                // the page you're on: a white icon and name; the others grey (dark on the highlight)
                val tint = if (isSel) Color.White else C.TextDim
                // closed, only the strip's icons show (and the page you're on). The page you're on, under the strip,
                // shrinks and fades where it is as it leaves, and the strip then settles (#261: it popped; then it
                // faded while the strip moved; then it slid behind the strip's last icon, crossing it: the owner,
                // 25 Dec). Joining, the strip makes room first, and it grows and fades in, in its place.
                val ownPage = !item.strip && !item.bottom
                val closedAlpha by androidx.compose.animation.core.animateFloatAsState(
                    if (item.strip || isSel) 1f else 0f,
                    when {
                        ownPage && isSel -> androidx.compose.animation.core.tween(Motion.IN_MS, delayMillis = MENU_JOIN_WAIT_MS)
                        item.strip || isSel -> androidx.compose.animation.core.tween(Motion.IN_MS)
                        else -> androidx.compose.animation.core.tween(Motion.OUT_MS)
                    },
                    label = "railShown",
                )
                // (the page you're on, under the strip or, Settings, at the bottom, joining what shows or leaving it)
                val tucking = !item.strip && (isSel || closedAlpha > 0f)
                // the page you're on (when it isn't one of the strip's) sits right under the strip's last icon, no gap
                val own = placedAt[item.key]
                val anchor = lastStrip?.let { placedAt[it] }
                val liftNow = if (!item.strip && isSel && own != null && anchor != null) anchor + pitchPx - own else 0f
                // (a page that was just left stays where it was under the strip while it fades out)
                val heldLift = remember { FloatArray(1) }
                if (isSel) heldLift[0] = liftNow
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(MENU_ITEM)
                        .onGloballyPositioned { val y = it.positionInParent().y; if (placedAt[item.key] != y) placedAt[item.key] = y }
                        // what the strip shows stays above what unfolds from behind it
                        .zIndex(if (item.strip || isSel) 1f else 0f)
                        .graphicsLayer {
                            val e = openState.value
                            val c = centred.value
                            val listY = placedAt[item.key] ?: 0f
                            // closed, the others wait behind the strip's last icon (the page you're on, when it's under it)
                            val behind = (anchor ?: listY) + c + (if (selectedOwn) pitchPx else 0f) - listY
                            val closedDy = when {
                                // (Settings, just left: it fades where it was, as the others do; it jumped behind the
                                // strip's last icon and faded there, over it: the owner, 26 Dec)
                                item.bottom -> if (tucking) 0f else behind
                                item.strip -> c
                                isSel -> liftNow + c
                                closedAlpha > 0f -> heldLift[0] + c
                                else -> behind
                            }
                            translationY = closedDy * (1f - e)
                            // closed, the icons are nearer the edge than in the panel (it floats clear of the edge)
                            translationX = if (wide) (if (rtl) 1f else -1f) * insetPx * (1f - e) else 0f
                            // the others show once they've come apart from the strip (stacked behind it, their icons
                            // would show through one another), growing into place
                            alpha = maxOf(closedAlpha, ramp(0.45f, 0.8f, e))
                            val s = when {
                                item.strip -> 1f
                                // (shrinking where it is as it fades, growing as it comes)
                                tucking -> 1f - 0.3f * (1f - closedAlpha) * (1f - e)
                                !isSel -> 0.8f + 0.2f * ramp(0.4f, 0.9f, e)
                                else -> 1f
                            }
                            if (s != 1f) {
                                scaleX = s; scaleY = s
                                // (the page you're on about its icon's middle; the others from the strip's side)
                                transformOrigin = if (tucking) {
                                    val mid = ((if (wide) Ui.PanelInset else 0.dp) + MENU_PILL_START + MENU_PILL_PAD + MENU_ICON / 2).toPx() /
                                        size.width.coerceAtLeast(1f)
                                    androidx.compose.ui.graphics.TransformOrigin(if (rtl) 1f - mid else mid, 0.5f)
                                } else androidx.compose.ui.graphics.TransformOrigin(if (rtl) 1f else 0f, 0.5f)
                            }
                        }
                        .padding(start = if (wide) Ui.PanelInset + MENU_PILL_START else MENU_PILL_START, end = MENU_PILL_START),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // the entry itself, what the highlight wraps: as wide as the menu, whatever its name (one width
                    // for every entry, as in Settings: the owner, 24 Dec)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .focusRequester(requesters.getValue(item.key))
                            .glideItem(glide, item.key)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { choose(item.key) }
                            .padding(start = MENU_PILL_PAD, end = if (wide) MENU_PILL_END else 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(item.icon, t(item.label), tint = tint, modifier = Modifier.size(MENU_ICON))
                        // the name: uncovered by the panel's edge as it widens
                        if (showing) Text(
                            t(item.label), color = tint,
                            fontSize = 17.sp, fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = MENU_NAME_GAP).graphicsLayer { alpha = ramp(0.35f, 0.9f, openState.value) },
                        )
                    }
                }
            }
        }
    }
}
