package com.cinematv.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import com.cinematv.app.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One white highlight shared by a group of items (the side menu's entries, Settings' pages, Search's tabs and
 * keys), as on Netflix: it slides from the item you leave to the one you move to, taking that item's size on the
 * way, instead of one item fading out while the next fades in. The items' words and icons turn dark exactly where
 * it lies under them ([glideItem]), so they read well all the way. The group draws it behind its items
 * ([glideGroup]); it fades in where the highlight enters the group and fades out where it leaves.
 */
@Stable
class GlideHighlight internal constructor(
    private val scope: CoroutineScope,
    private val corner: Dp,
    private val spec: AnimationSpec<Float>,
) {
    private var group: LayoutCoordinates? = null
    private val places = HashMap<Any, LayoutCoordinates>()
    /** The item the highlight is on, or on its way to. */
    private var target by mutableStateOf<Any?>(null)
    /** The item highlighted right now (null: none in this group). */
    private var focused: Any? = null
    /** Where the highlight set off from (null: it simply appeared on [target]). */
    private var from: Rect? = null
    /** Where it was drawn last (it fades out there when its item is gone). */
    private var last: Rect? = null
    /** It has just set off again: drawn from where it set off until its slide has started. */
    private var restarting = false
    private val travel = Animatable(1f)
    private val shown = Animatable(0f)
    private var travelling: Job? = null
    private var fading: Job? = null
    private val path = Path()

    /** How much the group itself shows (the side menu while it opens); the highlight shows that much at most. */
    var groupAlpha: () -> Float = { 1f }
    /**
     * Read whenever the highlight is drawn: what moves the items under a group that stays put (a list scrolling
     * inside it: its scroll position), so the highlight is drawn again as they move.
     */
    var follow: () -> Unit = {}

    internal fun placeGroup(c: LayoutCoordinates) { group = c }
    internal fun place(key: Any, c: LayoutCoordinates) { places[key] = c }

    /** Where item [key] is, in the group's own coordinates (null: not on screen). */
    internal fun rectOf(key: Any?): Rect? {
        val g = group?.takeIf { it.isAttached } ?: return null
        val c = (if (key == null) null else places[key])?.takeIf { it.isAttached } ?: return null
        return runCatching { g.localBoundingBoxOf(c, clipBounds = false) }.getOrNull()
    }

    /** Where a part of an item is ([c]: its own place), in the group's own coordinates (null: not on screen). */
    internal fun rectOfPart(c: LayoutCoordinates?): Rect? {
        val g = group?.takeIf { it.isAttached } ?: return null
        val part = c?.takeIf { it.isAttached } ?: return null
        return runCatching { g.localBoundingBoxOf(part, clipBounds = false) }.getOrNull()
    }

    /** Where the highlight is now, in the group's coordinates (read while drawing: it follows the slide). */
    internal fun now(): Rect? {
        follow()
        val to = rectOf(target) ?: return last
        val start = from
        val t = if (restarting) 0f else travel.value
        val r = if (start == null || t >= 1f) to else lerp(start, to, t)
        last = r
        return r
    }

    /** How much the highlight shows now (none once its item has gone from the screen while highlighted). */
    internal fun alpha(): Float {
        // (read whether or not the item is placed yet: a drawing that found it not placed wasn't told when the highlight
        // came, and stayed without it)
        val a = shown.value * groupAlpha()
        return if (rectOf(target) == null) 0f else a
    }

    /**
     * How near the highlight is to the line along the bottom of item [key] (its height [itemHeight]): 1 where the
     * highlight covers it or touches it, down to 0 [within] px away (times how much the highlight shows). Null: the
     * item isn't placed in the group.
     */
    internal fun nearLine(key: Any, itemHeight: Float, within: Float): Float? {
        val item = rectOf(key) ?: return null
        val pill = now() ?: return 0f
        val y = item.top + itemHeight
        val gap = maxOf(pill.top - y, y - pill.bottom, 0f)
        return (1f - gap / within).coerceIn(0f, 1f) * alpha()
    }

    internal fun shape(r: Rect, cornerPx: Float): Path {
        path.reset()
        path.addRoundRect(RoundRect(r, CornerRadius(cornerPx, cornerPx)))
        return path
    }

    internal fun cornerPx(density: Float): Float = corner.value * density

    /** Holding ▲ / ▼ in the group (while one of its items is highlighted: a text that scrolls keeps its own pace). */
    private val pace = HeldPace()
    internal fun drops(e: androidx.compose.ui.input.key.KeyEvent): Boolean = focused != null && pace.drops(e, VERTICAL_ARROWS)

    internal fun focus(key: Any) {
        focused = key
        // from where it is now (even half way to another item); straight there when it wasn't showing
        val start = if (shown.value > 0.02f && target != null) now() else null
        // … and as fast as it was going (an arrow held: it stopped and set off again at every line)
        val was = from; val to = rectOf(target)
        val speed = if (start == null || restarting || was == null || to == null) Offset.Zero else (to.center - was.center) * travel.velocity
        val ahead = rectOf(key)
        val velocity = if (start == null || ahead == null) 0f else carriedSpeed(speed, ahead.center - start.center)
        from = start
        restarting = start != null
        target = key
        travelling?.cancel()
        travelling = scope.launch {
            if (start == null) travel.snapTo(1f)
            else {
                travel.snapTo(0f)
                restarting = false
                travel.animateTo(1f, spec, initialVelocity = velocity)
            }
        }
        fading?.cancel()
        fading = scope.launch { shown.animateTo(1f, tween(Motion.HIGHLIGHT_MS)) }
    }

    internal fun blur(key: Any) {
        if (focused != key) return
        focused = null
        fading?.cancel()
        fading = scope.launch {
            // the next item of the group usually takes the highlight in the same moment: fade only if none does
            withFrameNanos { }
            if (focused == null) shown.animateTo(0f, tween(Motion.OUT_MS))
        }
    }
}

/**
 * How fast a slide covering [way] sets off when what slides is moving at [speed] (px a second) already: in shares of the
 * way a second; none when it was going the other way.
 */
internal fun carriedSpeed(speed: Offset, way: Offset): Float {
    val far = way.getDistanceSquared()
    return if (far < 1f) 0f else ((speed.x * way.x + speed.y * way.y) / far).coerceAtLeast(0f)
}

/**
 * The highlight a list shares among its lines ([OptionRow]: the side panels, the pop-ups, Settings' pages): null,
 * each line has its own.
 */
val LocalGlide = staticCompositionLocalOf<GlideHighlight?> { null }

/** A [GlideHighlight] with corners of [corner], sliding with [spec]. */
@Composable
fun rememberGlideHighlight(corner: Dp, spec: AnimationSpec<Float> = Motion.Slide): GlideHighlight {
    val scope = rememberCoroutineScope()
    return remember(scope, corner, spec) { GlideHighlight(scope, corner, spec) }
}

/** The group of items sharing [h]: the highlight is drawn behind them, in [color]; holding ▲ / ▼ goes at the lists' pace ([HeldPace]). */
fun Modifier.glideGroup(h: GlideHighlight, color: Color = Color.White): Modifier = this
    .onPreviewKeyEvent { h.drops(it) }
    .onPlaced { h.placeGroup(it) }
    .drawBehind {
        val a = h.alpha()
        if (a < 0.01f) return@drawBehind
        val r = h.now() ?: return@drawBehind
        val c = h.cornerPx(density)
        drawRoundRect(color.copy(alpha = color.alpha * a), r.topLeft, r.size, CornerRadius(c, c))
    }

/**
 * One item of the group sharing [h], under [key] (put it just before the item's own clickable): the highlight
 * takes its size and place when it's highlighted. What it draws stays as it is: its parts that should turn dark
 * under the highlight say so ([glideInk]); [glideItem] darkens all of it.
 */
fun Modifier.glideSpot(h: GlideHighlight, key: Any): Modifier = this
    .onPlaced { h.place(key, it) }
    .onFocusChanged { if (it.isFocused) h.focus(key) else h.blur(key) }

/**
 * A part of an item of the group sharing [h] (its words, its icons): what it draws turns [dark] where the
 * highlight lies under it; the item's other parts keep their own colours (a switch: on stays the accent colour).
 * Drawn on a layer of its own only while the highlight is over it.
 */
fun Modifier.glideInk(h: GlideHighlight, dark: Color = Color.Black): Modifier = composed {
    val place = androidx.compose.runtime.remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun under(size: androidx.compose.ui.geometry.Size): Rect? {
        if (h.alpha() < 0.01f) return null
        val r = h.now() ?: return null
        val mine = h.rectOfPart(place[0]) ?: return null
        val local = r.translate(-mine.left, -mine.top)
        return local.takeIf { it.overlaps(Rect(Offset.Zero, size)) }
    }
    this.onPlaced { place[0] = it }
        // Always its own layer: the dark colour must land only on the words and icons. (Switching the layer on only
        // while the highlight was over it could miss the switch, and then the dark colour filled the whole row.)
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val local = under(size) ?: return@drawWithContent
            clipPath(h.shape(local, h.cornerPx(density))) {
                drawRect(dark.copy(alpha = h.alpha()), blendMode = BlendMode.SrcAtop)
            }
        }
}

/**
 * One item of the group sharing [h], under [key] (put it just before the item's own clickable): the highlight
 * takes its size and place when it's highlighted, and whatever the item draws turns [dark] where the highlight
 * lies under it. The item draws no highlight of its own.
 */
fun Modifier.glideItem(h: GlideHighlight, key: Any, dark: Color = Color.Black): Modifier = this
    .onPlaced { h.place(key, it) }
    .onFocusChanged { if (it.isFocused) h.focus(key) else h.blur(key) }
    // (drawn on its own layer, so the dark colour lands only on the words and icons)
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val a = h.alpha()
        if (a < 0.01f) return@drawWithContent
        val r = h.now() ?: return@drawWithContent
        val mine = h.rectOf(key) ?: return@drawWithContent
        val local = r.translate(-mine.left, -mine.top)
        if (!local.overlaps(Rect(Offset.Zero, size))) return@drawWithContent
        clipPath(h.shape(local, h.cornerPx(density))) {
            drawRect(dark.copy(alpha = a), blendMode = BlendMode.SrcAtop)
        }
    }
