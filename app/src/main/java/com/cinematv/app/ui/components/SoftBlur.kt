package com.cinematv.app.ui.components

import android.content.Context
import android.graphics.Bitmap

/**
 * A poster's colours softly blurred, to lie behind things: a card built from a poster ([PosterBanner]) and a title's
 * top when it has only a poster. The poster is decoded small ([SOFT_W]×[SOFT_H]) and blurred ([softBlur]), so
 * stretched to the card it shows soft colour. 1.63 stretched it decoded at 12×18 with no blur: stretched that far,
 * its pixels showed as bands and blotches (the owner's TV, 24 Dec). Android's own blur needs Android 12. One picture
 * per poster, made once away from the screen's thread by the picture loader and kept with the pictures (a card and
 * its title's page share it).
 */
fun softPoster(ctx: Context, url: String): coil.request.ImageRequest =
    coil.request.ImageRequest.Builder(ctx).data(url).size(SOFT_W, SOFT_H).precision(coil.size.Precision.EXACT)
        .transformations(SoftBlur).build()

internal const val SOFT_W = 48
internal const val SOFT_H = 72
/** The blur's reach, in the small picture's pixels: three passes of a 13-wide box, about a seventh of its width. */
internal const val SOFT_RADIUS = 6

/** The picture loader's step that blurs the small poster (see [softPoster]). */
internal object SoftBlur : coil.transform.Transformation {
    override val cacheKey = "soft-blur-$SOFT_RADIUS"
    override suspend fun transform(input: Bitmap, size: coil.size.Size): Bitmap {
        val w = input.width
        val h = input.height
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        return Bitmap.createBitmap(softBlur(px, w, h, SOFT_RADIUS), w, h, Bitmap.Config.ARGB_8888)
    }
}

/**
 * [px] (ARGB, [w]×[h], one row after another) blurred: [passes] box passes across, then as many down, each pixel the
 * average of the [radius] pixels on each side of it and itself (past the edge, the edge pixel again, so the edges keep
 * their colour). Three passes of a box are close to a true (Gaussian) blur. A new array; [px] is left as it was.
 */
internal fun softBlur(px: IntArray, w: Int, h: Int, radius: Int, passes: Int = 3): IntArray {
    require(w >= 0 && h >= 0 && px.size == w * h) { "pixels don't match the size" }
    if (radius <= 0 || px.isEmpty()) return px.copyOf()
    // the four channels (alpha, red, green, blue) apart, as plain numbers
    val ch = Array(4) { c -> IntArray(px.size) { i -> (px[i] ushr (24 - c * 8)) and 0xFF } }
    val line = IntArray(maxOf(w, h))
    repeat(passes) { for (c in ch) for (y in 0 until h) boxLine(c, y * w, 1, w, radius, line) }
    repeat(passes) { for (c in ch) for (x in 0 until w) boxLine(c, x, w, h, radius, line) }
    return IntArray(px.size) { i -> (ch[0][i] shl 24) or (ch[1][i] shl 16) or (ch[2][i] shl 8) or ch[3][i] }
}

/**
 * One line of [a] ([n] values from [start], [step] apart) replaced by its box average, rounded to the nearest (the box
 * is an odd width, so there are no halves to round one way: no drift, a flat colour stays exactly as it was).
 */
private fun boxLine(a: IntArray, start: Int, step: Int, n: Int, r: Int, line: IntArray) {
    val size = 2 * r + 1
    fun at(i: Int) = a[start + i.coerceIn(0, n - 1) * step]
    var sum = 0
    for (i in -r..r) sum += at(i)
    for (i in 0 until n) {
        line[i] = (sum + size / 2) / size
        sum += at(i + r + 1) - at(i - r)
    }
    for (i in 0 until n) a[start + i * step] = line[i]
}
