package com.cinematv.app.ui.components

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.theme.C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The room's light. As in a cinema, the room takes the colour of what's on the screen: Home's top and a title's
 * page are lit by the title on show (a deep shade of its poster's own colour: always dark, the hue its own, see
 * [ArtTone.room]), and the light changes slowly as the title does. Other pages keep the plain dark ([C.Bg]), and so
 * does a title whose poster has no colour of its own (a grey light only greyed the room: the owner's TV, 23 Dec).
 *
 * One colour for the whole page, read where it's drawn (a change only redraws): everything that fades into the
 * page (a picture's shading, a picture carried between pages) fades into this same colour, so nothing shows a
 * seam. Opening a title's page keeps the colour (it's the same title): the room doesn't flicker between pages.
 */
object RoomLight {
    private val light = Animatable(C.Bg)

    /** The page's colour now. */
    val color: Color get() = light.value

    /** The room, lit by [tone] (a title's colour, see [ArtTone]); null: the plain dark. */
    suspend fun light(tone: Color?) {
        light.animateTo(lit(tone), tween(LIGHT_MS, easing = FastOutSlowInEasing))
    }

    /** The plain dark at once (the screens' pictures start from it). */
    suspend fun reset() = light.snapTo(C.Bg)

    /** The colour the room takes for [tone]: the title's hue, deep (see [ArtTone.room]); none: the plain dark. */
    fun lit(tone: Color?): Color {
        val argb = tone?.toArgb() ?: return C.Bg
        return if (ArtTone.casts(argb)) Color(ArtTone.room(argb)) else C.Bg
    }

    /** A new title's light takes this long to fill the room (ms): slower than a card's highlight, like light. */
    const val LIGHT_MS = 700

    /**
     * A panel in the room's colour (the "tinted" panels, [com.cinematv.app.ui.theme.PanelLook]): the room's hue, a
     * step lighter (Oklab lightness 0.23, the room's is 0.17) so it stands clear of the darkened page; in the plain
     * dark, a neutral dark grey.
     */
    fun panel(): Color {
        val lab = ArtTone.oklab(color.toArgb())
        val k = PANEL_LIGHTNESS / lab[0].coerceAtLeast(0.01)
        return Color(ArtTone.srgb(PANEL_LIGHTNESS, lab[1] * minOf(k, 1.2), lab[2] * minOf(k, 1.2))).copy(alpha = 0.98f)
    }

    const val PANEL_LIGHTNESS = 0.23
}

/**
 * A title's colour, from its picture: decoded tiny (about 24×36: a few hundred pixels, nothing kept in the TV's
 * picture memory but that), worked out once per picture and kept.
 */
object ArtTone {
    private val known = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > 200
    }

    fun cached(url: String): Color? = synchronized(known) { known[url] }?.let { Color(it) }

    suspend fun of(context: Context, url: String): Color? {
        cached(url)?.let { return it }
        // decoded tiny from the TV's copy (a card's picture is there once it shows), kept out of the picture
        // memory: a tiny copy there under the picture's address would make the card itself load it again
        val request = coil.request.ImageRequest.Builder(context).data(url).size(32, 32).allowHardware(false)
            .memoryCachePolicy(coil.request.CachePolicy.DISABLED).build()
        val result = coil.Coil.imageLoader(context).execute(request) as? coil.request.SuccessResult ?: return null
        val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val tone = tone(pixels) ?: return null
        synchronized(known) { known[url] = tone }
        return Color(tone)
    }

    /** The light's own lightness (Oklab): only its hue and how colourful it is reach the room (see [room]). */
    const val TONE_LIGHTNESS = 0.65
    /** A pixel less colourful than this (Oklab chroma) counts as grey: it has no colour to give. */
    const val GREY_CHROMA = 0.02
    /**
     * … and one this colourful counts in full (between the two, in part): faces and browns, mildly coloured, count
     * less than a blue sky or a red wall, so three faces and a fire don't outweigh a blue planet.
     */
    const val FULL_CHROMA = 0.10
    /** A light less colourful than this is grey: the plain dark (a faintly tinted grey room only looks grey). */
    const val MIN_TONE_CHROMA = 0.015
    /** How far (degrees of hue) a pixel's colour may be from the picture's main colour and still count towards it. */
    const val SAME_COLOUR = 30.0
    /** Less of the picture than this in its main colour (by area): no colour of its own (the plain dark). */
    const val MIN_SHARE = 0.10

    /**
     * The colour a picture casts (its ARGB [pixels]): its **main colour**, the hue that covers the most of it, as the
     * eye names a picture's colour (a mostly blue card with a yellow logo is blue). Only that colour's pixels make
     * the light: colours are never mixed into one that isn't in the picture (before 1.61 the bright, vivid parts were
     * averaged, and Cyberpunk's blue city with its yellow logo lit the room green-teal: the owner, 23 Dec). Nearly
     * black and nearly white pixels carry no colour and don't count; a picture that is mostly grey (or whose main
     * colour covers too little of it) gives a neutral light, which leaves the room dark (see [casts]). The more of the
     * picture is in its colour, and the more colourful that is, the more colourful the light. Null for a picture
     * with no visible pixel.
     */
    fun tone(pixels: IntArray): Int? {
        val n = pixels.count { (it ushr 24) >= 128 }
        if (n == 0) return null
        val lab = DoubleArray(3)
        val bins = DoubleArray(36)
        var visible = 0.0
        // which colour: each coloured pixel votes for its hue, by its area and more the more colourful it is
        for (p in pixels) {
            if ((p ushr 24) < 128) continue
            oklabInto(p, lab)
            val m = midTone(lab[0]); visible += m
            val vote = m * colourWeight(lab)
            if (vote > 0) bins[(Math.toDegrees(kotlin.math.atan2(lab[2], lab[1])).mod(360.0) / 10).toInt() % 36] += vote
        }
        if (visible <= 0.0 || bins.sum() <= 0.0) return neutral()
        // the hue with the most votes around it (each with its neighbours, so a colour split between two bins still wins)
        var peak = 0; var best = -1.0
        for (i in 0 until 36) {
            val around = bins[(i + 34) % 36] + 2 * bins[(i + 35) % 36] + 3 * bins[i] + 2 * bins[(i + 1) % 36] + bins[(i + 2) % 36]
            if (around > best) { best = around; peak = i }
        }
        val centre = Math.toRadians(peak * 10.0 + 5.0)
        // that colour, from its own pixels only: its hue (by their votes), how much of the picture it covers (by
        // area alone: a pale colour covering the picture is still its colour) and how colourful it typically is
        var a = 0.0; var b = 0.0; var votes = 0.0; var area = 0.0; var chroma = 0.0
        for (p in pixels) {
            if ((p ushr 24) < 128) continue
            oklabInto(p, lab)
            val m = midTone(lab[0])
            val vote = m * colourWeight(lab)
            if (vote <= 0.0) continue
            val off = Math.toDegrees(kotlin.math.atan2(lab[2], lab[1]) - centre).let { ((it + 180.0).mod(360.0)) - 180.0 }
            if (kotlin.math.abs(off) > SAME_COLOUR) continue
            a += lab[1] * vote; b += lab[2] * vote; votes += vote
            area += m; chroma += kotlin.math.hypot(lab[1], lab[2]) * m
        }
        val share = area / visible
        if (votes <= 0.0 || share < MIN_SHARE) return neutral()
        val hue = kotlin.math.atan2(b, a)
        // as colourful as the colour is; a colour covering less of the picture gives a quieter light (half, at least)
        val c = minOf(chroma / area * (0.5 + (share - MIN_SHARE) / 0.4).coerceIn(0.5, 1.0), maxChroma(TONE_LIGHTNESS, hue))
        if (c < MIN_TONE_CHROMA) return neutral()
        return srgb(TONE_LIGHTNESS, c * kotlin.math.cos(hue), c * kotlin.math.sin(hue))
    }

    /** A grey light (no colour of its own): the room keeps the plain dark. */
    private fun neutral(): Int = srgb(TONE_LIGHTNESS, 0.0, 0.0)

    /** How much a pixel's lightness lets it show a colour: none nearly black or nearly white. */
    private fun midTone(lightness: Double): Double = when {
        lightness < 0.12 || lightness > 0.97 -> 0.0
        lightness < 0.28 -> (lightness - 0.12) / 0.16
        lightness > 0.90 -> (0.97 - lightness) / 0.07
        else -> 1.0
    }

    /** How much a pixel counts for its colour: by the area it covers, more the more colourful it is (see [FULL_CHROMA]). */
    private fun colourWeight(lab: DoubleArray): Double {
        val c = kotlin.math.hypot(lab[1], lab[2])
        return ((c - GREY_CHROMA) / (FULL_CHROMA - GREY_CHROMA)).coerceIn(0.0, 1.0)
    }

    /** The most colour (Oklab chroma) a [lightness] holds at [hue] in the TV's colours. */
    private fun maxChroma(lightness: Double, hue: Double): Double {
        val cos = kotlin.math.cos(hue); val sin = kotlin.math.sin(hue)
        var lo = 0.0; var hi = 0.5
        repeat(30) {
            val mid = (lo + hi) / 2
            if (inGamut(lightness, mid * cos, mid * sin)) lo = mid else hi = mid
        }
        return lo
    }

    /**
     * How light every room is, whatever its colour (Oklab lightness, which follows the eye: the plain dark is 0.15).
     * 1.54–1.58 mixed a little of the light into the plain dark instead, about 0.25: greyish, and too light on the
     * owner's TV ("lighter shades doesn't look good on TV, so let it stay colored … but on the darker side", 23 Dec).
     * 0.19 in 1.59–1.61; 1.62 about 10 % darker ("overall it could be 10% darker or so … just slightly", 24 Dec).
     */
    const val ROOM_LIGHTNESS = 0.17
    /** How colourful a room may be: this much of the most colour its darkness can hold (richer, never neon). */
    const val ROOM_COLOUR = 0.72

    /**
     * The room's colour for a light [tone]: the tone's own hue, as deep as every room ([ROOM_LIGHTNESS]), and as
     * colourful as the tone is, up to [ROOM_COLOUR] of what that darkness can hold in the TV's colours (a vivid
     * cover gives a rich room, a pale one a quieter room). Worked out in Oklab, where equal lightness looks equally
     * light whatever the hue (a yellow and a blue room are as dark as each other).
     */
    fun room(tone: Int): Int {
        val lab = oklab(tone)
        val hue = kotlin.math.atan2(lab[2], lab[1])
        val chroma = minOf(kotlin.math.hypot(lab[1], lab[2]), maxChroma(ROOM_LIGHTNESS, hue) * ROOM_COLOUR)
        return srgb(ROOM_LIGHTNESS, chroma * kotlin.math.cos(hue), chroma * kotlin.math.sin(hue))
    }

    /** A colour's Oklab lightness, a and b (Björn Ottosson's Oklab). */
    internal fun oklab(argb: Int): DoubleArray = DoubleArray(3).also { oklabInto(argb, it) }

    private fun oklabInto(argb: Int, out: DoubleArray) {
        val r = LINEAR[argb shr 16 and 0xFF]; val g = LINEAR[argb shr 8 and 0xFF]; val b = LINEAR[argb and 0xFF]
        val l = kotlin.math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = kotlin.math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = kotlin.math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        out[0] = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        out[1] = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        out[2] = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    }

    /** sRGB 0..255 to linear light, worked out once. */
    private val LINEAR = DoubleArray(256) { c ->
        val x = c / 255.0
        if (x <= 0.04045) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4)
    }

    /** Oklab to linear red, green, blue (outside 0..1: a colour the TV can't show). */
    private fun linearOf(lightness: Double, a: Double, b: Double): DoubleArray {
        val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).let { it * it * it }
        val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).let { it * it * it }
        val s = (lightness - 0.0894841775 * a - 1.2914855480 * b).let { it * it * it }
        return doubleArrayOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }

    private fun inGamut(lightness: Double, a: Double, b: Double) = linearOf(lightness, a, b).all { it in -1e-4..1.0001 }

    internal fun srgb(lightness: Double, a: Double, b: Double): Int {
        val c = linearOf(lightness, a, b)
        fun ch(v: Double): Int {
            val x = v.coerceIn(0.0, 1.0)
            val e = if (x <= 0.0031308) 12.92 * x else 1.055 * Math.pow(x, 1 / 2.4) - 0.055
            return (e * 255.0).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(c[0]) shl 16) or (ch(c[1]) shl 8) or ch(c[2])
    }

    /** Whether a light of this [tone] colours the room: a neutral (grey) one doesn't. */
    fun casts(tone: Int): Boolean {
        val r = tone shr 16 and 0xFF; val g = tone shr 8 and 0xFF; val b = tone and 0xFF
        return !(r == g && g == b)
    }

}

/**
 * A picture's colour ([ArtTone]), once it's known (null meanwhile, or for no picture). A new [url] starts again
 * from what's known of it (with `produceState` the last picture's colour stayed: every title on Home lit the room
 * with the first one's).
 */
@Composable
fun rememberArtTone(url: String?): Color? {
    val context = LocalContext.current
    val tone by produceKeyedState(url?.let { ArtTone.cached(it) }, url) {
        if (url == null || value != null) return@produceKeyedState
        value = withContext(Dispatchers.IO) { runCatching { ArtTone.of(context, url) }.getOrNull() }
    }
    return tone
}

/**
 * The room takes the colour of the picture at [url] (see [RoomLight]). While a new title's colour is being worked
 * out the room keeps the last one (it never dips to dark between two titles); no picture at all: the plain dark.
 */
@Composable
fun RoomLit(url: String?) {
    val tone = rememberArtTone(url)
    LaunchedEffect(tone, url == null) {
        if (tone != null) RoomLight.light(tone) else if (url == null) RoomLight.light(null)
    }
}

/**
 * Home's room follows the title on show in [title]: lit by its card's own picture (its "cover", see [Covers]) once
 * that card, highlighted, has drawn it. Until then the room keeps its colour; a title whose card has drawn no
 * picture [NO_COVER_MS] after it came to the top (a card with only its name): the plain dark. (Read here only: a
 * new title redraws nothing else.)
 *
 * Before 1.60 the colour came from Cinemana's poster, which Home doesn't show ("this is a very blue colored cover,
 * the background color that was selected is purple", 23 Dec), and was downloaded for each title: a slow or failed
 * download left the room as it was ("after scrolling sideways for a while the color stopped").
 */
@Composable
fun RoomFollows(title: State<Video?>) {
    val id = title.value?.showId
    val latest = Covers.focused.value?.takeIf { id != null && it.showId == id }?.picture
    // the title's cover, kept once seen: the highlight moving on (to another page's cards) doesn't change it
    val kept = remember(id) { mutableStateOf<String?>(null) }
    if (latest != null) SideEffect { kept.value = latest }
    var none by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        if (id == null) return@LaunchedEffect
        delay(NO_COVER_MS)
        if (kept.value == null && Covers.focused.value?.showId != id) none = true
    }
    val url = latest ?: kept.value
    if (url != null) RoomLit(url) else if (id == null || none) RoomLit(null)
}

/** How long Home's room waits for the title's card to draw its picture before taking the plain dark (ms). */
const val NO_COVER_MS = 2_000L

/**
 * The picture a title's page is lit by: the card it was opened from (the same colour as on Home), else (a page
 * opened from elsewhere: the TV's home screen…) Cinemana's poster in its smaller size.
 */
fun pagePicture(v: Video): String? = Covers.focused.value?.takeIf { it.showId == v.showId }?.picture ?: v.thumb

/** A card's drawn picture: title [showId]'s [picture] (what the owner calls its cover). */
data class Cover(val showId: String, val picture: String)

/**
 * The highlighted card's picture, for the room's colour. Each card reports the picture it has drawn (see
 * [CardCover]); [focused] is the highlighted card's, once it has one (a card highlighted before its picture shows
 * reports it when it does; one no longer highlighted then says nothing).
 */
object Covers {
    val focused = androidx.compose.runtime.mutableStateOf<Cover?>(null)
    internal var highlighted: CardCover? = null

    /** Nothing highlighted yet (tests). */
    fun reset() { focused.value = null; highlighted?.lit?.value = false; highlighted = null }
}

/** One card's picture, as it reports it (see [Covers]); given to the card's pictures by [LocalCardCover]. */
class CardCover(private val showId: String) {
    private var picture: String? = null

    /** The card highlighted last (until another one is). */
    internal val lit = androidx.compose.runtime.mutableStateOf(false)

    /** The card has drawn [url]. */
    fun drawn(url: String) {
        picture = url
        if (Covers.highlighted === this && Covers.focused.value?.picture != url) Covers.focused.value = Cover(showId, url)
    }

    /** The card is highlighted. */
    fun highlighted() {
        if (Covers.highlighted !== this) { Covers.highlighted?.lit?.value = false; Covers.highlighted = this; lit.value = true }
        picture?.let { if (Covers.focused.value?.let { c -> c.showId == showId && c.picture == it } != true) Covers.focused.value = Cover(showId, it) }
    }
}

/** The card a picture belongs to (null: a picture that isn't a card's: it reports nothing). */
val LocalCardCover = androidx.compose.runtime.staticCompositionLocalOf<CardCover?> { null }

/** The room's colour behind this (a new light redraws it; nothing is recomposed). */
fun Modifier.roomBackground(): Modifier = drawBehind { drawRect(RoomLight.color) }

/** A picture's shading into the room, from start to end (mirrored in Arabic): [mid] of the room's colour halfway. */
fun Modifier.roomFadeStartToEnd(rtl: Boolean, mid: Float): Modifier = drawBehind {
    val room = RoomLight.color
    val colors = listOf(room, room.copy(alpha = mid), Color.Transparent)
    drawRect(Brush.horizontalGradient(if (rtl) colors.reversed() else colors))
}

/** … and downwards: clear until [from], the room's colour from [to] (fractions of the height). */
fun Modifier.roomFadeDown(from: Float, to: Float): Modifier = drawBehind {
    drawRect(Brush.verticalGradient(from to Color.Transparent, to to RoomLight.color))
}
