package com.cinematv.app.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates

// Where the parts that move between pages are on each page (the logo, the big picture, the words), kept up to date by
// the pages and read by PageMove. Until 1.65 in PageMove.kt.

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

    /** Its page is on screen. */
    internal fun onScreen(): Boolean = coords?.isAttached == true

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
