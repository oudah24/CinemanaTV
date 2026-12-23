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

    /** The highest saturation a room's light can have: no neon rooms. */
    const val MAX_SATURATION = 0.62f
    /** Below this, a picture counts as grey: a neutral light, which leaves the room dark (see [casts]). */
    const val GREY = 0.10f
    /** Every light has this brightness (the room's shade doesn't depend on how bright the picture is). */
    const val BRIGHTNESS = 0.60f

    /**
     * The colour a picture casts (its ARGB [pixels]): the colours of its vivid, bright parts count most, as light
     * comes from what's bright (a fire in a deep blue night lights the room orange; a red dress in a dark room, red),
     * taken to a fixed [BRIGHTNESS], with a saturation of at
     * most [MAX_SATURATION]; a grey picture gives a grey light. Null for a picture with no visible pixel.
     */
    fun tone(pixels: IntArray): Int? {
        var wr = 0.0; var wg = 0.0; var wb = 0.0; var weights = 0.0
        var n = 0
        for (p in pixels) {
            if ((p ushr 24) < 128) continue
            val r = p shr 16 and 0xFF; val g = p shr 8 and 0xFF; val b = p and 0xFF
            val max = maxOf(r, g, b); val min = minOf(r, g, b)
            val s = if (max == 0) 0.0 else (max - min).toDouble() / max
            val v = max / 255.0
            val w = s * s * v * v + 0.002
            wr += r * w; wg += g * w; wb += b * w; weights += w
            n++
        }
        if (n == 0) return null
        val r = wr / weights; val g = wg / weights; val b = wb / weights
        val max = maxOf(r, g, b); val min = minOf(r, g, b)
        var s = if (max <= 0.0) 0.0 else (max - min) / max
        s = if (s < GREY) 0.0 else s.coerceAtMost(MAX_SATURATION.toDouble())
        return hsv(hue(r, g, b, max, min), s, BRIGHTNESS.toDouble())
    }

    /**
     * How light every room is, whatever its colour (Oklab lightness, which follows the eye: the plain dark is 0.15).
     * 1.54–1.58 mixed a little of the light into the plain dark instead, about 0.25: greyish, and too light on the
     * owner's TV ("lighter shades doesn't look good on TV, so let it stay colored … but on the darker side", 23 Dec).
     */
    const val ROOM_LIGHTNESS = 0.19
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
        val cos = kotlin.math.cos(hue); val sin = kotlin.math.sin(hue)
        // the most colour this lightness holds at this hue (inside the TV's colours), found by halving
        var lo = 0.0; var hi = 0.5
        repeat(30) {
            val mid = (lo + hi) / 2
            if (inGamut(ROOM_LIGHTNESS, mid * cos, mid * sin)) lo = mid else hi = mid
        }
        val chroma = minOf(kotlin.math.hypot(lab[1], lab[2]), lo * ROOM_COLOUR)
        return srgb(ROOM_LIGHTNESS, chroma * cos, chroma * sin)
    }

    /** A colour's Oklab lightness, a and b (Björn Ottosson's Oklab). */
    internal fun oklab(argb: Int): DoubleArray {
        val r = linear(argb shr 16 and 0xFF); val g = linear(argb shr 8 and 0xFF); val b = linear(argb and 0xFF)
        val l = kotlin.math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = kotlin.math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = kotlin.math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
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

    private fun srgb(lightness: Double, a: Double, b: Double): Int {
        val c = linearOf(lightness, a, b)
        fun ch(v: Double): Int {
            val x = v.coerceIn(0.0, 1.0)
            val e = if (x <= 0.0031308) 12.92 * x else 1.055 * Math.pow(x, 1 / 2.4) - 0.055
            return (e * 255.0).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(c[0]) shl 16) or (ch(c[1]) shl 8) or ch(c[2])
    }

    private fun linear(c: Int): Double {
        val x = c / 255.0
        return if (x <= 0.04045) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4)
    }

    /** Whether a light of this [tone] colours the room: a neutral (grey) one doesn't. */
    fun casts(tone: Int): Boolean {
        val r = tone shr 16 and 0xFF; val g = tone shr 8 and 0xFF; val b = tone and 0xFF
        return !(r == g && g == b)
    }

    private fun hue(r: Double, g: Double, b: Double, max: Double, min: Double): Double {
        val d = max - min
        if (d <= 0.0) return 0.0
        val h = when (max) {
            r -> ((g - b) / d).mod(6.0)
            g -> (b - r) / d + 2.0
            else -> (r - g) / d + 4.0
        }
        return h * 60.0
    }

    private fun hsv(h: Double, s: Double, v: Double): Int {
        val c = v * s
        val x = c * (1 - kotlin.math.abs((h / 60.0).mod(2.0) - 1))
        val m = v - c
        val (r, g, b) = when ((h / 60.0).toInt().coerceIn(0, 5)) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        fun ch(f: Double) = ((f + m) * 255.0).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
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
    fun reset() { focused.value = null; highlighted = null }
}

/** One card's picture, as it reports it (see [Covers]); given to the card's pictures by [LocalCardCover]. */
class CardCover(private val showId: String) {
    private var picture: String? = null

    /** The card has drawn [url]. */
    fun drawn(url: String) {
        picture = url
        if (Covers.highlighted === this && Covers.focused.value?.picture != url) Covers.focused.value = Cover(showId, url)
    }

    /** The card is highlighted. */
    fun highlighted() {
        Covers.highlighted = this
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
