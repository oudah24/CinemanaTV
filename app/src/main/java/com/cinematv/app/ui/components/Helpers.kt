@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

import com.cinematv.app.attempt
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.theme.C
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Remembers which card opened a page, so Back puts the highlight on that exact card again.
 * Keys look like "<screen>|<row>/<item>"; each screen keeps its own entry, so nested pages
 * (Home → show → similar show) each return to the right card.
 */
object FocusRestore {
    private val targets = HashMap<String, String>()   // screen -> full key
    /** While a card is being re-highlighted, the side menu stays closed (no flash of the menu). */
    var restoring by mutableStateOf(false)
        internal set

    private fun screenOf(key: String) = key.substringBefore('|')

    fun save(key: String) { targets[screenOf(key)] = key }
    fun pendingFor(screen: String): Boolean = targets.containsKey(screen)
    fun isTarget(key: String): Boolean = targets[screenOf(key)] == key
    fun clear(key: String) { if (targets[screenOf(key)] == key) targets.remove(screenOf(key)) }
    /** A new window: nothing to return to ([UiSession]). */
    internal fun reset() { targets.clear(); restoring = false }
}

/**
 * Attaches focus memory to a card. When the screen is shown again after Back, the card that was
 * pressed asks for focus. Pass the same [key] to [FocusRestore.save] when the card is clicked.
 */
@Composable
fun Modifier.restoreFocus(key: String?): Modifier {
    if (key == null) return this
    val requester = remember { FocusRequester() }
    // Decided once, when the card is (re)created: a card that is already on screen when it is
    // clicked never grabs focus back before the next page opens.
    val shouldRestore = remember { FocusRestore.isTarget(key) }
    if (shouldRestore) LaunchedEffect(Unit) {
        FocusRestore.restoring = true
        try {
            repeat(12) {
                delay(50)
                if (requester.tryFocus()) {
                    delay(60)
                    FocusRestore.clear(key)
                    return@LaunchedEffect
                }
            }
            FocusRestore.clear(key)
        } finally {
            FocusRestore.restoring = false
        }
    }
    return this.focusRequester(requester)
}

/**
 * Loads a title's details in the background while its card stays highlighted (after a short
 * pause, so fast scrolling costs nothing). Opening the page is then usually instant.
 */
object Prefetch {
    private var job: Job? = null
    private val done = LinkedHashSet<String>()

    /** Loads a title's details (tests put their own). */
    internal var load: suspend (id: String, isSeries: Boolean) -> Unit = { id, series -> CinemaApp.instance.repo.prefetchDetails(id, series) }
    /** Where the loads run: the app's scope (tests put their own). */
    internal var scope: () -> CoroutineScope = { CinemaApp.instance.appScope }

    /** Its details were loaded (or failed to): not loaded again while the card is highlighted. */
    internal fun loaded(id: String) = synchronized(done) { id in done }

    fun onFocus(detailsId: String?, isSeries: Boolean) {
        val id = detailsId?.takeIf { it.isNotBlank() } ?: return
        job?.cancel()
        // read here (main thread) and written by the background job: always under the same lock
        if (loaded(id)) return
        job = scope().launch {
            delay(550)
            // Cut short (the highlight moved on): the job ends here, the title not counted as loaded (until 1.65 it
            // was, and it wasn't loaded ahead again)
            attempt { load(id, isSeries) }
            synchronized(done) {
                done += id
                if (done.size > 300) done.remove(done.first())
            }
        }
    }

    fun onFocus(v: Video) = onFocus(v.showId, v.isSeries || v.isEpisode)
}

/** The placeholders' pulse, shared by every block of one placeholder screen ([SkeletonGroup]). */
private val LocalSkeletonPulse = staticCompositionLocalOf<State<Float>?> { null }

@Composable
private fun rememberSkeletonPulse(): State<Float> {
    com.cinematv.app.perf.MovingHere("placeholders")
    return rememberInfiniteTransition(label = "skeleton")
        .animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "skA")
}

/** The blocks inside pulse together, on one animation (not one each). */
@Composable
fun SkeletonGroup(content: @Composable () -> Unit) {
    if (LocalSkeletonPulse.current != null) content()
    else CompositionLocalProvider(LocalSkeletonPulse provides rememberSkeletonPulse(), content = content)
}

/** Grey placeholder block that gently pulses while content loads (with the cards' corners). */
@Composable
fun Skeleton(modifier: Modifier, radius: Dp = com.cinematv.app.ui.theme.Ui.RadiusM) {
    val a = LocalSkeletonPulse.current ?: rememberSkeletonPulse()
    // (read while drawing: the pulse only redraws)
    Box(modifier.graphicsLayer { alpha = a.value }.background(C.SurfaceHi, RoundedCornerShape(radius)))
}

/** Placeholder rows of wide cards (Home, show pages). */
@Composable
fun SkeletonRows(rows: Int = 3, modifier: Modifier = Modifier) = SkeletonGroup {
    Column(modifier.fillMaxWidth().clipToBounds().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        repeat(rows) {
            Column(Modifier.padding(start = com.cinematv.app.ui.theme.Ui.Edge)) {
                Skeleton(Modifier.width(180.dp).height(18.dp), 6.dp)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(com.cinematv.app.ui.theme.Ui.Gap)) {
                    repeat(6) { Skeleton(Modifier.width(com.cinematv.app.ui.theme.Ui.Wide).aspectRatio(16f / 9f)) }
                }
            }
        }
    }
}

/**
 * Grids of wide cards fill the whole width: as many columns as fit at (about) the Home card size, every
 * card stretched or shrunk a little so the row ends exactly at the right margin.
 */
object WideCells : androidx.compose.foundation.lazy.grid.GridCells {
    fun columns(available: Int, spacing: Int, target: Int): Int =
        Math.round((available + spacing).toFloat() / (target + spacing)).coerceAtLeast(1)

    override fun androidx.compose.ui.unit.Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val n = columns(availableSize, spacing, com.cinematv.app.ui.theme.Ui.Wide.roundToPx())
        val total = availableSize - spacing * (n - 1)
        val cell = total / n
        val extra = total % n
        return List(n) { i -> cell + if (i < extra) 1 else 0 }
    }
}

/** Placeholder grid of wide cards (Movies, Series, History, lists, search). */
@Composable
fun SkeletonGrid(rows: Int = 3) = SkeletonGroup {
    // Exactly the grid's columns and gaps, so the cards appear where the placeholders were.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = com.cinematv.app.ui.theme.Ui.Gap
        val n = WideCells.columns(maxWidth.value.toInt(), gap.value.toInt(), com.cinematv.app.ui.theme.Ui.Wide.value.toInt())
        val cardW = (maxWidth - gap * (n - 1)) / n
        Column(Modifier.fillMaxWidth().clipToBounds(), verticalArrangement = Arrangement.spacedBy(com.cinematv.app.ui.theme.Ui.RowGap)) {
            repeat(rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(n) { Skeleton(Modifier.width(cardW).aspectRatio(16f / 9f)) }
                }
            }
        }
    }
}

/**
 * The last remote key pressed (recorded by the main screen before anything handles it). Lets the
 * side menu tell "you pressed ◀ into it" apart from the highlight landing there by accident.
 */
object KeyLog {
    @Volatile var lastCode = 0
        private set
    @Volatile var at = 0L
        private set
    /** The last key came from holding it down (the remote repeating it), not a fresh press. */
    @Volatile var repeating = false
        private set
    fun record(code: Int, repeatCount: Int = 0) { lastCode = code; repeating = repeatCount > 0; at = System.currentTimeMillis() }
    /** When OK was pressed, if it was the last key and not longer ago than [within]; null otherwise. */
    fun okPressedAt(within: Long): Long? = at.takeIf {
        (lastCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || lastCode == android.view.KeyEvent.KEYCODE_ENTER) && System.currentTimeMillis() - it < within
    }
    fun recent(code: Int, withinMs: Long = 700): Boolean = lastCode == code && System.currentTimeMillis() - at < withinMs
    /**
     * The app is about to move the highlight because you asked for it (Back takes a row to its first
     * card): the move counts as your own, as if made with the arrows.
     */
    fun moving() = record(MOVED)
    /** The highlight is moving because an arrow was just pressed (not because the app asked for it). */
    fun navigating(withinMs: Long = 250): Boolean =
        lastCode in ARROWS && System.currentTimeMillis() - at < withinMs
    /** An arrow is being held down: the highlight is racing along (lists jump instead of gliding). */
    fun holding(withinMs: Long = 250): Boolean = repeating && navigating(withinMs)
    private const val MOVED = -2
    private val ARROWS = setOf(
        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
        android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN, MOVED,
    )
}

/**
 * Remembers which item of a row, list or keyboard was highlighted last, and only ever points at items
 * that exist on screen right now. (Asking Android to highlight an item that has gone away closes the
 * app, which is what the toolkit's own "focus restorer" could do when a page came back scrolled.)
 * Memories with an [id] live as long as the app, so a row still knows its card after a title is closed.
 */
class FocusMemory(
    /** Only places you moved to yourself (with the arrows) count, never one the app picked. */
    val userOnly: Boolean = false,
) {
    /**
     * What's on screen now, by key. More than one at a time for a key: a card recycled for another place is put on
     * screen under its old key first and given its new one a moment later (Compose: `LayoutNode.onReuse`, then the
     * modifiers' update). With room for one only, it took the place of the card that has that key now, and took it along
     * as it left: the row no longer knew its own card on screen, and an arrow into it went to another, whose place was
     * still the recycled one's (Home's rows slid to their fifth card: the owner's TV, 26 Dec).
     */
    private val here = HashMap<Any, ArrayList<FocusRequester>>(4)
    private fun live(key: Any?): FocusRequester? = key?.let { here[it]?.lastOrNull() }
    var last: Any? = null

    /**
     * A row's own place: the card it shows first, how far along, its rounds, and which start of Home
     * it belongs to ([TvRow]). Kept here because a page keeps the places of only the rows on screen
     * when you open a title: a row further up came back at its first card, and entering it then
     * jumped to the card remembered in [last].
     */
    var rowIndex: Int? = null
    var rowOffset = 0
    var rowShift = 0
    var rowRestart = 0

    /** How an item is asked for the highlight ([tryFocus]; tests stand in for a TV that refuses the app's own asks). */
    internal var ask: (FocusRequester) -> Boolean = { it.tryFocus() }

    internal fun register(key: Any, r: FocusRequester) { here.getOrPut(key) { ArrayList(1) }.add(r) }
    internal fun unregister(key: Any, r: FocusRequester) {
        val all = here[key] ?: return
        all.indexOfLast { it === r }.let { if (it >= 0) all.removeAt(it) }
        if (all.isEmpty()) here.remove(key)
    }

    /** The remembered item, else [fallback], when on screen; otherwise the normal nearest-item move. */
    fun target(fallback: Any? = null): FocusRequester =
        live(last) ?: live(fallback) ?: FocusRequester.Default

    /** The first of these that's here now: the remembered item, else [fallback], else [shown] (what stands at the highlight). */
    fun entering(fallback: Any?, shown: () -> Any?): Any? =
        last?.takeIf { live(it) != null } ?: fallback?.takeIf { live(it) != null } ?: shown()?.takeIf { live(it) != null }

    /** Highlights the remembered item if it is on screen. */
    fun requestLast(): Boolean {
        val r = live(last) ?: return false
        return ask(r)
    }

    /** Highlights the item [key] if it is on screen. */
    fun request(key: Any?): Boolean {
        val r = live(key) ?: return false
        return ask(r)
    }
}

/**
 * Asks for the highlight and says whether it came. Compose's `requestFocus()` with nothing in the brackets returns
 * nothing, and "it didn't fail" was taken for "it came": when a card didn't take the highlight, Home's Back believed
 * the top row had it, and every Back after slid to the top again with the highlight left below, cut off, and never
 * asked to exit (the owner's TV, 25 Dec). False too when the requester isn't on screen.
 */
fun FocusRequester.tryFocus(): Boolean =
    runCatching { requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)

/**
 * How much of what's coming a page makes before it's on screen, in the quiet moments between presses (their
 * pictures start loading then): a screen's worth ahead, half a screen's on a TV short of memory. [keepPassed]: the
 * lines just passed are kept too (half a screen; none on such a TV), so going back up finds them ready. A line
 * arriving on screen is then ready and the glide doesn't stall while it's made (#262, #263).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun aheadWindow(keepPassed: Boolean): androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow {
    val low = com.cinematv.app.CinemaApp.instance.lowMemory
    return androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(
        aheadFraction = if (low) 0.5f else 1f,
        behindFraction = if (keepPassed && !low) 0.5f else 0f,
    )
}

/**
 * Brings item [index] of a list to its top when the highlight moves into it: the rows' own glide
 * ([com.cinematv.app.ui.theme.Motion.Glide]) for a single press, straight there while an arrow is held.
 * (A new glide started for every repeated press never got going before the next one cancelled it, so
 * the list stood still while the highlight raced on below the screen and only the title at the top
 * changed.)
 */
suspend fun androidx.compose.foundation.lazy.LazyListState.followFocus(index: Int) {
    if (KeyLog.holding()) { scrollToItem(index); return }
    // (an item on screen, as the next one nearly always is: the exact distance, at the rows' pace)
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) animateScrollToItem(index)
    else if (item.offset != 0) animateScrollBy(item.offset.toFloat(), com.cinematv.app.ui.theme.Motion.Glide)
}

/**
 * A row of buttons of different widths (a title's seasons, search's suggestions): the highlighted one
 * comes to the row's start, [startPx] in, as a row's cards do; at the end of the row, where it can't
 * slide further, the highlight moves on instead. The same either way round (Arabic).
 */
class ItemPinToStart(private val startPx: Float, private val rtl: Boolean) : GlidingSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (rtl) offset + size - (containerSize - startPx) else offset - startPx
}

/**
 * How every list of the app scrolls when the highlight moves within it: the rows' glide ([com.cinematv.app.ui.theme.Motion.Glide])
 * instead of the toolkit's quicker, stiffer spring. Compose deprecated this hook in 1.8 ("animation spec customization
 * is no longer supported") yet 1.10 still uses it: `ContentInViewNode.launchAnimation` reads it (checked in the 1.10.3
 * classes, 25 Dec 2026), and Google means to bring it back (issue 403301605). So it stays, set here once for the six
 * lists that place their items their own way (until 1.65 each set it itself).
 */
interface GlidingSpec : androidx.compose.foundation.gestures.BringIntoViewSpec {
    @Deprecated("Compose's own hook: deprecated there, still used by Compose 1.10 (see GlidingSpec)")
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> get() = com.cinematv.app.ui.theme.Motion.Glide
}

/**
 * Inside `onEnter`/`onExit`: where the highlight goes, said the way the old `enter`/`exit` said it, and done as Compose
 * itself does with those (its adapter, read in its 1.10.3 classes): [FocusRequester.Cancel] stops the move,
 * [FocusRequester.Default] lets it go its usual way, any other requester takes it there.
 */
fun androidx.compose.ui.focus.FocusEnterExitScope.goTo(to: FocusRequester) {
    if (to === FocusRequester.Cancel) cancelFocusChange()
    else if (to !== FocusRequester.Default) to.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter)
}

/** Back glides over at most this many items of a list; from further down it first jumps to [LIST_GLIDE_FROM]. */
private const val LIST_GLIDE_MAX = 6
private const val LIST_GLIDE_FROM = 3

/**
 * Glides a list back to its top the way a Home row glides back to its first card: quickly, slowing
 * down at the top (from far down it first jumps to a few items from the top: no blur of rows racing
 * past). Each frame covers its share of the way still to go as now measured, so it lands exactly on
 * the top however tall the items it passes turn out to be.
 */
suspend fun androidx.compose.foundation.lazy.LazyListState.glideToTop() {
    if (firstVisibleItemIndex > LIST_GLIDE_MAX) attempt { scrollToItem(LIST_GLIDE_FROM) }
    val items = firstVisibleItemIndex
    fun stillToGo(): Float {
        val info = layoutInfo
        val seen = info.visibleItemsInfo
        val average = if (seen.isEmpty()) 0f else seen.sumOf { it.size }.toFloat() / seen.size
        return firstVisibleItemIndex * (average + info.mainAxisItemSpacing) + firstVisibleItemScrollOffset
    }
    if (stillToGo() > 0.5f) attempt {
        val progress = androidx.compose.animation.core.Animatable(0f)
        var done = 0f
        scroll {
            progress.animateTo(
                1f,
                tween((260 + items * 60).coerceAtMost(600), easing = androidx.compose.animation.core.FastOutSlowInEasing),
            ) {
                val share = if (done >= 1f) 1f else (value - done) / (1f - done)
                scrollBy(-stillToGo() * share)
                done = value
            }
        }
    }
    attempt { scrollToItem(0) }
}

/** ▲ and ▼ (see [steadyHold]). */
val VERTICAL_ARROWS = setOf(android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN)

/** ◀ and ▶ (see [steadyHold]: a row of buttons sliding along, as the cards' rows do). */
val HORIZONTAL_ARROWS = setOf(android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)

/**
 * Holding an arrow in [codes] moves one step every [com.cinematv.app.ui.theme.Motion.HELD_STEP_MS]
 * (the remote's quicker repeats are dropped): the page glides along at a pace it keeps up with, and
 * stops when you let go, as Home's rows do.
 */
@Composable
fun Modifier.steadyHold(codes: Set<Int> = VERTICAL_ARROWS): Modifier {
    val pace = remember { HeldPace() }
    return onPreviewKeyEvent { pace.drops(it, codes) }
}

/** The pace of a held arrow: which of the remote's repeats are dropped ([steadyHold]; lists with one sliding highlight: [glideGroup]). */
internal class HeldPace {
    private var last = 0L

    fun drops(e: androidx.compose.ui.input.key.KeyEvent, codes: Set<Int>): Boolean =
        e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.keyCode in codes &&
            drops(e.nativeKeyEvent.repeatCount, android.os.SystemClock.uptimeMillis())

    /** A press always counts; a repeat, only [com.cinematv.app.ui.theme.Motion.HELD_STEP_MS] after the last that did. */
    fun drops(repeatCount: Int, now: Long): Boolean {
        if (repeatCount > 0 && now - last < com.cinematv.app.ui.theme.Motion.HELD_STEP_MS) return true
        last = now
        return false
    }
}

object FocusMemories {
    private val all = HashMap<String, FocusMemory>()
    fun get(id: String): FocusMemory = all.getOrPut(id) { FocusMemory() }
    /** The item highlighted last anywhere on the main pages (leaving the side menu returns to it). */
    val page = FocusMemory(userOnly = true)
    /** A new window: every row, list and keyboard starts at its first item, as when the app starts ([UiSession]). */
    internal fun reset() { all.clear(); page.last = null }
}

@Composable
fun rememberFocusMemory(id: String? = null): FocusMemory = remember(id) { id?.let { FocusMemories.get(it) } ?: FocusMemory() }

/** Makes this item part of [mem] under [key]. */
@Composable
fun Modifier.memorized(mem: FocusMemory, key: Any): Modifier {
    val r = remember(mem, key) { FocusRequester() }
    return this.focusRequester(r)
        .then(OnScreenElement(mem, key, r))
        .onFocusChanged { if (it.hasFocus && (!mem.userOnly || KeyLog.navigating())) mem.last = key }
}

/**
 * Registers an item in a [FocusMemory] exactly while it is attached to the screen (lists recycle
 * cards that scroll away: this follows the item itself, not its composition).
 */
private data class OnScreenElement(val mem: FocusMemory, val key: Any, val r: FocusRequester) :
    androidx.compose.ui.node.ModifierNodeElement<OnScreenNode>() {
    override fun create() = OnScreenNode(mem, key, r)
    override fun update(node: OnScreenNode) { node.set(mem, key, r) }
}

private class OnScreenNode(var mem: FocusMemory, var key: Any, var r: FocusRequester) : Modifier.Node() {
    override fun onAttach() { mem.register(key, r) }
    override fun onDetach() { mem.unregister(key, r) }
    fun set(m: FocusMemory, k: Any, req: FocusRequester) {
        if (m === mem && k == key && req === r) return
        if (isAttached) mem.unregister(key, r)
        mem = m; key = k; r = req
        if (isAttached) mem.register(key, r)
    }
}

/** Records this item as the page's last highlighted spot (see [FocusMemories.page]). */
@Composable
fun Modifier.pageSpot(): Modifier {
    val key = remember { Any() }
    return memorized(FocusMemories.page, key)
}

/**
 * A row of cards (or buttons). Entering it with the arrows lands on the remembered item (else
 * [fallback], else the nearest one). A focus request made by the app itself (returning to a card, a
 * page's first item, a pop-up giving the highlight back…) comes as "Enter" and is never redirected:
 * it always goes exactly where it was asked to.
 * ▶ on its last item stays there (it never jumps to some card of another row further right);
 * ◀ on its first item still goes on (to the side menu). Mirrored in Arabic.
 */
@Composable
fun Modifier.enterRemembered(mem: FocusMemory, fallback: () -> Any? = { null }): Modifier {
    val end = endDirection()
    return this.focusProperties {
        onEnter = {
            if (requestedFocusDirection != androidx.compose.ui.focus.FocusDirection.Enter)
                mem.target(fallback()).let { if (it !== FocusRequester.Default) mem.ask(it) }
        }
        onExit = { if (requestedFocusDirection == end) cancelFocusChange() }
    }.focusGroup()
}

/**
 * Where an arrow goes from an item, said by the app's direction. Compose reads a focus rule's `start` and `end` by the
 * window's direction, and the app turns Arabic on only inside it (`LocalLayoutDirection`), so in Arabic they came out
 * mirrored: ▶ in Settings went to the page instead of the side menu (the owner's TV, 25 Dec). These name the screen's
 * side for the app's direction ([rtl]: the app's, from `LocalLayoutDirection`).
 */
fun androidx.compose.ui.focus.FocusProperties.towardStart(rtl: Boolean, to: FocusRequester) { if (rtl) right = to else left = to }
fun androidx.compose.ui.focus.FocusProperties.towardEnd(rtl: Boolean, to: FocusRequester) { if (rtl) left = to else right = to }

/** A line of buttons: ▶ past the last one stays there (mirrored in Arabic). */
@Composable
fun Modifier.endStop(): Modifier {
    val end = endDirection()
    return this.focusProperties { onExit = { if (requestedFocusDirection == end) cancelFocusChange() } }.focusGroup()
}

/**
 * A page or pane: ▲ on its top item and ▼ on its bottom one stay there (they never wander into the
 * side menu or a neighbouring pane); ◀ ▶ behave as usual unless [start] is given (where ◀ goes then,
 * and ▶ past the pane stays put).
 *
 * Only arrow presses are ever stopped here. The toolkit also asks a group's "exit" whenever the app
 * itself moves the highlight somewhere else (a pop-up opening, a page returning to a card); those
 * must always go through, or a pop-up could never take the highlight while it was in this pane.
 */
fun Modifier.verticalStop(start: (() -> FocusRequester)? = null, rtl: Boolean = false): Modifier =
    this.focusProperties {
        onExit = {
            val toStart = if (rtl) androidx.compose.ui.focus.FocusDirection.Right else androidx.compose.ui.focus.FocusDirection.Left
            val toEnd = if (rtl) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right
            when (requestedFocusDirection) {
                androidx.compose.ui.focus.FocusDirection.Up, androidx.compose.ui.focus.FocusDirection.Down -> cancelFocusChange()
                toStart -> start?.invoke()?.let { goTo(it) }
                toEnd -> if (start != null) cancelFocusChange()
                else -> Unit          // the app moving the highlight (never stopped)
            }
        }
    }.focusGroup()

@Composable
private fun endDirection(): androidx.compose.ui.focus.FocusDirection =
    if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl)
        androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right

/** A focus requester that knows whether its item is on screen (a custom move to it is only made then). */
class SafeRequester {
    val requester = FocusRequester()
    internal var attached = 0
    fun orDefault(): FocusRequester = if (attached > 0) requester else FocusRequester.Default
}

fun Modifier.safeRequester(s: SafeRequester): Modifier = this.focusRequester(s.requester).then(AttachCountElement(s))

private data class AttachCountElement(val s: SafeRequester) : androidx.compose.ui.node.ModifierNodeElement<AttachCountNode>() {
    override fun create() = AttachCountNode(s)
    override fun update(node: AttachCountNode) {
        if (node.s === s) return
        if (node.isAttached) { node.s.attached--; s.attached++ }
        node.s = s
    }
}

private class AttachCountNode(var s: SafeRequester) : Modifier.Node() {
    override fun onAttach() { s.attached++ }
    override fun onDetach() { s.attached-- }
}

/**
 * Set when a section is chosen in the side menu: the new page puts the highlight on its first card
 * (for a few seconds after the choice, while the page loads).
 */
object PageEntry {
    var stamp by mutableLongStateOf(0L)
        private set
    /** The section that was chosen: only that page reacts (the page fading out must not). */
    var target: String? = null
        private set
    /** Sections whose page is a grid of posters (they wait for their first poster). */
    internal val grids = HashSet<String>()
    fun request(section: String) { target = section; stamp = System.currentTimeMillis() }
    fun done() { stamp = 0L }
    /** A new window: no section chosen ([UiSession]); the grids pages said they are stay known. */
    internal fun reset() { stamp = 0L; target = null }
    fun pending(): Boolean = stamp > 0L && System.currentTimeMillis() - stamp < 15_000
    fun pendingFor(section: String?): Boolean = pending() && section != null && section == target
    fun isGrid(section: String): Boolean = section in grids
}

/** The main-menu section a page belongs to (provided by the main screen around each page). */
val LocalSection = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }


/**
 * Settings → Pictures, readable anywhere a picture is drawn (kept in step with the saved settings).
 */
object PictureSettings {
    var hdBackdrops by mutableStateOf(true)
    var backdropTurns by mutableStateOf(true)
    var backdropSeconds by mutableIntStateOf(9)
    /** Sharp card pictures (TMDB): the wide pictures with the title on them. Off: built from Cinemana's posters. */
    var hdPosters by mutableStateOf(true)
    /** The text reader checks the titles written on the card pictures (see [TitleReader]). */
    var readTitles by mutableStateOf(true)
    /** Titles in Arabic (cards' pictures and logos in Arabic first). */
    @Volatile var arabicTitles = false
    fun apply(s: com.cinematv.app.data.repo.AppSettings) {
        hdBackdrops = s.hdBackdrops; backdropTurns = s.backdropTurns
        backdropSeconds = s.backdropSeconds.coerceIn(4, 60); hdPosters = s.hdPosters; readTitles = s.readTitles
        arabicTitles = s.preferArabicTitles
    }
}

/**
 * A height that changes on every frame of an animation, read while laying out (as [height] would be, but a
 * change only lays out again: nothing is rebuilt).
 */
fun Modifier.fixedHeight(height: () -> Dp): Modifier = this.layout { measurable, constraints ->
    val h = height().roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
    layout(placeable.width, h) { placeable.place(0, 0) }
}

/**
 * The time of day shown on screen (the player's "Ends at"). The screens' pictures set a fixed one, so the same screen
 * draws the same picture each time and a real change stands out when they're compared with the approved ones.
 */
object WallClock {
    @Volatile var now: () -> Long = { System.currentTimeMillis() }
}
