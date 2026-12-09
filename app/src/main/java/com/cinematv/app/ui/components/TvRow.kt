@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinematv.app.ui.components

import android.view.KeyEvent as K
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.cinematv.app.ui.theme.C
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
    val Poster = CardFrame(Ui.Poster, Ui.Poster, Ui.Poster * 1.5f, Ui.RadiusM, 1.05f)
    val Wide = CardFrame(Ui.Wide, Ui.Wide, Ui.Wide * (9f / 16f), Ui.RadiusM, 1.05f)
    /** Cast & crew: a round photo in the middle of a slightly wider card. */
    val Person = CardFrame(112.dp, 96.dp, 96.dp, 48.dp, 1.1f, inset = 8.dp)
}

/** Inside a [TvRow]: the row draws the highlight ring (it stays put while the cards slide); a card only grows. */
val LocalRowRing = staticCompositionLocalOf { false }

/**
 * Goes up each time Home starts over (Home chosen again in the side menu): the [TvRow]s under it go
 * back to their first card.
 */
val LocalRowsRestart = compositionLocalOf { 0 }

/** How the cards slide (and how the ring moves at a row's end): quick, smooth, no bounce. */
private val RowSpring: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 650f)
/** How a highlighted card grows (the same spring as [tvFocusable]'s). */
private val CardGrow: AnimationSpec<Float> = spring(dampingRatio = 0.75f, stiffness = 380f)

/**
 * Brings the highlighted card to the row's start (instead of only just into view), so the cards slide
 * into the highlight. It places the card's middle: a highlighted card is drawn a little bigger and the
 * toolkit measures it at that size, so placing its edge left every card after the first slightly too
 * far in (off the ring, and with a sliver of the card before it showing). [widthPx]: the card's
 * picture at its normal size. Works in the row's own coordinates (left to right in either language).
 */
private class PinToStart(private val startPx: Float, private val widthPx: Float, private val rtl: Boolean) : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> get() = RowSpring
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val middle = offset + size / 2
        val wanted = if (rtl) containerSize - startPx - widthPx / 2 else startPx + widthPx / 2
        return middle - wanted
    }
}

/** Rounds a going-round row holds (far more than anyone scrolls in one go; see "Going round" below). */
private const val ROUNDS = 1000
/** The most cards a going-round row moves back by at a time (see "Going round"). */
private const val MOVE_BACK_MAX = 90
/** Back glides over at most this many cards; from further along it first jumps to [GLIDE_FROM]. */
private const val GLIDE_MAX = 24
private const val GLIDE_FROM = 8
/** A row loads more of its category when the highlight is this many cards from the end. */
private const val NEAR_END = 8
/** Holding ◀/▶: one card this often (ms), a pace the sliding row keeps up with. */
private const val HELD_STEP_MS = 110L
/** Room above and below the cards (they grow when highlighted). */
private val ROW_PAD = 12.dp
/** Cards that slid past the highlight are hidden from this far before it (the ring and the grown card still show). */
private val HIDE_BEFORE = 16.dp
private val RING_STROKE = 2.5.dp
private val RING_GAP = 3.dp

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
 * [key] must be unique within [entries]. [card] draws one card: [index] is its place in the row and
 * [slot] a key unique to that place (a title met again in a later round has its own), for the card's
 * way back to it from another page. Entering the row lands on the card you left, else on [entry]
 * (by default the first card).
 */
@Composable
fun <T> TvRow(
    entries: List<T>,
    key: (T) -> String,
    frame: CardFrame,
    memory: FocusMemory,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    home: Boolean = false,
    complete: Boolean = true,
    onNearEnd: (() -> Unit)? = null,
    entry: (() -> Any?)? = null,
    card: @Composable (item: T, index: Int, slot: String) -> Unit,
) {
    val n = entries.size
    if (n == 0) return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val outerSpec = LocalBringIntoViewSpec.current
    val scope = rememberCoroutineScope()
    val nearEnd = rememberUpdatedState(onNearEnd)

    // Read only where they're needed (drawing, effects), so moving along the row never recomposes it.
    val rowFocused = remember { mutableStateOf(false) }
    val focusedAt = remember { mutableIntStateOf(0) }
    val returning = remember { mutableStateOf(false) }
    val ringAt = remember { mutableFloatStateOf(Float.NaN) }   // NaN: not placed since the row was entered
    val ringGrow = remember { Animatable(0f) }                // 0..1: grows with the card you enter on
    val lastStep = remember { LongArray(1) }
    // How many rounds a going-round row was quietly moved back by (see "Going round"); kept with its place.
    val shift = rememberSaveable { mutableIntStateOf(0) }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val widthPx = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() else Float.MAX_VALUE / 4
        val edgePx = with(density) { Ui.Edge.toPx() }
        val gapPx = with(density) { Ui.Gap.toPx() }
        val stepPx = with(density) { frame.cardWidth.toPx() } + gapPx
        val insetPx = with(density) { frame.inset.toPx() }
        val pictureWidthPx = with(density) { frame.width.toPx() }
        fun contentWidth(count: Int) = 2 * edgePx + count * stepPx - gapPx
        val loops = home && complete && n > 1 && contentWidth(n) > widthPx + 1f
        val count = if (loops) n * ROUNDS else n
        // A card's key: its title's, plus its round in a going-round row (counted from the rounds the
        // row was moved back by, so a card keeps its key when the row moves back).
        fun slot(i: Int): String {
            val k = key(entries[i % n])
            val round = if (loops) i / n + shift.intValue else 0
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
        // the card itself starts at the row's start (its picture [CardFrame.inset] further in)
        val pin = remember(edgePx, insetPx, pictureWidthPx, rtl) { PinToStart(edgePx + insetPx, pictureWidthPx, rtl) }

        // Going round: the row holds its cards in rounds, one after another, so the first card simply
        // comes again after the last. Once the row stands still on a card of a later round, it quietly
        // moves back to the same card of the first round: the same titles all around, and the cards
        // keep their keys (the same cards stay on screen, highlight and all), so nothing changes on
        // screen. The rounds never pile up: ◀ and Back only ever go back to the real first card.
        // The first card reached by going round stays one round in: it comes after the last card, so ◀
        // steps back to that one, and Back glides back from it to the real first card.
        // (The list keeps each card in place by its key; it finds a card that moved up to about 100
        // places, so a row moves back at most [MOVE_BACK_MAX] cards at a time, a few times if needed.)
        fun moveBackRounds(): Boolean {
            val i = focusedAt.intValue
            if (!loops || i < n) return false
            val target = if (i % n == 0) n else i % n
            val rounds = minOf((i - target) / n, MOVE_BACK_MAX / n)
            if (rounds <= 0) return false
            // only while the highlighted card sits at the row's start (as it does when the row is still)
            val at = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i } ?: return false
            if (kotlin.math.abs(at.offset) > 2) return false
            shift.intValue += rounds
            focusedAt.intValue = i - rounds * n
            return true
        }
        if (loops) LaunchedEffect(n) {
            snapshotFlow { !state.isScrollInProgress && !returning.value && focusedAt.intValue >= n }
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
                if (!focused) ringGrow.snapTo(0f) else ringGrow.animateTo(1f, CardGrow)
            }
        }
        // More cards arrived (or the row now goes round) while the highlight was on its last cards: the
        // highlighted card slides to the start, where the ring now is.
        LaunchedEffect(count) {
            if (rowFocused.value && !returning.value) runCatching { state.animateScrollToItem(focusedAt.intValue) }
        }
        // the rest of the category is asked for as the highlight nears the end
        if (!complete) LaunchedEffect(n) {
            snapshotFlow { rowFocused.value && focusedAt.intValue >= n - NEAR_END }.filter { it }.collect { nearEnd.value?.invoke() }
        }
        /** Glides the row back to its first card (over at most [GLIDE_MAX] cards: from further along it jumps first). */
        suspend fun glideToStart() {
            if (state.firstVisibleItemIndex > GLIDE_MAX) runCatching { state.scrollToItem(GLIDE_FROM) }
            val cards = state.firstVisibleItemIndex
            val distance = cards * stepPx + state.firstVisibleItemScrollOffset
            if (distance > 0.5f) runCatching {
                state.animateScrollBy(-distance, tween((260 + cards * 20).coerceAtMost(600), easing = FastOutSlowInEasing))
            }
            runCatching { state.scrollToItem(0) }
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
            if (onScreen) glideToStart() else runCatching { state.scrollToItem(0) }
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
                    snapshotFlow { state.isScrollInProgress }.first { !it }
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
                } finally {
                    returning.value = false
                }
            }
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides pin) {
            LazyRow(
                state = state,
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
                        if (e.nativeKeyEvent.repeatCount > 0 && now - lastStep[0] < HELD_STEP_MS) return@onPreviewKeyEvent true
                        lastStep[0] = now
                        false
                    }
                    .onFocusChanged { rowFocused.value = it.hasFocus }
                    .enterRemembered(memory) { entry?.invoke() ?: slot(0) },
                contentPadding = PaddingValues(horizontal = Ui.Edge, vertical = ROW_PAD),
                horizontalArrangement = Arrangement.spacedBy(Ui.Gap),
            ) {
                items(count, key = { i -> slot(i) }) { i ->
                    val s = slot(i)
                    Box(Modifier.memorized(memory, s).onFocusChanged { if (it.hasFocus) focusedAt.intValue = i }) {
                        // a card's own contents scroll as usual; the row draws the ring
                        CompositionLocalProvider(LocalBringIntoViewSpec provides outerSpec, LocalRowRing provides true) {
                            card(entries[i % n], i, s)
                        }
                    }
                }
            }
        }
    }
}

/** A Back handler that is on while [on] is (read here, so turning it on or off redraws nothing else). */
@Composable
private fun BackWhen(on: State<Boolean>, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = on.value, onBack = onBack)
}
