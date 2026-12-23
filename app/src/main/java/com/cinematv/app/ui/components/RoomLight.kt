package com.cinematv.app.ui.components

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.theme.C
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The room's light. As in a cinema, the room takes the colour of what's on the screen: Home's top and a title's
 * page are lit by the title on show (a deep shade of its poster's own colour), and the light changes slowly as the
 * title does. Other pages keep the plain dark ([C.Bg]), and so does a title whose poster has no colour of its own
 * (a grey light only greyed the room: the owner's TV, 23 Dec).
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

    /** The colour the room takes for [tone]: the plain dark with a little of the title's colour (none: the plain dark). */
    fun lit(tone: Color?): Color = if (tone == null || !ArtTone.casts(tone.toArgb())) C.Bg else lerp(C.Bg, tone, STRENGTH)

    /** A new title's light takes this long to fill the room (ms): slower than a card's highlight, like light. */
    const val LIGHT_MS = 700

    /**
     * How much of the title's colour (see [ArtTone.tone]: a fixed brightness) is in the room. (0.15 in 1.54–1.56,
     * 0.30 in 1.57; 1.58 a little darker than 1.57, as the owner asked, now that each title really has its own.)
     */
    const val STRENGTH = 0.24f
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
        val request = coil.request.ImageRequest.Builder(context).data(url).size(24, 36).allowHardware(false).build()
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
    val tone by androidx.compose.runtime.produceState(url?.let { ArtTone.cached(it) }, url) {
        if (url == null || value != null) return@produceState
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

/** The same for the title in [title] (read here only: a new title redraws nothing else). */
@Composable
fun RoomFollows(title: State<Video?>) = RoomLit(title.value?.let { tonePicture(it) })

/**
 * The picture a title's light comes from: Cinemana's poster in its smaller size (the same picture: a few KB to
 * download for a 24×36 colour, not the full poster), the same on Home and on the title's page.
 */
fun tonePicture(v: Video): String? = v.thumb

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
