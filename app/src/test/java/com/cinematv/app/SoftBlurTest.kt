package com.cinematv.app

import com.cinematv.app.ui.components.SOFT_RADIUS
import com.cinematv.app.ui.components.SOFT_W
import com.cinematv.app.ui.components.SOFT_H
import com.cinematv.app.ui.components.softBlur
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The blur behind cards built from a poster. 1.63 stretched the poster decoded at 12×18 with no blur, and on the TV its
 * pixels showed as bands and blotches (24 Dec): neighbouring pixels of the small picture could differ by everything
 * (black to white). Blurred, they differ by little, so stretched, the colour flows.
 */
class SoftBlurTest {
    private val w = SOFT_W
    private val h = SOFT_H

    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun red(p: Int) = (p ushr 16) and 0xFF
    private fun alpha(p: Int) = p ushr 24

    @Test fun aFlatColourStaysExactlyAsItWas() {
        val px = IntArray(w * h) { argb(255, 61, 23, 140) }
        assertArrayEquals(px, softBlur(px, w, h, SOFT_RADIUS))
    }

    @Test fun neighboursDifferByLittle() {
        // the worst case: black on one side, white on the other (a lit doorway in a dark poster)
        val px = IntArray(w * h) { i -> if (i % w < w / 2) argb(255, 0, 0, 0) else argb(255, 255, 255, 255) }
        val out = softBlur(px, w, h, SOFT_RADIUS)
        var step = 0
        for (y in 0 until h) for (x in 1 until w) step = maxOf(step, kotlin.math.abs(red(out[y * w + x]) - red(out[y * w + x - 1])))
        // three passes of a 13-wide box: a hard edge becomes at most 255 × 127/2197 (≈ 14.7) a pixel, plus rounding
        assertTrue("neighbours differ by $step", step <= 16)
        assertTrue("it's still the poster's light and dark: ${red(out[0])} to ${red(out[w - 1])}", red(out[0]) == 0 && red(out[w - 1]) == 255)
    }

    @Test fun fineDetailBecomesItsAverageNotDarker() {
        // black and white stripes a pixel wide: blurred, their average (127.5), never drifting darker pass after pass
        // (rounding down at each of the six passes would leave 126)
        val px = IntArray(w * h) { i -> if (i % 2 == 0) argb(255, 0, 0, 0) else argb(255, 255, 255, 255) }
        val out = softBlur(px, w, h, SOFT_RADIUS)
        for (y in 0 until h) for (x in 3 * SOFT_RADIUS until w - 3 * SOFT_RADIUS) {
            assertTrue("($x, $y): ${red(out[y * w + x])}", red(out[y * w + x]) in 127..128)
        }
    }

    @Test fun theEdgesKeepTheirColour() {
        // past the edge counts as the edge pixel again: a poster's dark border doesn't turn darker, a bright one isn't
        // dimmed (as it would be if past the edge counted as black)
        val px = IntArray(w * h) { argb(255, 200, 200, 200) }
        for (y in 0 until h) for (x in 20 until 28) px[y * w + x] = argb(255, 20, 20, 20)
        val out = softBlur(px, w, h, SOFT_RADIUS)
        for (corner in listOf(0, w - 1, (h - 1) * w, h * w - 1)) assertEquals(200, red(out[corner]))
    }

    @Test fun aSpotSpreadsEvenly() {
        val px = IntArray(w * h) { argb(255, 0, 0, 0) }
        val cx = w / 2
        val cy = h / 2
        px[cy * w + cx] = argb(255, 255, 255, 255)
        for (i in 0 until 4) for (j in 0 until 4) px[(cy + i) * w + cx + j] = argb(255, 255, 255, 255)
        val out = softBlur(px, w, h, SOFT_RADIUS)
        // a 4×4 square: the same on both sides of its middle, across and down
        for (d in 1..10) {
            assertEquals(red(out[(cy + 1) * w + cx + 1 - d]), red(out[(cy + 1) * w + cx + 2 + d]))
            assertEquals(red(out[(cy + 1 - d) * w + cx + 1]), red(out[(cy + 2 + d) * w + cx + 1]))
        }
        assertTrue(red(out[(cy + 1) * w + cx + 1]) in 1..254)
    }

    @Test fun opaqueStaysOpaqueAndTheInputIsUntouched() {
        val px = IntArray(w * h) { i -> argb(255, (i * 37) and 0xFF, (i * 11) and 0xFF, (i * 5) and 0xFF) }
        val before = px.copyOf()
        val out = softBlur(px, w, h, SOFT_RADIUS)
        assertArrayEquals(before, px)
        assertTrue(out.all { alpha(it) == 255 })
    }

    @Test fun picturesSmallerThanTheBlurAreFine() {
        val px = IntArray(3 * 2) { argb(255, 90, 90, 90) }
        assertArrayEquals(px, softBlur(px, 3, 2, SOFT_RADIUS))
        assertEquals(0, softBlur(IntArray(0), 0, 0, SOFT_RADIUS).size)
    }
}
