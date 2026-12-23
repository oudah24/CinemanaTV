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
    private fun lab(c: Int) = ArtTone.oklab(c)
    private fun chroma(c: Int) = lab(c).let { kotlin.math.hypot(it[1], it[2]) }
    private fun hueDegrees(c: Int) = lab(c).let { Math.toDegrees(kotlin.math.atan2(it[2], it[1])) }
    private fun roomOf(vararg parts: Pair<Int, Int>) = ArtTone.room(ArtTone.tone(picture(*parts))!!)

    @Test
    fun `the highlighted card's picture lights the room - once drawn, and only while highlighted`() {
        val covers = com.cinematv.app.ui.components.Covers
        covers.reset()
        val a = com.cinematv.app.ui.components.CardCover("A")
        val b = com.cinematv.app.ui.components.CardCover("B")
        a.drawn("a.jpg"); a.highlighted()
        assertEquals(com.cinematv.app.ui.components.Cover("A", "a.jpg"), covers.focused.value)
        b.highlighted()
        assertEquals("B has no picture yet: A's stays meanwhile", com.cinematv.app.ui.components.Cover("A", "a.jpg"), covers.focused.value)
        b.drawn("b.jpg")
        assertEquals("B's once drawn", com.cinematv.app.ui.components.Cover("B", "b.jpg"), covers.focused.value)
        a.drawn("a2.jpg")
        assertEquals("a card no longer highlighted says nothing", com.cinematv.app.ui.components.Cover("B", "b.jpg"), covers.focused.value)
        covers.reset()
    }

    @Test
    fun `every room is as deep as the others - whatever its hue`() {
        for (c in listOf(argb(230, 20, 30), argb(20, 200, 60), argb(30, 60, 230), argb(240, 220, 30), argb(200, 60, 220))) {
            val room = roomOf(c to 100)
            assertEquals(ArtTone.ROOM_LIGHTNESS, lab(room)[0], 0.01)
            val (r, g, b) = channels(room)
            assertTrue("dark: $r $g $b", maxOf(r, g, b) < 80)
        }
    }

    @Test
    fun `a room keeps its cover's hue - a red cover a deep red room, a blue one a deep blue`() {
        val red = roomOf(argb(230, 20, 30) to 100)
        channels(red).let { (r, g, b) -> assertTrue("red: $r $g $b", r > g + 15 && r > b + 15) }
        val blue = roomOf(argb(30, 60, 230) to 100)
        channels(blue).let { (r, g, b) -> assertTrue("blue: $r $g $b", b > r + 15 && b > g) }
        assertEquals(hueDegrees(ArtTone.tone(picture(argb(230, 20, 30) to 100))!!), hueDegrees(red), 6.0)
    }

    @Test
    fun `a pale cover gives a quieter room than a vivid one of the same hue`() {
        val vivid = roomOf(argb(230, 30, 30) to 100)
        val pale = roomOf(argb(200, 170, 170) to 100)
        assertTrue("vivid ${chroma(vivid)}, pale ${chroma(pale)}", chroma(vivid) > chroma(pale) + 0.01)
    }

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
