package com.cinematv.app

import com.cinematv.app.ui.components.ArtTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The room's light (RoomLight): the colour a title's picture casts. */
class RoomLightTest {
    private fun argb(r: Int, g: Int, b: Int, a: Int = 255) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun picture(vararg parts: Pair<Int, Int>) = IntArray(parts.sumOf { it.second }).also { px ->
        var i = 0
        for ((color, n) in parts) repeat(n) { px[i++] = color }
    }
    private fun channels(c: Int) = Triple(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)
    private fun saturation(c: Int): Double {
        val (r, g, b) = channels(c); val max = maxOf(r, g, b); val min = minOf(r, g, b)
        return if (max == 0) 0.0 else (max - min).toDouble() / max
    }
    private fun brightness(c: Int) = channels(c).let { (r, g, b) -> maxOf(r, g, b) / 255.0 }

    @Test
    fun `a red picture lights the room red - at the room's own brightness, never neon`() {
        val tone = ArtTone.tone(picture(argb(230, 20, 30) to 100))!!
        val (r, g, b) = channels(tone)
        assertTrue("red leads: $r $g $b", r > g + 40 && r > b + 40)
        assertEquals(ArtTone.BRIGHTNESS.toDouble(), brightness(tone), 0.01)
        assertTrue(saturation(tone) <= ArtTone.MAX_SATURATION + 0.01)
    }

    @Test
    fun `a grey picture gives a neutral light - which leaves the room dark`() {
        val tone = ArtTone.tone(picture(argb(40, 40, 42) to 50, argb(200, 200, 205) to 50))!!
        val (r, g, b) = channels(tone)
        assertEquals(r, g); assertEquals(g, b)
        assertFalse("a grey light doesn't colour the room", ArtTone.casts(tone))
        assertTrue("a red one does", ArtTone.casts(ArtTone.tone(picture(argb(230, 20, 30) to 100))!!))
    }

    @Test
    fun `a small bright part of a dark picture sets the light - not the dark around it`() {
        // nine tenths a deep night blue, one tenth a bright orange (a fire in the night): plain averaging gives blue
        val tone = ArtTone.tone(picture(argb(10, 20, 60) to 900, argb(255, 120, 20) to 100))!!
        val (r, g, b) = channels(tone)
        assertTrue("orange leads: $r $g $b", r > g && g > b && r - b > 60)
    }

    @Test
    fun `see-through pixels don't count - and a picture with none visible casts nothing`() {
        val tone = ArtTone.tone(picture(argb(0, 200, 0, a = 0) to 500, argb(30, 60, 220) to 10))!!
        val (r, g, b) = channels(tone)
        assertTrue("blue, not the hidden green: $r $g $b", b > r && b > g)
        assertNull(ArtTone.tone(picture(argb(0, 200, 0, a = 10) to 20)))
        assertNull(ArtTone.tone(IntArray(0)))
    }
}

/** Words in their own direction (Labels.own): a story or a title inside a page of the other direction. */
class OwnDirectionTest {
    @Test
    fun `a title's words are isolated in their own direction - nothing added to no words`() {
        assertEquals("\u2068كنت في المنزل.\u2069", com.cinematv.app.ui.Labels.own("كنت في المنزل."))
        assertEquals("\u2068What If?\u2069", com.cinematv.app.ui.Labels.own("What If?"))
        assertEquals("", com.cinematv.app.ui.Labels.own(""))
        assertEquals("  ", com.cinematv.app.ui.Labels.own("  "))
    }
}
