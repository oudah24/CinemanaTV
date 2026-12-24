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
        assertTrue("A is the one highlighted", a.lit.value)
        b.highlighted()
        assertEquals("B has no picture yet: A's stays meanwhile", com.cinematv.app.ui.components.Cover("A", "a.jpg"), covers.focused.value)
        assertTrue("B is lit now", b.lit.value)
        assertFalse("and A no longer (a card showing another picture works its title's out only while lit)", a.lit.value)
        b.drawn("b.jpg")
        assertEquals("B's once drawn", com.cinematv.app.ui.components.Cover("B", "b.jpg"), covers.focused.value)
        a.drawn("a2.jpg")
        assertEquals("a card no longer highlighted says nothing", com.cinematv.app.ui.components.Cover("B", "b.jpg"), covers.focused.value)
        covers.reset()
        assertFalse("nothing lit after a reset", b.lit.value)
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
    fun `a pale cover gives a quieter room than a vivid one of the same hue - a barely tinted one the plain dark`() {
        val vivid = roomOf(argb(230, 30, 30) to 100)
        val paleTone = ArtTone.tone(picture(argb(200, 170, 170) to 100))!!
        assertTrue("a pale cover still has a colour", ArtTone.casts(paleTone))
        val pale = ArtTone.room(paleTone)
        assertTrue("vivid ${chroma(vivid)}, pale ${chroma(pale)}", chroma(vivid) > chroma(pale) + 0.01)
        // a grey picture with a little faint colour in it: no colour of its own
        assertFalse("barely tinted", ArtTone.casts(ArtTone.tone(picture(argb(128, 128, 128) to 88, argb(205, 188, 178) to 12))!!))
    }

    @Test
    fun `three faces and a fire don't outweigh a blue planet`() {
        // the owner's Geocentric Crisis card (23 Dec): a blue planet and sky, three faces, an orange blast, a brown claw
        val tone = ArtTone.tone(picture(
            argb(60, 110, 190) to 40, argb(210, 160, 130) to 15, argb(250, 180, 60) to 10, argb(110, 60, 40) to 15,
            argb(150, 60, 90) to 10, argb(15, 15, 25) to 10,
        ))!!
        channels(tone).let { (r, g, b) -> assertTrue("blue: $r $g $b", b > r + 30 && b > g) }
        // faces and browns are mildly coloured: more of them than of a clear blue still leaves the picture blue
        val faces = ArtTone.tone(picture(argb(60, 110, 190) to 30, argb(210, 160, 130) to 25, argb(110, 60, 40) to 15, argb(15, 15, 25) to 30))!!
        channels(faces).let { (r, g, b) -> assertTrue("still blue: $r $g $b", b > r + 30 && b > g) }
    }

    @Test
    fun `a little colour in a grey picture gives the plain dark - a pale colour covering it, a quiet room`() {
        assertFalse("5 % blue in grey", ArtTone.casts(ArtTone.tone(picture(argb(128, 128, 128) to 95, argb(40, 80, 200) to 5))!!))
        // a pale icy sky over most of it, snow and a dark shore (the screens' White Silence poster): still blue; a pale
        // colour's coverage is its area (counted by its little colour as well, it was too little and the room went dark)
        val icy = ArtTone.tone(picture(argb(155, 170, 185) to 50, argb(236, 238, 240) to 30, argb(30, 32, 40) to 20))!!
        assertTrue("pale blue casts", ArtTone.casts(icy))
        channels(ArtTone.room(icy)).let { (r, g, b) -> assertTrue("slate blue: $r $g $b", b > r + 8) }
    }

    @Test
    fun `two colours aren't mixed into a third - half blue, two fifths yellow is blue, not teal`() {
        val tone = ArtTone.tone(picture(argb(40, 80, 200) to 50, argb(235, 215, 40) to 40, argb(15, 15, 20) to 10))!!
        assertEquals("the blue's own hue", hueDegrees(argb(40, 80, 200)), hueDegrees(tone), 12.0)
    }

    @Test
    fun `a red picture gives a red light - at the light's own lightness`() {
        val tone = ArtTone.tone(picture(argb(230, 20, 30) to 100))!!
        val (r, g, b) = channels(tone)
        assertTrue("red leads: $r $g $b", r > g + 40 && r > b + 40)
        assertEquals(ArtTone.TONE_LIGHTNESS, lab(tone)[0], 0.01)
    }

    @Test
    fun `two colours don't mix into a third - a mostly blue card with a yellow logo gives a blue light, not green`() {
        // the owner's Cyberpunk card (23 Dec): a blue city, a bright cyan sky, a vivid yellow logo, red lines
        val tone = ArtTone.tone(picture(
            argb(70, 60, 170) to 55, argb(60, 200, 230) to 20, argb(240, 230, 40) to 10, argb(220, 30, 40) to 5, argb(20, 20, 40) to 10,
        ))!!
        val (r, g, b) = channels(tone)
        assertTrue("blue, not green: $r $g $b", b > g + 30 && b > r + 30)
        assertEquals("the blue's own hue", hueDegrees(argb(70, 60, 170)), hueDegrees(tone), 12.0)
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
    fun `the picture's main colour sets the light - not a small vivid part`() {
        // nine tenths a night blue, one tenth a bright orange: the picture is blue
        val tone = ArtTone.tone(picture(argb(30, 50, 120) to 900, argb(255, 120, 20) to 100))!!
        val (r, g, b) = channels(tone)
        assertTrue("blue leads: $r $g $b", b > r + 30 && b > g)
        // nearly black and nearly white parts carry no colour: a black card with a yellow title is yellow
        val title = ArtTone.tone(picture(argb(8, 8, 10) to 60, argb(250, 250, 248) to 25, argb(240, 200, 30) to 15))!!
        channels(title).let { (r, g, b) -> assertTrue("yellow: $r $g $b", r > b + 30 && g > b + 30) }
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

    @Test
    fun `typed words are quoted the page's way - Arabic quotation marks in Arabic`() {
        val L = com.cinematv.app.ui.Labels
        try {
            com.cinematv.app.ui.Strings.arabic = false
            assertEquals("\u201C\u2068horizon\u2069\u201D", L.quoted("horizon"))
            assertEquals("\u201C\u2068الأفق\u2069\u201D", L.quoted("الأفق"))
            com.cinematv.app.ui.Strings.arabic = true
            assertEquals("\u00AB\u2068الأفق\u2069\u00BB", L.quoted("الأفق"))
            assertEquals("an English word in an Arabic page keeps its own direction", "\u00AB\u2068batman\u2069\u00BB", L.quoted("batman"))
        } finally {
            com.cinematv.app.ui.Strings.arabic = false
        }
    }
}
