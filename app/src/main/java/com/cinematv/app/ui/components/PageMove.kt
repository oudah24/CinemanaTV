package com.cinematv.app.ui.components

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cinematv.app.CinemaApp
import com.cinematv.app.ui.theme.C
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * Where a title's logo is drawn at the top of a page (Home's top, a title's page), for the logo that glides
 * from one to the other ([PageMove]). Kept up to date by [TitleLogo].
 */
class LogoSpot {
    private var coords: LayoutCoordinates? = null
    internal var url = ""
        private set
    private var rtl = false
    /** The logo's width / height once it's drawn (0: not yet). */
    private var aspect by mutableFloatStateOf(0f)
    /** Goes up when the logo is placed somewhere new (a move waiting for it looks again). */
    private var placings by mutableIntStateOf(0)
    /** The logo is fully drawn (faded in): the carried one can give way to it. */
    internal var ready by mutableStateOf(false)

    /** The logo shown now ([url]: "" while there's none), in a page laid out right to left or not. */
    internal fun follow(url: String, rtl: Boolean) {
        if (url != this.url) { this.url = url; aspect = 0f }
        this.rtl = rtl
    }

    internal fun placed(c: LayoutCoordinates) { if (c !== coords) { coords = c; placings++ } }

    internal fun drawn(width: Float, height: Float) { if (width > 0f && height > 0f) aspect = width / height }

    /** Read by a move waiting for the logo: changes when it's placed or drawn. */
    internal fun version(): Long = placings.toLong() * 31 + aspect.toBits()

    /**
     * Where the logo itself is on the screen: fitted in its box, at the box's bottom corner (as [TitleLogo] draws
     * it); null when it isn't on screen or not drawn yet.
     */
    fun rect(): Rect? {
        val c = coords?.takeIf { it.isAttached } ?: return null
        val a = aspect
        if (a <= 0f || url.isEmpty()) return null
        val tl = c.localToRoot(Offset.Zero)
        val br = c.localToRoot(Offset(c.size.width.toFloat(), c.size.height.toFloat()))
        val bw = br.x - tl.x
        val bh = br.y - tl.y
        if (bw <= 0f || bh <= 0f) return null
        val w = minOf(bw, bh * a)
        val h = w / a
        val left = if (rtl) br.x - w else tl.x
        return Rect(left, br.y - h, left + w, br.y)
    }
}

/**
 * Opening a title's page the way Prime Video does it, one step at a time so that nothing has to move at once:
 *  1. the page you're on dims away under the app's background colour, the title's logo staying on top (and
 *     Home's rows sinking a little);
 *  2. the title's page is built out of sight;
 *  3. the logo glides to its place on it while the page's top, its buttons and its rows rise in one after
 *     another ([Stage]), and its picture (the one Home was showing) comes back last.
 * Back plays it the other way, quicker: the title's page dims, the logo glides back to Home's top while Home
 * shows again. Only fades and moves are animated (cheap on any TV); keys wait while it runs and background work
 * pauses ([Quiet]). A TV short of memory keeps the plain fade.
 */
object PageMove {
    val on: Boolean get() = !CinemaApp.instance.lowMemory

    private const val DIM_MS = 150          // the page you're on dims away
    private const val ARRIVE_MS = 500       // the new page's parts and picture come in
    private const val GLIDE_MS = 280        // the logo glides to its place
    private const val BACK_DIM_MS = 120     // Back: the title's page dims away
    private const val BACK_SHOW_MS = 280    // … and the page you return to shows again
    private const val PAGE_WAIT_MS = 300L   // the longest wait for the next page to be laid out
    private const val LOGO_WAIT_MS = 160L   // … and for its logo to be drawn
    private const val SHOWN_WAIT_MS = 300L  // … and, once landed, for it to have faded in

    /** The logo at the top of Home, and at the top of the title's page on screen. */
    val homeLogo = LogoSpot()
    val pageLogo = LogoSpot()

    /** A move is running: keys wait (MainActivity), background work pauses ([Quiet]). */
    var running by mutableStateOf(false)
        private set
    /** The pages' own fades are left out while a move switches them (MainActivity's NavHost). */
    var switching = false
        private set

    /** Over the page: 0 = see-through, 1 = only the background colour. */
    private val curtain = mutableFloatStateOf(0f)
    /** The new page's parts coming in: 0 = all hidden … 1 = all there (and when no move runs). */
    private val arrival = mutableFloatStateOf(1f)
    private val glide = mutableFloatStateOf(0f)
    private val carriedAlpha = mutableFloatStateOf(1f)
    private var carried by mutableStateOf<Carried?>(null)
    /** Goes up each time a page (Home's, a title's) is placed on the screen: the next page is there. */
    private val placings = mutableIntStateOf(0)
    private var scope: CoroutineScope? = null
    /** The title pages opened with a move (their Back plays it the other way), and those that carried a logo. */
    private val staged = HashSet<String>()
    private val withLogo = HashSet<String>()

    /** The logo on its way: from where it was ([from]) to its place on the next page ([to], once known). */
    private class Carried(val url: String, val from: Rect, val toHome: Boolean, val to: Rect? = null)

    /** The parts of a title's page, in the order they come in (as shares of [ARRIVE_MS]). */
    enum class Stage(internal val start: Float, internal val end: Float) {
        HEADER(0.16f, 0.60f), BUTTONS(0.26f, 0.70f), ROWS(0.36f, 0.80f), PICTURE(0.44f, 1f),
    }

    internal fun progress(stage: Stage): Float {
        val a = arrival.floatValue
        if (a >= 1f) return 1f
        return FastOutSlowInEasing.transform(((a - stage.start) / (stage.end - stage.start)).coerceIn(0f, 1f))
    }

    /** The title page's own logo: hidden while the carried one glides onto it, else it comes in with the page's top. */
    internal fun pageLogoAlpha(): Float = if (carried?.toHome == false) 0f else progress(Stage.HEADER)

    /** Home's logo: hidden while the carried one glides back onto it. */
    internal fun homeLogoAlpha(): Float = if (carried?.toHome == true) 0f else 1f

    /** How far Home has dimmed away (its rows sink by as much). */
    internal fun dimmed(): Float = curtain.floatValue

    /** A page was placed on the screen (MainScreen's and DetailsScreen's own roots). */
    fun placed() { placings.intValue++ }

    /**
     * Opens the title page [id] ([go] navigates to it; the id may carry the page's extras after "?"). [logo]: the
     * logo on screen to carry along (Home's top); it glides only to the same logo on the page.
     */
    fun open(id: String, go: () -> Unit, logo: LogoSpot? = null) {
        val s = scope
        if (!on || s == null) { go(); return }
        if (running) return
        val from = logo?.rect()
        val url = logo?.url.orEmpty()
        val page = id.substringBefore('?')
        running = true
        staged += page
        if (from != null) withLogo += page else withLogo -= page
        // (started at once, even on a page being closed: whatever happens, it ends with finish())
        s.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                carried = from?.let { Carried(url, it, toHome = false) }
                to(curtain, 1f, DIM_MS, FastOutLinearInEasing)
                arrival.floatValue = 0f                 // the new page's parts start hidden
                switchPages(go)
                curtain.floatValue = 0f                 // (all it shows so far is its background colour)
                coroutineScope {
                    launch { to(arrival, 1f, ARRIVE_MS, LinearEasing) }
                    carried?.let { land(it, pageLogo, GLIDE_MS) }
                }
            } finally {
                finish()
            }
        }
    }

    /** Back from the title page [id] ([pop] goes back): the move the other way, when it was opened with one. */
    fun back(id: String, pop: () -> Unit) {
        val s = scope
        if (!on || s == null || id !in staged) { pop(); return }
        if (running) return
        staged -= id
        val from = if (withLogo.remove(id)) pageLogo.rect() else null
        val url = pageLogo.url
        running = true
        // (started at once, even on a page being closed: whatever happens, it ends with finish())
        s.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                carried = from?.let { Carried(url, it, toHome = true) }
                to(curtain, 1f, BACK_DIM_MS, FastOutLinearInEasing)
                switchPages(pop)
                coroutineScope {
                    launch { to(curtain, 0f, BACK_SHOW_MS, LinearOutSlowInEasing) }
                    carried?.let { land(it, homeLogo, BACK_SHOW_MS) }
                }
            } finally {
                finish()
            }
        }
    }

    /** Changes the page behind the curtain, without the pages' own fades, and waits until the next one is placed. */
    private suspend fun switchPages(change: () -> Unit) {
        val before = placings.intValue
        switching = true
        try {
            change()
            withTimeoutOrNull(PAGE_WAIT_MS) { snapshotFlow { placings.intValue }.first { it != before } }
        } finally {
            switching = false
        }
    }

    /** The carried logo glides onto [spot] (the same logo, once drawn there); else it simply fades. */
    private suspend fun land(c: Carried, spot: LogoSpot, ms: Int) {
        val to = withTimeoutOrNull(LOGO_WAIT_MS) {
            snapshotFlow { spot.version() }.first { spot.rect() != null }
            spot.rect()
        }?.takeIf { spot.url == c.url }
        if (to == null) {
            to(carriedAlpha, 0f, 200, LinearEasing)
        } else {
            carried = Carried(c.url, c.from, c.toHome, to)
            to(glide, 1f, ms, FastOutSlowInEasing)
            // (the page's own logo takes over once it's fully there: no dip as one gives way to the other)
            withTimeoutOrNull(SHOWN_WAIT_MS) { snapshotFlow { spot.ready }.first { it } }
        }
        carried = null
    }

    private fun finish() {
        carried = null
        switching = false
        curtain.floatValue = 0f
        arrival.floatValue = 1f
        glide.floatValue = 0f
        carriedAlpha.floatValue = 1f
        running = false
    }

    private suspend fun to(state: MutableFloatState, target: Float, ms: Int, easing: Easing) {
        animate(state.floatValue, target, animationSpec = tween(ms, easing = easing)) { v, _ -> state.floatValue = v }
    }

    /** Drawn above the pages (MainActivity): the curtain and the carried logo, while a move runs. */
    @Composable
    fun Layer() {
        val s = rememberCoroutineScope()
        DisposableEffect(s) {
            scope = s
            onDispose { if (scope === s) scope = null }
        }
        if (!running) return
        // (placed by its own numbers, measured on the screen: never mirrored)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = curtain.floatValue }.background(C.Bg))
                carried?.let { CarriedLogo(it) }
            }
        }
    }

    @Composable
    private fun CarriedLogo(c: Carried) {
        Box(
            Modifier
                .layout { m, _ ->
                    val w = c.from.width.roundToInt().coerceAtLeast(1)
                    val h = c.from.height.roundToInt().coerceAtLeast(1)
                    val p = m.measure(Constraints.fixed(w, h))
                    layout(w, h) { p.place(c.from.left.roundToInt(), c.from.top.roundToInt()) }
                }
                .graphicsLayer {
                    alpha = carriedAlpha.floatValue
                    val to = c.to ?: return@graphicsLayer
                    val g = glide.floatValue
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = (to.left - c.from.left) * g
                    translationY = (to.top - c.from.top) * g
                    val s = 1f + (to.width / c.from.width - 1f) * g
                    scaleX = s
                    scaleY = s
                }
        ) {
            AsyncImage(model = c.url, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * A part of a title's page that comes in after the move to it ([PageMove.Stage]): it fades in, rising [rise].
 * [blend]: fade the part's own drawings one by one (no extra layer: right for text, buttons and rows of cards).
 */
fun Modifier.arrive(stage: PageMove.Stage, rise: Dp = 16.dp, blend: Boolean = true): Modifier = graphicsLayer {
    val p = PageMove.progress(stage)
    alpha = p
    translationY = (1f - p) * rise.toPx()
    if (blend) compositingStrategy = CompositingStrategy.ModulateAlpha
}
