@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinematv.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.theme.C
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
                if (runCatching { requester.requestFocus() }.isSuccess) {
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

    fun onFocus(detailsId: String?, isSeries: Boolean) {
        val id = detailsId?.takeIf { it.isNotBlank() } ?: return
        job?.cancel()
        // read here (main thread) and written by the background job: always under the same lock
        if (synchronized(done) { id in done }) return
        val app = CinemaApp.instance
        job = app.appScope.launch {
            delay(550)
            runCatching { app.repo.prefetchDetails(id, isSeries) }
            synchronized(done) {
                done += id
                if (done.size > 300) done.remove(done.first())
            }
        }
    }

    fun onFocus(v: Video) = onFocus(v.showId, v.isSeries || v.isEpisode)
}

/** Grey placeholder block that gently pulses while content loads (with the cards' corners). */
@Composable
fun Skeleton(modifier: Modifier, radius: Dp = com.cinematv.app.ui.theme.Ui.RadiusM) {
    val pulse = rememberInfiniteTransition(label = "skeleton")
    val a by pulse.animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "skA")
    Box(modifier.graphicsLayer { alpha = a }.background(C.SurfaceHi, RoundedCornerShape(radius)))
}

/** Placeholder rows of poster cards (Home, show pages). */
@Composable
fun SkeletonRows(rows: Int = 3, modifier: Modifier = Modifier, wideFirst: Boolean = false) {
    Column(modifier.fillMaxWidth().clipToBounds().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        repeat(rows) { r ->
            Column(Modifier.padding(start = com.cinematv.app.ui.theme.Ui.Edge)) {
                Skeleton(Modifier.width(200.dp).height(22.dp), 6.dp)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(com.cinematv.app.ui.theme.Ui.Gap)) {
                    val wide = wideFirst && r == 0
                    repeat(if (wide) 5 else 8) {
                        if (wide) Skeleton(Modifier.width(com.cinematv.app.ui.theme.Ui.Wide).aspectRatio(16f / 9f))
                        else Skeleton(Modifier.width(com.cinematv.app.ui.theme.Ui.Poster).aspectRatio(2f / 3f))
                    }
                }
            }
        }
    }
}

/**
 * Poster grids fill the whole width: as many columns as fit at (about) the Home card size, every
 * card stretched or shrunk a little so the row ends exactly at the right margin.
 */
object PosterCells : androidx.compose.foundation.lazy.grid.GridCells {
    fun columns(available: Int, spacing: Int, target: Int): Int =
        Math.round((available + spacing).toFloat() / (target + spacing)).coerceAtLeast(1)

    override fun androidx.compose.ui.unit.Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val n = columns(availableSize, spacing, com.cinematv.app.ui.theme.Ui.Poster.roundToPx())
        val total = availableSize - spacing * (n - 1)
        val cell = total / n
        val extra = total % n
        return List(n) { i -> cell + if (i < extra) 1 else 0 }
    }
}

/** Placeholder grid of posters (Movies, Series, History, lists). */
@Composable
fun SkeletonGrid(rows: Int = 2) {
    // Exactly the grid's columns, gaps and title lines, so posters appear where the placeholders were.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = com.cinematv.app.ui.theme.Ui.Gap
        val n = PosterCells.columns(maxWidth.value.toInt(), gap.value.toInt(), com.cinematv.app.ui.theme.Ui.Poster.value.toInt())
        val cardW = (maxWidth - gap * (n - 1)) / n
        val line = with(androidx.compose.ui.platform.LocalDensity.current) { com.cinematv.app.ui.theme.Txt.cardTitle.lineHeight.toDp() }
    Column(Modifier.fillMaxWidth().clipToBounds(), verticalArrangement = Arrangement.spacedBy(com.cinematv.app.ui.theme.Ui.RowGap)) {
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                repeat(n) {
                    Column(Modifier.width(cardW)) {
                        Skeleton(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                        // the title's two lines, as far below the poster and as tall as a card's
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.height(line), contentAlignment = Alignment.CenterStart) {
                            Skeleton(Modifier.width(110.dp).height(14.dp), 4.dp)
                        }
                        Box(Modifier.height(line), contentAlignment = Alignment.CenterStart) {
                            Skeleton(Modifier.width(70.dp).height(12.dp), 4.dp)
                        }
                    }
                }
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
    private val live = HashMap<Any, FocusRequester>()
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

    internal fun register(key: Any, r: FocusRequester) { live[key] = r }
    internal fun unregister(key: Any, r: FocusRequester) { if (live[key] === r) live.remove(key) }

    /** The remembered item, else [fallback], when on screen; otherwise the normal nearest-item move. */
    fun target(fallback: Any? = null): FocusRequester =
        last?.let { live[it] } ?: fallback?.let { live[it] } ?: FocusRequester.Default

    /** Highlights the remembered item if it is on screen. */
    fun requestLast(): Boolean {
        val r = last?.let { live[it] } ?: return false
        return runCatching { r.requestFocus() }.isSuccess
    }

    /** Highlights the item [key] if it is on screen. */
    fun request(key: Any?): Boolean {
        val r = key?.let { live[it] } ?: return false
        return runCatching { r.requestFocus() }.isSuccess
    }
}

/**
 * How a page follows the highlight from one line to the next (Home's rows, a title's sections, a grid's
 * lines): the rows' own glide ([com.cinematv.app.ui.theme.Motion.Glide]), which carries on smoothly
 * when the next press comes before it ends: its speed is kept, so holding ▲/▼ slides the page along
 * evenly instead of starting again at every step. It also says how far it still has to go
 * ([remaining]), so the highlight can stay where it is while the page slides the next line under it,
 * as a row slides its cards under its highlight.
 */
@Stable
class PageGlide {
    private val anim = androidx.compose.animation.core.Animatable(0f)
    /** Where the glide under way has got to, and where it goes (counted from where it started). */
    private var current by mutableFloatStateOf(0f)
    private var target by mutableFloatStateOf(0f)
    private var job: Job? = null

    /** How far the page still has to move (px; more than 0 while its content still moves up). */
    val remaining: Float get() = target - current

    /** When the highlight last went from one line to another, and when a row last drew its ring. */
    private var movedAt = 0L
    private var ringAt = 0L
    /** Where a row last drew its ring, from the row's start (the next row's ring starts there). */
    var ringX = Float.NaN
        private set

    /** The highlight went from one line to another (not in from elsewhere). */
    fun lineChanged() { movedAt = android.os.SystemClock.uptimeMillis() }

    /** A row drew its ring at [x]. */
    fun ringDrawn(x: Float) { ringX = x; ringAt = android.os.SystemClock.uptimeMillis() }

    /** The ring goes on from the line before (it was showing a moment ago): no growing in again. */
    fun ringContinues(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        return now - movedAt < 150 && now - ringAt < 150 && !ringX.isNaN()
    }

    /** Glides the page by [delta] px from where it is now (from where the glide under way has got to). */
    fun glide(scope: kotlinx.coroutines.CoroutineScope, state: androidx.compose.foundation.gestures.ScrollableState, delta: Float) {
        val running = job?.isActive == true
        if (!running) { current = 0f; target = 0f }                       // a new glide counts from here
        val from = current
        val to = from + delta
        if (running && kotlin.math.abs(to - target) < 0.5f) return       // already on its way there
        if (!running && kotlin.math.abs(delta) < 0.5f) return           // already there
        val speed = if (running) anim.velocity else 0f
        target = to
        job?.cancel()
        job = scope.launch {
            val me = coroutineContext[Job]
            try {
                state.scroll {
                    var last = from
                    anim.snapTo(from)
                    anim.animateTo(to, com.cinematv.app.ui.theme.Motion.Glide, initialVelocity = speed) {
                        scrollBy(value - last)
                        last = value
                        current = value
                    }
                }
            } finally {
                // stopped by anything else (Back's glide to the top, a jump): nothing left to go
                if (job === me) target = current
            }
        }
    }

    /** Brings item [index] of a list to its top. */
    fun follow(scope: kotlinx.coroutines.CoroutineScope, state: androidx.compose.foundation.lazy.LazyListState, index: Int) {
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null) scope.launch { runCatching { state.animateScrollToItem(index) } }
        else glide(scope, state, item.offset.toFloat())
    }
}

/** The page's [PageGlide], for the rows on it (their ring stays put while the page slides). */
val LocalPageGlide = staticCompositionLocalOf<PageGlide?> { null }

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
    if (firstVisibleItemIndex > LIST_GLIDE_MAX) runCatching { scrollToItem(LIST_GLIDE_FROM) }
    val items = firstVisibleItemIndex
    fun stillToGo(): Float {
        val info = layoutInfo
        val seen = info.visibleItemsInfo
        val average = if (seen.isEmpty()) 0f else seen.sumOf { it.size }.toFloat() / seen.size
        return firstVisibleItemIndex * (average + info.mainAxisItemSpacing) + firstVisibleItemScrollOffset
    }
    if (stillToGo() > 0.5f) runCatching {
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
    runCatching { scrollToItem(0) }
}

/** ▲ and ▼ (see [steadyHold]). */
val VERTICAL_ARROWS = setOf(android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN)

/**
 * Holding an arrow in [codes] moves one step every [com.cinematv.app.ui.theme.Motion.HELD_STEP_MS]
 * (the remote's quicker repeats are dropped): the page glides along at a pace it keeps up with, and
 * stops when you let go, as Home's rows do.
 */
@Composable
fun Modifier.steadyHold(codes: Set<Int> = VERTICAL_ARROWS): Modifier {
    val last = remember { LongArray(1) }
    return onPreviewKeyEvent { e ->
        if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || e.nativeKeyEvent.keyCode !in codes) return@onPreviewKeyEvent false
        val now = android.os.SystemClock.uptimeMillis()
        if (e.nativeKeyEvent.repeatCount > 0 && now - last[0] < com.cinematv.app.ui.theme.Motion.HELD_STEP_MS) return@onPreviewKeyEvent true
        last[0] = now
        false
    }
}

object FocusMemories {
    private val all = HashMap<String, FocusMemory>()
    fun get(id: String): FocusMemory = all.getOrPut(id) { FocusMemory() }
    /** The item highlighted last anywhere on the main pages (leaving the side menu returns to it). */
    val page = FocusMemory(userOnly = true)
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
        enter = { if (it == androidx.compose.ui.focus.FocusDirection.Enter) FocusRequester.Default else mem.target(fallback()) }
        exit = { if (it == end) FocusRequester.Cancel else FocusRequester.Default }
    }.focusGroup()
}

/** A line of buttons: ▶ past the last one stays there (mirrored in Arabic). */
@Composable
fun Modifier.endStop(): Modifier {
    val end = endDirection()
    return this.focusProperties { exit = { if (it == end) FocusRequester.Cancel else FocusRequester.Default } }.focusGroup()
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
        exit = { dir ->
            val toStart = if (rtl) androidx.compose.ui.focus.FocusDirection.Right else androidx.compose.ui.focus.FocusDirection.Left
            val toEnd = if (rtl) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right
            when (dir) {
                androidx.compose.ui.focus.FocusDirection.Up, androidx.compose.ui.focus.FocusDirection.Down -> FocusRequester.Cancel
                toStart -> start?.invoke() ?: FocusRequester.Default
                toEnd -> if (start != null) FocusRequester.Cancel else FocusRequester.Default
                else -> FocusRequester.Default          // the app moving the highlight (never stopped)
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
    var hdPosters by mutableStateOf(true)
    var seasonPosters by mutableStateOf(true)
    fun apply(s: com.cinematv.app.data.repo.AppSettings) {
        hdBackdrops = s.hdBackdrops; backdropTurns = s.backdropTurns
        backdropSeconds = s.backdropSeconds.coerceIn(4, 60); hdPosters = s.hdPosters
        seasonPosters = s.seasonPosters
    }
}
