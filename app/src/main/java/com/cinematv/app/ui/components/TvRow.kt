@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.components

import com.cinematv.app.attempt
import android.view.KeyEvent as K
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.cinematv.app.ui.theme.C
import com.cinematv.app.ui.theme.Motion
import com.cinematv.app.ui.theme.Ui
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The cards of a [TvRow]: how wide a card is, and the part of it that lights up (its picture: where it
 * starts in the card, its size and corners) and how much the card grows when highlighted.
 */
@Immutable
class CardFrame(val cardWidth: Dp, val width: Dp, val height: Dp, val corner: Dp, val scale: Float, val inset: Dp = 0.dp)

object CardFrames {
    val Wide = CardFrame(Ui.Wide, Ui.Wide, Ui.Wide * (9f / 16f), Ui.RadiusM, Motion.GROW)
    /** Cast & crew: a round photo in the middle of a slightly wider card. */
    val Person = CardFrame(112.dp, 96.dp, 96.dp, 48.dp, Motion.GROW_ROUND, inset = 8.dp)
}

/**
 * Lets a page put the highlight on a [TvRow] from outside (Home's top row is the page's top: the
 * highlight lands there when Home opens, and Back goes back up to it).
 */
class TvRowHandle {
    internal var focuser: (() -> Boolean)? = null
    /** Highlights the row's card at its highlight (the one you were on), when the row is on screen. */
    fun focus(): Boolean = runCatching { focuser?.invoke() }.getOrNull() ?: false
}

/** Inside a [TvRow]: the row draws the highlight ring (it stays put while the cards slide); a card only grows. */
val LocalRowRing = staticCompositionLocalOf { false }

/**
 * Goes up each time Home starts over (Home chosen again in the side menu): the [TvRow]s under it go
 * back to their first card.
 */
val LocalRowsRestart = compositionLocalOf { 0 }

/** How the cards slide (and how the ring moves at a row's end): quick, smooth, no bounce. */
private val RowSpring: AnimationSpec<Float> = Motion.Glide

/**
 * Brings the highlighted card to the row's start (instead of only just into view), so the cards slide
 * into the highlight. It places the card's middle: a highlighted card is drawn a little bigger and the
 * toolkit measures it at that size, so placing its edge left every card after the first slightly too
 * far in (off the ring, and with a sliver of the card before it showing). [widthPx]: the card's
 * picture at its normal size. Works in the row's own coordinates (left to right in either language).
 */
private class PinToStart(
    private val startPx: Float, private val widthPx: Float, private val rtl: Boolean,
    /** The row stays where it is (Back walking the highlight back to the first card, the row already there). */
    private val still: () -> Boolean,
) : GlidingSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (still()) return 0f
        val middle = offset + size / 2
        val wanted = if (rtl) containerSize - startPx - widthPx / 2 else startPx + widthPx / 2
        return middle - wanted
    }
}

/** Rounds a going-round row holds (far more than anyone scrolls in one go; see "Going round" below). */
private const val ROUNDS = 1000
/** A row that goes round both ways starts in this round (as many rounds before it as after). */
private const val MIDDLE_ROUND = ROUNDS / 2
/** The most cards a going-round row moves back by at a time (see "Going round"). */
private const val MOVE_BACK_MAX = 90
/** Back glides over at most this many cards; from further along it first jumps to [GLIDE_FROM]. */
private const val GLIDE_MAX = 24
private const val GLIDE_FROM = 8
/** A row loads more of its category when the highlight is this many cards from the end. */
private const val NEAR_END = 8
/** Room above and below the cards (they grow when highlighted). */
private val ROW_PAD = 12.dp
/**
 * Cards that slid past the highlight are hidden from this far before it: just past the ring of the
 * grown card (about 10 dp: half its 5 % growth, the gap and the ring), and less than the gap between
 * cards, so no sliver of the card before it ever shows.
 */
private val HIDE_BEFORE = Ui.Gap - 1.dp
private val RING_STROKE = Ui.Ring       // the same ring as a card's own (tvFocusable)
private val RING_GAP = Ui.RingGap

/** Keys a row ignores while it slides back to its first card. */
private val ROW_KEYS = setOf(
    K.KEYCODE_DPAD_LEFT, K.KEYCODE_DPAD_RIGHT, K.KEYCODE_DPAD_UP, K.KEYCODE_DPAD_DOWN,
    K.KEYCODE_DPAD_CENTER, K.KEYCODE_ENTER, K.KEYCODE_NUMPAD_ENTER,
)

/**
 * A row of cards with a fixed highlight, as on Prime Video: the highlighted card sits at the row's
 * start and the cards slide into it; the cards it passed are hidden. At the end of a row that can't
 * slide any further, the highlight itself moves on over the last cards.
 *
 * Home rows ([home]) also:
 *  - go round: after the last card the first one comes again, as if the row carried on (once there is
 *    nothing more to load, [complete], and only when the cards don't all fit on the screen);
 *  - load the rest of their category as the highlight nears the end ([onNearEnd]);
 *  - Back slides the row back to its first card (the next ◀ then opens the side menu).
 *
 * A row that goes round [bothWays] (a title's More like this: no first or last title there) goes
 * round to the left as well: ◀ on the card it starts with goes on to the last one, and Back is the
 * page's own (no first card to go back to).
 *
 * [key] must be unique within [entries]. [card] draws one card: [index] is its place in the row (from
 * the card it starts with) and [slot] a key unique to that place (a title met again in another round
 * has its own), for the card's way back to it from another page. Entering the row lands on the card
 * you left, else on [entry] (by default the first card). A row shows where you left it, even after
 * the page itself was left (its place is kept in [memory]).
 */
@Composable
fun <T> TvRow(
    entries: List<T>,
    key: (T) -> String,
    frame: CardFrame,
    memory: FocusMemory,
    modifier: Modifier = Modifier,
    state: LazyListState? = null,
    home: Boolean = false,
    bothWays: Boolean = false,
    complete: Boolean = true,
    onNearEnd: (() -> Unit)? = null,
    entry: (() -> Any?)? = null,
    handle: TvRowHandle? = null,
    card: @Composable (item: T, index: Int, slot: String) -> Unit,
) {
    val n = entries.size
    if (n == 0) return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val outerSpec = LocalBringIntoViewSpec.current
    val scope = rememberCoroutineScope()
    val nearEnd = rememberUpdatedState(onNearEnd)
    val density = LocalDensity.current
    // Both ways: the row starts in its middle round (decided before it's measured, from the screen's
    // width: rows going both ways span the screen).
    val screenPx = with(density) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
    fun contentWidthOf(count: Int) = with(density) { 2 * Ui.Edge.toPx() + count * (frame.cardWidth.toPx() + Ui.Gap.toPx()) - Ui.Gap.toPx() }
    val bothLoop = bothWays && complete && n > 1 && contentWidthOf(n) > screenPx + 1f
    val base = if (bothLoop) MIDDLE_ROUND * n else 0
    // The row's place: kept by the page while the row is on screen, else in [memory] (unless Home started
    // over since: then the row starts again at its first card, and so does entering it).
    val restartNow = LocalRowsRestart.current
    val kept = remember {
        if (memory.rowIndex != null && memory.rowRestart != restartNow) { memory.rowIndex = null; memory.last = null }
        memory.rowIndex?.let { Triple(it, memory.rowOffset, memory.rowShift) }
    }
    // (made ahead below the screen, a row's cards are made one by one between frames, as many as will be in sight:
    // Compose makes two on its own, and the others all together in the frame the row is first measured in)
    val inSight = kotlin.math.ceil(screenPx / with(density) { (frame.cardWidth + Ui.Gap).toPx() }).toInt().coerceIn(2, 12)
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    val st = state ?: rememberLazyListState(
        kept?.first ?: base, kept?.second ?: 0, remember(inSight) { androidx.compose.foundation.lazy.LazyListPrefetchStrategy(inSight) },
    )
    val made = LocalCardsMade.current
    val firstShown = remember { st.firstVisibleItemIndex }      // (a row left further along shows from there)

    // Read only where they're needed (drawing, effects), so moving along the row never recomposes it.
    val rowFocused = remember { mutableStateOf(false) }
    val focusedAt = remember { mutableIntStateOf(0) }
    val returning = remember { mutableStateOf(false) }
    val stepping = remember { mutableStateOf(false) }      // Back's walk to the first card (see Back below)
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val ringAt = remember { mutableFloatStateOf(Float.NaN) }   // NaN: not placed since the row was entered
    val ringGrow = remember { Animatable(0f) }                // 0..1: grows with the card you enter on
    val lastStep = remember { LongArray(1) }
    // How many rounds a going-round row was quietly moved back by (see "Going round"); kept with its place.
    val shift = rememberSaveable { mutableIntStateOf(kept?.third ?: 0) }
    val restartSeenNow = rememberUpdatedState(restartNow)
    LaunchedEffect(st, memory) {
        snapshotFlow { Triple(st.firstVisibleItemIndex, st.firstVisibleItemScrollOffset, shift.intValue) }.collect { (i, o, s) ->
            memory.rowIndex = i; memory.rowOffset = o; memory.rowShift = s; memory.rowRestart = restartSeenNow.value
        }
    }

    // How wide the row is: the page's width ([LocalRowWidth]), or as it turns out to be. (Until 1.67 a
    // BoxWithConstraints told: it makes what's in it only as it's measured, so Compose, making a row ahead, never saw
    // the cards in it, and made them all in one frame as the row came near.)
    val pageWidth = LocalRowWidth.current
    val measured = remember { mutableIntStateOf(0) }
    val guessPx = if (pageWidth != Dp.Unspecified) with(density) { pageWidth.roundToPx() } else screenPx.toInt()
    Box(modifier.fillMaxWidth().onSizeChanged { if (it.width > 0 && kotlin.math.abs(it.width - (if (measured.intValue > 0) measured.intValue else guessPx)) > 1) measured.intValue = it.width }) {
        val widthPx = (if (measured.intValue > 0) measured.intValue else guessPx).toFloat()
        val edgePx = with(density) { Ui.Edge.toPx() }
        val gapPx = with(density) { Ui.Gap.toPx() }
        val stepPx = with(density) { frame.cardWidth.toPx() } + gapPx
        val insetPx = with(density) { frame.inset.toPx() }
        val pictureWidthPx = with(density) { frame.width.toPx() }
        fun contentWidth(count: Int) = 2 * edgePx + count * stepPx - gapPx
        val loops = if (bothWays) bothLoop else home && complete && n > 1 && contentWidth(n) > widthPx + 1f
        val count = if (loops) n * ROUNDS else n
        // A card's key: its title's, plus its round in a going-round row (counted from the rounds the
        // row was moved back by, so a card keeps its key when the row moves back; both ways, from the
        // middle round).
        fun slot(i: Int): String {
            val k = key(entries[i % n])
            val round = if (loops) i / n - (if (bothWays) MIDDLE_ROUND else 0) + shift.intValue else 0
            return if (round == 0) k else "$round:$k"
        }
        // Where the highlighted card's picture comes to rest, from the row's start: the row's start
        // itself, or further on near the end of a row that can't slide that far.
        fun restAt(index: Int): Float {
            val maxScroll = (contentWidth(count) - widthPx).coerceAtLeast(0f)
            val wanted = index * stepPx
            return edgePx + insetPx + wanted - minOf(wanted, maxScroll)
        }
        fun ringTarget() = restAt(if (returning.value) 0 else focusedAt.intValue)
        // A card taken out of the row while highlighted (Remove from Continue watching / Recently watched):
        // the highlight goes to the card now in its place, instead of being lost somewhere on the page.
        val focusedEntry = remember { arrayOfNulls<String>(1) }
        val entryKeys = rememberUpdatedState(remember(entries) { entries.mapTo(HashSet()) { key(it) } })
        val countNow = rememberUpdatedState(count)
        val slotNow = rememberUpdatedState<(Int) -> String> { i -> slot(i) }
        fun keepHighlight() = scope.launch {
            repeat(3) { withFrameNanos { } }              // the row is laid out without it first
            if (rowFocused.value) return@launch
            val c = countNow.value
            if (c == 0) return@launch
            val i = focusedAt.intValue.coerceIn(0, c - 1)
            repeat(10) {
                if (memory.request(slotNow.value(i))) return@launch
                withFrameNanos { }
            }
        }
        // the card itself starts at the row's start (its picture [CardFrame.inset] further in)
        val pin = remember(edgePx, insetPx, pictureWidthPx, rtl) { PinToStart(edgePx + insetPx, pictureWidthPx, rtl) { stepping.value } }

        // Going round: the row holds its cards in rounds, one after another, so the first card simply
        // comes again after the last. Once the row stands still on a card of a later round, it quietly
        // moves back to the same card of the first round: the same titles all around, and the cards
        // keep their keys (the same cards stay on screen, highlight and all), so nothing changes on
        // screen. The rounds never pile up: ◀ and Back only ever go back to the real first card.
        // The first card reached by going round stays one round in: it comes after the last card, so ◀
        // steps back to that one, and Back glides back from it to the real first card.
        // Both ways, the row starts in its middle round and moves back (or on) to it the same way.
        // (The list keeps each card in place by its key; it finds a card that moved up to about 100
        // places, so a row moves back at most [MOVE_BACK_MAX] cards at a time, a few times if needed.)
        val home0 = base       // where the row's own round starts (the middle one when it goes round both ways)
        // From outside (see [TvRowHandle]): the card you were on, else the one at the row's highlight.
        if (handle != null) SideEffect {
            handle.focuser = {
                val atRing = st.layoutInfo.visibleItemsInfo.firstOrNull { it.offset >= -2 }?.index
                memory.requestLast() || (atRing != null && memory.request(slotNow.value(atRing))) || memory.request(slotNow.value(home0))
            }
        }
        // The card an arrow lands on as it comes into the row: the one you left, else [entry], else the one at the
        // row's highlight. The row asks it itself ([enterRemembered]); when it doesn't take that (the owner's TV:
        // TECHNICAL_DEBT.md 4c), Compose goes on to the card nearest to where the highlight was, a few cards along
        // (below the fourth card of the row above, say), or to one made ahead whose place on screen it doesn't know; the
        // row then slid to it, as if ▶ had been pressed four times (the owner's TV, 26 Dec). So no other card can be
        // come upon by an arrow from outside the row.
        fun entryCard(): Any? = memory.entering(entry?.invoke() ?: slot(home0)) {
            st.layoutInfo.visibleItemsInfo.firstOrNull { it.offset >= -2 }?.let { slot(it.index) }
        }
        fun outsideOwnRound(i: Int) = if (bothWays) i !in home0 until home0 + n else i >= n
        fun moveBackRounds(): Boolean {
            val i = focusedAt.intValue
            if (!loops || !outsideOwnRound(i)) return false
            val rounds = if (bothWays) ((i - (home0 + i % n)) / n).coerceIn(-MOVE_BACK_MAX / n, MOVE_BACK_MAX / n)
                else minOf((i - (if (i % n == 0) n else i % n)) / n, MOVE_BACK_MAX / n)
            if (rounds == 0 || (!bothWays && rounds < 0)) return false
            // only while the highlighted card sits at the row's start (as it does when the row is still)
            val at = st.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i } ?: return false
            if (kotlin.math.abs(at.offset) > 2) return false
            shift.intValue += rounds
            focusedAt.intValue = i - rounds * n
            return true
        }
        if (loops) LaunchedEffect(n) {
            snapshotFlow { !st.isScrollInProgress && !returning.value && outsideOwnRound(focusedAt.intValue) }
                .filter { it }
                .collect { while (moveBackRounds()) repeat(2) { withFrameNanos { } } }
        }

        // The ring appears on the card you enter the row on, stays put while the cards slide, and only
        // moves at the end of a row (or in a row whose cards all fit), gliding like the cards do.
        LaunchedEffect(count, widthPx, stepPx) {
            snapshotFlow { rowFocused.value to ringTarget() }.collectLatest { (focused, target) ->
                val from = ringAt.floatValue
                when {
                    !focused -> ringAt.floatValue = Float.NaN
                    from.isNaN() || kotlin.math.abs(from - target) < 0.5f -> ringAt.floatValue = target
                    else -> animate(from, target, animationSpec = RowSpring) { v, _ -> ringAt.floatValue = v }
                }
            }
        }
        // entering the row, the ring grows with the card (as the card's own ring used to)
        LaunchedEffect(Unit) {
            snapshotFlow { rowFocused.value }.collectLatest { focused ->
                if (!focused) ringGrow.snapTo(0f) else ringGrow.animateTo(1f, Motion.Grow)
            }
        }
        // More cards arrived (or the row now goes round) while the highlight was on its last cards: the
        // highlighted card slides to the start, where the ring now is.
        LaunchedEffect(count) {
            if (rowFocused.value && !returning.value) attempt { st.animateScrollToItem(focusedAt.intValue) }
        }
        // the rest of the category is asked for as the highlight nears the end
        if (!complete) LaunchedEffect(n) {
            snapshotFlow { rowFocused.value && focusedAt.intValue >= n - NEAR_END }.filter { it }.collect { nearEnd.value?.invoke() }
        }
        /** Glides the row back to its first card (over at most [GLIDE_MAX] cards: from further along it jumps first). */
        suspend fun glideToStart() {
            if (st.firstVisibleItemIndex > GLIDE_MAX) attempt { st.scrollToItem(GLIDE_FROM) }
            val cards = st.firstVisibleItemIndex
            val distance = cards * stepPx + st.firstVisibleItemScrollOffset
            if (distance > 0.5f) attempt {
                st.animateScrollBy(-distance, tween((260 + cards * 20).coerceAtMost(600), easing = FastOutSlowInEasing))
            }
            attempt { st.scrollToItem(0) }
        }
        // Home starting over: the row goes back to its first card (gliding there if it's on screen; a row
        // that comes on screen later is simply there), and entering it lands on that card.
        val restart = LocalRowsRestart.current
        val restartSeen = rememberSaveable { mutableIntStateOf(restart) }
        val shownBefore = remember { BooleanArray(1) }
        LaunchedEffect(restart) {
            val onScreen = shownBefore[0]
            shownBefore[0] = true
            if (restart == restartSeen.intValue) return@LaunchedEffect
            restartSeen.intValue = restart
            memory.last = null
            focusedAt.intValue = 0
            if (onScreen && !bothWays) glideToStart() else attempt { st.scrollToItem(home0) }
        }
        // Back in a Home row: the row glides back to its first card and the highlight lands on it (also
        // from the first card met again by going round). On the real first card Back goes on up the page.
        val canReturn = remember(home) { derivedStateOf { home && rowFocused.value && focusedAt.intValue > 0 } }
        BackWhen(canReturn) {
            if (returning.value) return@BackWhen
            returning.value = true
            scope.launch {
                try {
                    // the row stops sliding first, and counts from the current round's first card
                    snapshotFlow { st.isScrollInProgress }.first { !it }
                    while (moveBackRounds()) repeat(2) { withFrameNanos { } }   // (laid out at its new place)
                    // a quick glide back over the cards in between (from far along, the row first jumps to
                    // a few cards from the start: no blur of dozens of cards)
                    glideToStart()
                    val first = slot(0)
                    repeat(8) {
                        KeyLog.moving()          // (the side menu then brings you back to this first card)
                        if (memory.request(first)) return@launch
                        withFrameNanos { }
                    }
                    // The first card didn't take the highlight when asked: the row stood at its start while the
                    // highlight stayed on the card Back was pressed on, out of sight, and every Back after it did
                    // nothing (the owner's TV, 25 Dec; why it refuses the app's own requests isn't known: TECHNICAL_DEBT.md
                    // 4c). So it goes back as ◀ takes it (which works there), a card a frame, the row staying where it
                    // is meanwhile; from a card out of sight the first ◀ lands on the last one on screen.
                    val toStart = if (rtl) androidx.compose.ui.focus.FocusDirection.Right else androidx.compose.ui.focus.FocusDirection.Left
                    stepping.value = true
                    try {
                        var stuck = 0
                        var steps = 0
                        while (rowFocused.value && focusedAt.intValue > 0 && stuck < 3 && steps++ < countNow.value + 3) {
                            val before = focusedAt.intValue
                            KeyLog.moving()
                            focusManager.moveFocus(toStart)
                            withFrameNanos { }
                            if (focusedAt.intValue < before) stuck = 0 else stuck++
                        }
                    } finally {
                        stepping.value = false
                    }
                    // still not there: the row goes back to the highlight, never left out of sight (the next Back
                    // tries again from there)
                    if (rowFocused.value && focusedAt.intValue > 0) attempt { st.animateScrollToItem(focusedAt.intValue) }
                } finally {
                    returning.value = false
                }
            }
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides pin) {
            LazyRow(
                state = st,
                modifier = Modifier
                    .drawWithContent {
                        // the cards that slid past the highlight are hidden just before it
                        val hideAt = edgePx + insetPx - HIDE_BEFORE.toPx()
                        val far = 100_000f
                        if (rtl) clipRect(-far, -far, size.width - hideAt, size.height + far) { this@drawWithContent.drawContent() }
                        else clipRect(hideAt, -far, size.width + far, size.height + far) { this@drawWithContent.drawContent() }
                        if (!rowFocused.value) return@drawWithContent
                        val x = ringAt.floatValue.takeUnless { it.isNaN() } ?: ringTarget()
                        val fw = frame.width.toPx()
                        val fh = frame.height.toPx()
                        val scale = 1f + (frame.scale - 1f) * ringGrow.value
                        val sw = fw * scale
                        val sh = fh * scale
                        val stroke = RING_STROKE.toPx()
                        val out = RING_GAP.toPx() + stroke / 2
                        val left = if (rtl) size.width - x - fw else x
                        val cx = left + fw / 2
                        val cy = ROW_PAD.toPx() + fh / 2
                        val r = frame.corner.toPx() * scale + out
                        drawRoundRect(
                            C.Focus,
                            topLeft = Offset(cx - sw / 2 - out, cy - sh / 2 - out),
                            size = Size(sw + 2 * out, sh + 2 * out),
                            cornerRadius = CornerRadius(r, r),
                            style = Stroke(stroke),
                        )
                    }
                    .onPreviewKeyEvent { e ->
                        val code = e.nativeKeyEvent.keyCode
                        if (returning.value) return@onPreviewKeyEvent code in ROW_KEYS
                        if (e.type != KeyEventType.KeyDown || (code != K.KEYCODE_DPAD_LEFT && code != K.KEYCODE_DPAD_RIGHT)) return@onPreviewKeyEvent false
                        // waiting at the very end for more titles (the last try failed): ▶ asks again
                        val toEnd = if (rtl) K.KEYCODE_DPAD_LEFT else K.KEYCODE_DPAD_RIGHT
                        if (code == toEnd && !complete && focusedAt.intValue >= count - 1) nearEnd.value?.invoke()
                        // holding ◀/▶: one card at a steady pace (no pile of moves that carries on after you let go)
                        val now = android.os.SystemClock.uptimeMillis()
                        if (e.nativeKeyEvent.repeatCount > 0 && now - lastStep[0] < Motion.HELD_STEP_MS) return@onPreviewKeyEvent true
                        lastStep[0] = now
                        false
                    }
                    .onFocusChanged {
                        val lost = rowFocused.value && !it.hasFocus
                        rowFocused.value = it.hasFocus
                        val was = focusedEntry[0]
                        if (lost && was != null && was !in entryKeys.value) keepHighlight()
                    }
                    .enterRemembered(memory) { entryCard() },
                contentPadding = PaddingValues(horizontal = Ui.Edge, vertical = ROW_PAD),
                horizontalArrangement = Arrangement.spacedBy(Ui.Gap),
            ) {
                items(count, key = { i -> slot(i) }) { i ->
                    val s = slot(i)
                    Box(Modifier.memorized(memory, s).focusProperties {
                        if (!rowFocused.value && KeyLog.navigating()) entryCard()?.let { canFocus = it == s }
                    }.onFocusChanged { if (it.hasFocus) { focusedAt.intValue = i; focusedEntry[0] = key(entries[i % n]) } }) {
                        // a card's own contents scroll as usual; the row draws the ring
                        // (Home opening: a card whose turn hasn't come yet keeps its place empty: [CardsMade])
                        val turn = if (made == null) true else remember(made, i) { derivedStateOf { i - firstShown < made() } }.value
                        if (!turn) androidx.compose.foundation.layout.Spacer(Modifier.width(frame.cardWidth))
                        else CompositionLocalProvider(LocalBringIntoViewSpec provides outerSpec, LocalRowRing provides true) {
                            card(entries[i % n], i - home0, s)
                        }
                    }
                }
            }
        }
    }
}

/** How wide the page's rows are, told by the page (unspecified: the screen's width). */
val LocalRowWidth = androidx.compose.runtime.staticCompositionLocalOf { Dp.Unspecified }

/** How many of its first cards a row has on screen by now, while Home opens ([CardsMade]); null: all of them, as always. */
internal val LocalCardsMade = androidx.compose.runtime.compositionLocalOf<(() -> Int)?> { null }

/**
 * Home put on screen a card at a time (1.67): as it opens, the top row's first two cards in the first frame, so the
 * highlight is there and the remote works, then one more each frame, row after row, and then everything. (All at once,
 * it was one frame of about 0.7 s on the owner's TV, and nothing answered until it was over.) [back]: Home come back to
 * from a title: the row with the highlight whole at once, the rows below it a card a frame.
 * Rows are counted from the first one in sight ("0": Home's top row, or the one come back to).
 */
internal class CardsMade(private val back: Boolean = false, private val perRow: Int = 6, private val rows: Int = 2) {
    private val count = mutableIntStateOf(if (back) perRow else 2)
    private val below = androidx.compose.runtime.mutableStateOf(false)
    private var keys = 0
    val done: Boolean get() = count.intValue >= perRow * rows
    /** How many rows are there by now. */
    val rowsNow: Int get() = if (done) Int.MAX_VALUE else maxOf((count.intValue - 1) / perRow + 1, if (below.value) 2 else 1)
    /** How many cards row [i] has by now. */
    fun cardsOf(i: Int): Int = when {
        done || i < 0 || (back && i == 0) -> Int.MAX_VALUE
        else -> (count.intValue - i * perRow).coerceAtLeast(if (i == 1 && below.value) 1 else 0)
    }
    fun next() { if (!done) count.intValue++ }
    fun all() { count.intValue = perRow * rows }

    /**
     * A key pressed before all is there. The first finds what it needs: the card beside, or (▼, [down]) the row below's
     * first card, made for it now; after a second one everything is made at once. Whether ▼ is to be pressed again by
     * the app, the card it goes to being there only in a moment.
     */
    fun pressed(down: Boolean): Boolean {
        if (done) return false
        if (++keys > 1) all()
        val waits = down && cardsOf(1) < 2
        if (down) below.value = true
        return waits || (down && keys > 1)
    }
}

/** A Back handler that is on while [on] is (read here, so turning it on or off redraws nothing else). */
@Composable
private fun BackWhen(on: State<Boolean>, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = on.value, onBack = onBack)
}
