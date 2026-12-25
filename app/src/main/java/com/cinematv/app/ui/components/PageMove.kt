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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cinematv.app.CinemaApp
import com.cinematv.app.ui.theme.C
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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

    /** Its page is on screen (the logo itself may not be drawn yet). */
    internal fun onScreen(): Boolean = coords?.isAttached == true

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
 * How a page shades its big picture into the page, in the picture's own box (0 = its top / its side towards the
 * words, 1 = its bottom / its far side): the side towards the words fades to the background through [mid] (the
 * background's strength half way), and the bottom fades from [fadeFrom] to [fadeTo] (solid below). The picture
 * carried from one page to the other changes from one page's shading to the other's on the way.
 */
class PictureLook(val mid: Float, val fadeFrom: Float, val fadeTo: Float) {
    internal fun towards(other: PictureLook, k: Float) = PictureLook(
        mid + (other.mid - mid) * k, fadeFrom + (other.fadeFrom - fadeFrom) * k, fadeTo + (other.fadeTo - fadeTo) * k,
    )

    companion object {
        /** Home's top: its picture fills 62 % × 72 % of the screen, shaded over its whole height. */
        val HOME = PictureLook(0.6f, 0.45f, 1f)
        /** A title's page: 68 % × 88 %, shaded by the page from 40 % to 80 % of the screen's height. */
        val PAGE = PictureLook(0.5f, 0.40f / 0.88f, 0.80f / 0.88f)
    }
}

/**
 * Where a title's big picture is drawn (Home's top, a title's page), for the picture carried from one to the
 * other ([PageMove]). Kept up to date by [ShowBackdrop] (its place, the title and the picture shown, its slow zoom).
 */
class PictureSpot(internal val look: PictureLook) {
    private var coords: LayoutCoordinates? = null
    /** Its place on the screen, kept while its page is away (it comes back to the same place). */
    private var kept: Rect? = null
    internal var titleId: String? = null
        private set
    internal var url = ""
        private set
    internal var rtl = false
        private set
    /** The picture drawn now, fully (its address; "" while none): the carried one gives way to it. */
    internal var drawn by mutableStateOf("")
        private set
    /** Until when the picture is changing (a fade from another title's or another of its pictures). */
    private var busyUntil = 0L
    /** How much the picture is zoomed in its box now (Home's slow zoom). */
    internal var zoom: () -> Float = { 1f }

    /** The picture of [titleId] shown now ([url]: "" while it isn't known). */
    internal fun follow(titleId: String?, url: String, rtl: Boolean, zoom: () -> Float) {
        if (url != this.url || titleId != this.titleId) drawn = ""
        this.titleId = titleId
        this.url = url
        this.rtl = rtl
        this.zoom = zoom
    }

    internal fun placed(c: LayoutCoordinates) { coords = c; rectNow()?.let { kept = it } }

    /** [url] is drawn; [fading] ms more until it's fully there (a picture loaded from the TV's storage fades in). */
    internal fun drawnNow(url: String, fading: Int) {
        if (url != this.url) return
        busy(fading)
        drawn = url
    }

    /** The page showing the picture is gone: shown again, its picture counts as drawn only once it's drawn again. */
    internal fun gone() { drawn = "" }

    /** The picture is changing for [ms] (a fade between pictures). */
    internal fun busy(ms: Int) {
        busyUntil = maxOf(busyUntil, android.os.SystemClock.uptimeMillis() + ms)
    }

    private fun rectNow(): Rect? {
        val c = coords?.takeIf { it.isAttached } ?: return null
        val tl = c.localToRoot(Offset.Zero)
        if (c.size.width <= 0 || c.size.height <= 0) return null
        return Rect(tl, Size(c.size.width.toFloat(), c.size.height.toFloat()))
    }

    /** Where the picture is on the screen (or [orKept]: where it was, while its page is away). */
    internal fun rect(orKept: Boolean = false): Rect? = rectNow() ?: (if (orKept) kept else null)

    /** How long the picture is still changing (fading in): 0 when it's fully there (ms). */
    internal fun busyFor(): Long = (busyUntil - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L)

    /** On screen, fully drawn and not changing: it can be carried as it is. */
    internal fun settled(): Boolean =
        url.isNotEmpty() && drawn == url && rectNow() != null && android.os.SystemClock.uptimeMillis() >= busyUntil
}

/** Where a page's words start, under its logo (Home's top, a title's page): the words move from one to the other. */
class TextSpot {
    private var coords: LayoutCoordinates? = null
    internal fun placed(c: LayoutCoordinates) { coords = c }
    /** The words' top on the screen (null: not on screen). */
    internal fun top(): Float? = coords?.takeIf { it.isAttached }?.localToRoot(Offset.Zero)?.y
}


/**
 * Opening a title's page the way Prime Video does it, nothing redrawn that is on both pages:
 *  1. everything on the page you're on fades away (Home's rows sinking a little) except what stays: the title's big
 *     picture and its logo;
 *  2. the title's page is built out of sight, with what's already known of the title (a short wait at most), and
 *     takes the picture and the logo exactly as they were (the picture drawn in the page's own picture place,
 *     under its words; the logo over it);
 *  3. the picture glides and resizes to the page's place for it (its slow zoom easing out, its shading changing to
 *     the page's) while the logo glides to its own, the page's words rise in from where Home's words were, then its
 *     buttons and its rows; the picture and the logo are handed over to the page's own once those are drawn
 *     (nothing changes on screen).
 * Back plays it the other way: the page fades away around its picture and logo, which glide back to Home's top
 * (Home's slow zoom carrying on from where it was) while Home's words come down from the page's and its rows rise.
 * With no picture to carry (from Movies, Search, More like this…, or Home's picture still changing), the page you're
 * on fades out entirely, then the new one's parts rise in: one fade through.
 * Only fades and moves are animated (cheap on any TV). Keys wait while it runs (Back is kept: it cancels an opening
 * still under way, or goes back as soon as the page has opened) and background work pauses ([Quiet]). A TV short of
 * memory keeps the pages' plain fades.
 */
object PageMove {
    val on: Boolean get() = !CinemaApp.instance.lowMemory

    private const val OUT_MS = 170          // the page you're on fades away (what's carried stays)
    private const val MOVE_MS = 480         // the carried parts glide to their places; the new page comes in
    private const val BACK_OUT_MS = 140     // Back: the title's page fades away …
    private const val BACK_MOVE_MS = 420    // … and the page you return to shows again, the carried parts gliding
    private const val PAGE_WAIT_MS = 300L   // the longest wait for the next page to be laid out
    private const val READY_WAIT_MS = 350L  // … for a title's page to have its details (from memory: a moment)
    private const val SPOT_WAIT_MS = 160L   // … for its logo to be drawn there
    private const val LIFT_WAIT_MS = 120L   // the longest wait (after the fade) for the carried picture to be ready
    private const val LINGER_MS = 1_500L    // after the move, the longest the carried parts wait for the page's own
    /** A title page's big picture: its share of the screen's width and height (at its top, on the far side). */
    const val PAGE_PICTURE_WIDTH = 0.68f
    const val PAGE_PICTURE_HEIGHT = 0.88f
    private const val LEAVE_MS = 240        // a carried part with nowhere to land fades away

    /** The logo at the top of Home, and at the top of the title's page on screen. */
    val homeLogo = LogoSpot()
    val pageLogo = LogoSpot()
    /** The big picture at the top of Home, and behind the title's page. */
    val homePicture = PictureSpot(PictureLook.HOME)
    val pagePicture = PictureSpot(PictureLook.PAGE)
    /** Where the words start under the logo, at the top of Home and on the title's page. */
    val homeText = TextSpot()
    val pageText = TextSpot()

    /** A move is running: keys wait (MainActivity), background work pauses ([Quiet]). */
    var running by mutableStateOf(false)
        private set
    /**
     * The pages' own fades are left out while a move switches them (MainActivity's NavHost): from the page change
     * until the move ends (NavHost picks its fades a frame or more after the change, so never before then).
     */
    var switching = false
        private set
    /** Goes back a page, as the Back key does (MainActivity): a Back pressed during an opening, once it's open. */
    var backKey: (() -> Unit)? = null

    /** Over the page: 0 = see-through, 1 = only the background colour (a move with no picture carried). */
    private val curtain = mutableFloatStateOf(0f)
    /** The page you're on, fading away around what's carried: 0 = all there … 1 = only what's carried. */
    private val leave = mutableFloatStateOf(0f)
    /** The new page's parts coming in: 0 = all hidden … 1 = all there (and when no move runs). */
    private val arrival = mutableFloatStateOf(1f)
    /** The carried parts on their way: 0 = where they were … 1 = their place on the next page. */
    private val glide = mutableFloatStateOf(0f)
    private val logoAlpha = mutableFloatStateOf(1f)
    private val pictureAlpha = mutableFloatStateOf(1f)
    private var logo by mutableStateOf<CarriedLogo?>(null)
    private var picture by mutableStateOf<CarriedPicture?>(null)
    /** The carried picture's image, kept ready while the move runs ([Layer]); drawn by the pages' [PictureSlot]s. */
    private var painter by mutableStateOf<coil.compose.AsyncImagePainter?>(null)
    /** Where the words of the page being left started (the next page's words rise in from there); null: they don't. */
    private var wordsFrom: Float? = null
    /** Goes up each time a page (Home's, a title's) is placed on the screen: the next page may be there. */
    private val placings = mutableIntStateOf(0)
    /** The pages placed since the page change ([HOME], a title page's id). */
    private val placedPages = HashSet<String>()
    /** Each frame while a move runs: what's carried is drawn again where its place is now ([Layer]). */
    private val frame = mutableLongStateOf(0L)
    /** The title page that has its details to show (its id). */
    private var readyPage by mutableStateOf<String?>(null)
    private var scope: CoroutineScope? = null
    private var fading: Job? = null
    /** After a move: the carried logo and picture giving way to the page's own ([handOver]; keys free meanwhile). */
    private var handing: Job? = null
    /** Where the carried parts land (the page's logo and picture), for [handOver] once the move is over. */
    private var landing: Pair<LogoSpot, PictureSpot>? = null
    /** Goes up with each move (an older move's hand-over, stopped by a new one, leaves the new one's parts alone). */
    private var moveNo = 0
    /** The screen's size, and whether the app is laid out right to left ([Layer]). */
    private var screen = IntSize.Zero
    private var appRtl = false
    private var opening = false
    private var switched = false
    private var cancelled = false
    private var backAfter = false
    /** The title pages opened with a move (their Back plays it the other way), and what each carried. */
    private val staged = HashSet<String>()
    private val withLogo = HashSet<String>()
    private val withPicture = HashSet<String>()

    /**
     * The logo on its way: from where it was ([from]) to its place on the next page ([to], once known): where the
     * logo it lands on ([toSpot]) is now, as it goes (so it lands exactly on it, whatever moved meanwhile).
     */
    private class CarriedLogo(
        val url: String, val from: Rect, val toHome: Boolean, val to: Rect? = null, val leaving: Boolean = false,
        val toSpot: LogoSpot? = null,
    ) {
        fun target(): Rect? = to?.let { t -> toSpot?.takeIf { it.url == url }?.rect() ?: t }
    }

    /**
     * The picture on its way to [toward], as [CarriedLogo] (landing where that picture is now, as it goes), from one
     * page's zoom and shading to the other's ([toZoom]: the zoom of the picture it lands on, read as it goes: Home's
     * slow zoom carries on meanwhile). Fading away instead ([leaving]): where it was headed when it stopped.
     */
    private class CarriedPicture(
        val url: String, val titleId: String?, val from: Rect, val fromZoom: Float, val fromLook: PictureLook,
        val rtl: Boolean, val toward: PictureSpot,
        val to: Rect? = null, val toZoom: () -> Float = { fromZoom }, val toLook: PictureLook = fromLook, val leaving: Boolean = false,
    ) {
        private fun target(): Rect? = to?.let { t -> if (leaving) t else toward.rect()?.takeIf { toward.titleId == titleId } ?: t }
        fun at(k: Float): Rect = target()?.let { lerp(from, it, k) } ?: from
        fun landing(to: Rect?, toZoom: () -> Float, toLook: PictureLook) = CarriedPicture(
            url, titleId, from, fromZoom, fromLook, rtl, toward, to, if (to != null) toZoom else ({ fromZoom }),
            if (to != null) toLook else fromLook, leaving = to == null,
        )
        fun gone() = CarriedPicture(url, titleId, from, fromZoom, fromLook, rtl, toward, to, toZoom, toLook, leaving = true)
    }

    /** The parts of a page, in the order they come in (as shares of the move). */
    enum class Stage(internal val start: Float, internal val end: Float) {
        HEADER(0.04f, 0.60f), BUTTONS(0.14f, 0.70f), ROWS(0.24f, 0.82f), PICTURE(0.30f, 1f),
    }

    internal fun progress(stage: Stage): Float {
        val a = arrival.floatValue
        if (a >= 1f) return 1f
        return FastOutSlowInEasing.transform(((a - stage.start) / (stage.end - stage.start)).coerceIn(0f, 1f))
    }

    /** How much of a part of the page shows ([stage]): coming in with a move, fading away with the page left. */
    fun shown(stage: Stage): Float = progress(stage) * (1f - leave.floatValue)

    /** How far the page you're on has faded away (its parts sink by as much). */
    internal fun leaving(): Float = leave.floatValue

    /**
     * The title page's own logo (or name): hidden while the carried one glides onto it, else it comes in with the
     * page's top; leaving the page, it stays when it's carried from it, else it fades with the page.
     */
    internal fun pageLogoAlpha(): Float = ownLogoAlpha(toPage = true)

    /** Home's logo (or name), the same way: hidden while the carried one glides back onto it. */
    internal fun homeLogoAlpha(): Float = ownLogoAlpha(toPage = false)

    private fun ownLogoAlpha(toPage: Boolean): Float {
        val l = logo
        if (l != null && l.toHome != toPage && !l.leaving) return 0f
        val carriedFromHere = l != null && l.toHome == toPage
        return progress(Stage.HEADER) * (if (carriedFromHere) 1f else 1f - leave.floatValue)
    }

    /** The carried picture is on its way to [spot] (its page draws it, in [PictureSlot]). */
    private fun carriedTo(spot: PictureSpot): Boolean = picture?.let { it.toward === spot && !it.leaving } == true

    /** A picture is carried to [spot] (its page shouldn't fade in from its placeholders over it). */
    internal fun carrying(spot: PictureSpot): Boolean = carriedTo(spot)

    /**
     * The carried picture lands on [spot]'s picture [url]: the page shows its own at once, with no fade of its own
     * (it's hidden until the carried one gives way to it, exactly over it: the hand-over is never seen).
     */
    internal fun landsOn(spot: PictureSpot, url: String): Boolean = picture?.let { it.toward === spot && !it.leaving && it.url == url } == true

    /**
     * A page's own big picture ([spot]): hidden while the carried one glides onto it; a title's page with none
     * carried to it shows its own last, as the move ends.
     */
    internal fun pictureAlpha(spot: PictureSpot): Float = when {
        carriedTo(spot) -> 0f
        spot === pagePicture && picture == null -> progress(Stage.PICTURE)
        else -> 1f
    }

    /** A page's own shading over its big picture ([spot]): the carried picture brings its own until it lands. */
    internal fun shadingAlpha(spot: PictureSpot): Float = if (carriedTo(spot)) 0f else 1f

    /** How far a page's words ([spot]) start below where they belong (above: negative); null: they simply rise. */
    internal fun wordsShift(spot: TextSpot): Float? {
        val from = wordsFrom ?: return null
        val mine = spot.top() ?: return null
        return from - mine
    }

    /** Home's name for [placed]. */
    const val HOME = "home"

    /**
     * A page was placed on the screen ([page]: MainScreen's root, [HOME]; DetailsScreen's, its title's id; a group's
     * page or a person's, "group/…" / "person/…": the pages a title's page opens from).
     */
    fun placed(page: String) {
        placedPages += page
        placings.intValue++
    }

    /** The title page [id] shows its details (a move waiting to show it can go on). */
    fun ready(id: String) { if (readyPage != id) readyPage = id }

    /**
     * Back was pressed while a move runs (keys wait meanwhile): an opening not yet showing its page stops and goes
     * back to where it was; one already showing it goes back as soon as it's done. (Back during Back: ignored.)
     */
    fun backPressed() {
        if (!running || !opening) return
        if (!switched) { cancelled = true; fading?.cancel() } else backAfter = true
    }

    /**
     * Opens the title page [id] ([go] navigates to it; the id may carry the page's extras after "?"). [logo],
     * [picture], [words]: the title's logo, big picture and words on the page you're on (Home's top) to carry
     * along; each goes to the same on the new page (the picture only when it's this title's, and settled).
     */
    fun open(id: String, go: () -> Unit, logo: LogoSpot? = null, picture: PictureSpot? = null, words: TextSpot? = null) {
        val s = scope
        if (!on || s == null) { go(); return }
        if (running) return
        stopHandOver()
        val page = id.substringBefore('?')
        val logoFrom = logo?.rect()
        val logoUrl = logo?.url.orEmpty()
        val pic = picture?.takeIf { it.titleId == page && it.settled() }?.let { p ->
            p.rect()?.let { CarriedPicture(p.url, p.titleId, it, p.zoom(), p.look, p.rtl, toward = pagePicture) }
        }
        running = true
        opening = true
        switched = false
        cancelled = false
        backAfter = false
        wordsFrom = if (logoFrom != null || pic != null) words?.top() else null
        // (started at once, even on a page being closed: whatever happens, it ends with finish())
        s.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                this@PageMove.logo = logoFrom?.let { CarriedLogo(logoUrl, it, toHome = false) }
                this@PageMove.picture = pic
                val carrying = fadeAway(pic != null, OUT_MS)
                if (cancelled) {
                    // Back during the fade: the page you're on shows again (nothing was opened)
                    coroutineScope {
                        launch { to(leave, 0f, OUT_MS, LinearOutSlowInEasing) }
                        launch { to(curtain, 0f, OUT_MS, LinearOutSlowInEasing) }
                    }
                    return@launch
                }
                staged += page
                if (logoFrom != null) withLogo += page else withLogo -= page
                if (carrying) withPicture += page else withPicture -= page
                arrival.floatValue = 0f                 // the new page's parts start hidden
                readyPage = null
                switched = true                         // (from here, Back waits for the page to be open)
                switchPages(go, to = page)
                leave.floatValue = 0f                   // (the page left is gone)
                curtain.floatValue = 0f                 // (the new page shows nothing yet but what's carried)
                // what the page already knows of the title, before anything of it shows
                withTimeoutOrNull(READY_WAIT_MS) { snapshotFlow { readyPage }.first { it == page } }
                // (the page still showing its placeholders: its picture's place is known all the same)
                aim(pageLogo, pagePicture, PictureLook.PAGE, expected = if (readyPage != page) pagePictureRect() else null)
                coroutineScope {
                    launch { to(arrival, 1f, MOVE_MS, LinearEasing) }
                    launch { to(glide, 1f, MOVE_MS, FastOutSlowInEasing) }
                    leaveIfLost(this)
                }
                landing = pageLogo to pagePicture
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
        stopHandOver()
        staged -= id
        val logoFrom = if (withLogo.remove(id)) pageLogo.rect() else null
        val logoUrl = pageLogo.url
        val pic = if (!withPicture.remove(id)) null else pagePicture.takeIf { it.settled() }?.let { p ->
            p.rect()?.let { CarriedPicture(p.url, p.titleId, it, p.zoom(), p.look, p.rtl, toward = homePicture) }
        }
        running = true
        opening = false
        wordsFrom = if (logoFrom != null || pic != null) pageText.top() else null
        // (started at once, even on a page being closed: whatever happens, it ends with finish())
        s.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                logo = logoFrom?.let { CarriedLogo(logoUrl, it, toHome = true) }
                picture = pic
                val carrying = fadeAway(pic != null, BACK_OUT_MS)
                arrival.floatValue = 0f
                switchPages(pop, from = id)
                leave.floatValue = 0f
                aim(homeLogo, homePicture, PictureLook.HOME)
                coroutineScope {
                    // (with nothing carried, the page you return to shows from under the background colour)
                    if (!carrying) launch { to(curtain, 0f, BACK_MOVE_MS, LinearOutSlowInEasing) }
                    launch { to(arrival, 1f, BACK_MOVE_MS, LinearEasing) }
                    launch { to(glide, 1f, BACK_MOVE_MS, FastOutSlowInEasing) }
                    leaveIfLost(this)
                }
                landing = homeLogo to homePicture
            } finally {
                finish()
            }
        }
    }

    /**
     * The page you're on fades away ([ms]): around the carried picture when there is one ([carry]; its image is got
     * ready meanwhile), else entirely, under the background colour. True: the picture goes on carried (its image is
     * ready); false: it faded with the page (no image ready in time, or none to carry).
     */
    private suspend fun fadeAway(carry: Boolean, ms: Int): Boolean = coroutineScope {
        fading = launch {
            coroutineScope {
                launch { to(leave, 1f, ms, FastOutLinearInEasing) }
                if (!carry) launch { to(curtain, 1f, ms, FastOutLinearInEasing) }
            }
        }
        fading?.join()
        if (!carry || cancelled) return@coroutineScope carry
        val ready = withTimeoutOrNull(LIFT_WAIT_MS) {
            snapshotFlow { painter?.state }.first { it is coil.compose.AsyncImagePainter.State.Success }
        } != null
        if (!ready) {
            // the picture's image isn't ready to be carried: it fades with the rest after all
            picture = null
            to(curtain, 1f, ms, FastOutLinearInEasing)
        }
        ready
    }

    /**
     * Changes the page behind the curtain, without the pages' own fades (until the move ends: [finish]), and waits
     * until the next one is placed: the title page [to] (opening it), or any page but the one left, [from] (going
     * back). The page being left is placed again too as the pages change: that's not the next one.
     */
    private suspend fun switchPages(change: () -> Unit, to: String? = null, from: String? = null) {
        placedPages.clear()
        switching = true
        change()
        withTimeoutOrNull(PAGE_WAIT_MS) {
            snapshotFlow { placings.intValue }.first { placedPages.any { p -> p != from && (to == null || p == to) } }
        }
    }

    /**
     * Where the carried logo and picture go on the next page ([logoSpot], [pictureSpot]): the same logo there, the
     * same title's picture; what has no place there fades away where it is.
     */
    private suspend fun aim(logoSpot: LogoSpot, pictureSpot: PictureSpot, look: PictureLook, expected: Rect? = null) {
        logo?.let { l ->
            val to = withTimeoutOrNull(SPOT_WAIT_MS) {
                snapshotFlow { logoSpot.version() }.first { logoSpot.rect() != null }
                logoSpot.rect()
            }?.takeIf { logoSpot.url == l.url }
            logo = if (to != null) CarriedLogo(l.url, l.from, l.toHome, to, toSpot = logoSpot)
                else CarriedLogo(l.url, l.from, l.toHome, leaving = true)
        }
        picture?.let { p ->
            // (Home's picture keeps its place while Home is away: it's there at once)
            val to = pictureSpot.rect(orKept = true)?.takeIf { pictureSpot.titleId == p.titleId } ?: expected
            picture = p.landing(to, pictureSpot.zoom, look)
        }
    }

    /** The carried parts with nowhere to land fade away during the move. */
    private fun leaveIfLost(s: CoroutineScope) {
        if (logo?.leaving == true) s.launch { to(logoAlpha, 0f, LEAVE_MS, LinearEasing) }
        if (picture?.leaving == true) s.launch { to(pictureAlpha, 0f, LEAVE_MS, LinearEasing) }
    }

    /**
     * Once the move is over (keys free), the carried logo and picture stay where they landed until the page's own
     * are fully there (drawn, not fading in), then give way to them at once: the same logo, the same picture in the
     * same place, nothing changes on screen. A different picture (or none in time) is faded into instead.
     */
    private suspend fun handOver(logoSpot: LogoSpot, pictureSpot: PictureSpot) = coroutineScope {
        launch {
            if (logo?.leaving == false) withTimeoutOrNull(LINGER_MS) { snapshotFlow { logoSpot.ready }.first { it } }
            logo = null
        }
        launch {
            val p = picture ?: return@launch
            if (!p.leaving) {
                val shown = withTimeoutOrNull(LINGER_MS) {
                    val url = snapshotFlow { pictureSpot.drawn }.first { it.isNotEmpty() }
                    delay(pictureSpot.busyFor())
                    url
                }
                if (shown != p.url) {
                    picture = p.gone()
                    to(pictureAlpha, 0f, LEAVE_MS, LinearEasing)
                }
            }
            picture = null
        }
    }

    /** An older move's hand-over still under way: what it carried goes (a new move starts). */
    private fun stopHandOver() {
        handing?.cancel()
        handing = null
        moveNo++
        release()
    }

    /** What a move carried is gone (the pages' own show). */
    /**
     * A new window ([UiSession]): no move under way, nothing carried. A window closed by Android in the middle of a move
     * (its scope gone with it, so the move's end never came) left `running` on, which keeps the app's background work
     * waiting ([Quiet]), and its carried picture drawn over the next window's first page.
     */
    internal fun reset() {
        fading?.cancel(); handing?.cancel()
        fading = null; handing = null; landing = null
        running = false; switching = false; opening = false; backAfter = false; wordsFrom = null
        curtain.floatValue = 0f; leave.floatValue = 0f; arrival.floatValue = 1f
        release()
    }

    private fun release() {
        logo = null
        picture = null
        glide.floatValue = 0f
        logoAlpha.floatValue = 1f
        pictureAlpha.floatValue = 1f
    }

    /** Where a title page's big picture is ([PAGE_PICTURE_WIDTH] × [PAGE_PICTURE_HEIGHT], top, far side); null: not known. */
    private fun pagePictureRect(): Rect? {
        val w = screen.width.toFloat()
        val h = screen.height.toFloat()
        if (w <= 0f || h <= 0f) return null
        val pw = w * PAGE_PICTURE_WIDTH
        return if (appRtl) Rect(0f, 0f, pw, h * PAGE_PICTURE_HEIGHT) else Rect(w - pw, 0f, w, h * PAGE_PICTURE_HEIGHT)
    }

    private fun finish() {
        wordsFrom = null
        switching = false
        fading = null
        curtain.floatValue = 0f
        leave.floatValue = 0f
        arrival.floatValue = 1f
        running = false
        opening = false
        // what was carried gives way to the page's own once they're there (keys free meanwhile)
        val spots = landing
        landing = null
        val no = moveNo
        val s = scope
        handing = if (spots != null && s != null && (logo != null || picture != null)) {
            s.launch { try { handOver(spots.first, spots.second) } finally { if (moveNo == no) release() } }
        } else null
        if (handing == null) release()
        // a Back pressed while the page was opening: back now that it's open
        if (backAfter && switched && !cancelled) {
            val goBack = backKey
            scope?.launch { withFrameNanos { }; goBack?.invoke() }
        }
        backAfter = false
    }

    private suspend fun to(state: MutableFloatState, target: Float, ms: Int, easing: Easing) {
        animate(state.floatValue, target, animationSpec = tween(ms, easing = easing)) { v, _ -> state.floatValue = v }
    }

    /**
     * Drawn above the pages (MainActivity) while a move runs, and after it while the carried parts wait to give way
     * to the page's own ([handOver]): the curtain and the carried logo; and the carried picture's image kept ready
     * for the pages to draw ([PictureSlot]).
     */
    @Composable
    fun Layer() {
        val s = rememberCoroutineScope()
        DisposableEffect(s) {
            scope = s
            onDispose { if (scope === s) scope = null }
        }
        // (the screen's own direction: the layer itself is laid out left to right)
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        SideEffect { appRtl = rtl }
        if (!running && logo == null && picture == null) return
        // (what's carried is drawn again on each frame: where it lands is read as it goes)
        LaunchedEffect(Unit) { while (true) withFrameNanos { frame.longValue = it } }
        picture?.let { p ->
            val ctx = LocalContext.current
            // (at the size it's shown now, as the page showing it has it in memory: found there at once)
            val request = remember(p.url) {
                coil.request.ImageRequest.Builder(ctx).data(p.url)
                    .size(p.from.width.roundToInt().coerceAtLeast(1), p.from.height.roundToInt().coerceAtLeast(1))
                    .precision(coil.size.Precision.INEXACT).crossfade(false).build()
            }
            val image = coil.compose.rememberAsyncImagePainter(request, CinemaApp.instance.bigPictures, contentScale = ContentScale.Crop)
            DisposableEffect(image) {
                painter = image
                onDispose { if (painter === image) painter = null }
            }
        }
        // (placed by its own numbers, measured on the screen: never mirrored)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.fillMaxSize().onSizeChanged { screen = it }) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = curtain.floatValue }.roomBackground())
                logo?.let { CarriedLogoView(it) }
            }
        }
    }

    @Composable
    private fun CarriedLogoView(c: CarriedLogo) {
        Box(
            Modifier
                .layout { m, _ ->
                    val w = c.from.width.roundToInt().coerceAtLeast(1)
                    val h = c.from.height.roundToInt().coerceAtLeast(1)
                    val p = m.measure(Constraints.fixed(w, h))
                    layout(w, h) { p.place(c.from.left.roundToInt(), c.from.top.roundToInt()) }
                }
                .graphicsLayer {
                    frame.longValue
                    // (after the move, waiting for the page's own logo: gone with the page, should it be left first,
                    // never over the next one; drawn above every page, unlike the carried picture)
                    val left = !running && c.toSpot != null && !c.toSpot.onScreen()
                    alpha = if (left) 0f else logoAlpha.floatValue
                    val to = c.target() ?: return@graphicsLayer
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

    /**
     * Where a page draws the picture carried to it ([spot]: its own picture's), just above its own picture and under
     * its words: the picture's box glides and resizes from where it was (filling it as the pages do, so it shows more
     * or less of the picture on the way, never stretched), its zoom easing from one page's to the other's and its
     * shading changing from one page's to the other's. Nothing while no picture is carried here.
     */
    @Composable
    fun PictureSlot(spot: PictureSpot) {
        val c = picture?.takeIf { it.toward === spot } ?: return
        val image = painter ?: return
        val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
        Box(
            Modifier.fillMaxSize().onPlaced { place[0] = it }.drawBehind {
                val origin = place[0]?.takeIf { it.isAttached }?.localToRoot(Offset.Zero) ?: return@drawBehind
                frame.longValue
                val g = glide.floatValue
                // (on whole pixels: the picture and its shading share the very same edges, so no thin line of the
                // picture ever shows past the shading at an edge on the way)
                val at = c.at(g).translate(-origin.x, -origin.y)
                val r = Rect(
                    at.left.roundToInt().toFloat(), at.top.roundToInt().toFloat(),
                    at.right.roundToInt().toFloat(), at.bottom.roundToInt().toFloat(),
                )
                val a = pictureAlpha.floatValue
                if (r.width < 1f || r.height < 1f || a <= 0f) return@drawBehind
                val inner = image.intrinsicSize
                val look = c.fromLook.towards(c.toLook, g)
                val room = RoomLight.color
                val mid = room.copy(alpha = look.mid)
                val side = if (c.rtl) listOf(Color.Transparent, mid, room) else listOf(room, mid, Color.Transparent)
                // (the shading is drawn a little past the picture's place, inside the same clip: its own soft edges
                // never fall inside)
                val over = r.inflate(2f)
                clipRect(r.left, r.top, r.right, r.bottom) {
                    if (inner.isSpecified && inner.width > 0f && inner.height > 0f) {
                        // as the pages fill their picture's place (cropped, centred), zoomed as they zoom it
                        val zoom = c.fromZoom + (c.toZoom() - c.fromZoom) * g
                        val k = maxOf(r.width / inner.width, r.height / inner.height) * zoom
                        val w = inner.width * k
                        val h = inner.height * k
                        translate(r.left + (r.width - w) / 2f, r.top + (r.height - h) / 2f) {
                            with(image) { draw(Size(w, h), alpha = a) }
                        }
                    }
                    drawRect(Brush.horizontalGradient(side, startX = r.left, endX = r.right), over.topLeft, over.size, alpha = a)
                    drawRect(
                        Brush.verticalGradient(
                            look.fadeFrom to Color.Transparent, look.fadeTo to room, startY = r.top, endY = r.bottom,
                        ),
                        over.topLeft, over.size, alpha = a,
                    )
                }
            }
        )
    }
}

/**
 * A part of a page that comes in with a move ([PageMove.Stage]): it fades in, rising [rise]; and fades away sinking
 * a little when its page is left for a title's (or Home). [words]: the page's words, which rise in from where the
 * words of the page left were. [blend]: fade the part's own drawings one by one (no extra layer: right for text,
 * buttons and rows of cards).
 */
fun Modifier.arrive(stage: PageMove.Stage, rise: Dp = 16.dp, blend: Boolean = true, words: TextSpot? = null): Modifier =
    (if (words == null) this else this.onPlaced { words.placed(it) })
        .graphicsLayer {
            val p = PageMove.progress(stage)
            val gone = PageMove.leaving()
            alpha = p * (1f - gone)
            val from = words?.let { PageMove.wordsShift(it) } ?: rise.toPx()
            translationY = (1f - p) * from + gone * rise.toPx() * 0.5f
            if (blend) compositingStrategy = CompositingStrategy.ModulateAlpha
        }
