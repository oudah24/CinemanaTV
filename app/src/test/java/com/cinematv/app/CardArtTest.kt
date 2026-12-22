package com.cinematv.app

import com.cinematv.app.data.repo.ArtKind
import com.cinematv.app.data.repo.ArtPick
import com.cinematv.app.data.repo.CardArt
import com.cinematv.app.data.repo.Writing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The look a card gets ([CardArt.decide]): the picture with the title written on it, else the plain picture with
 * the logo (or the name), else the poster; checked against what the text reader saw written on the pictures.
 */
class CardArtTest {
    private val art = CardArt(titled = "T", scene = "S", logo = "L", poster = "P")
    private val arabicArt = CardArt(titledAr = "TA", titled = "T", scene = "S", logo = "L", logoAr = "LA", poster = "P")

    /** A text reader that saw [seen] (a picture not listed: nothing written). */
    private fun reader(vararg seen: Pair<String, Writing>): (String) -> Writing? = { p -> seen.toMap()[p] ?: Writing.NONE }

    @Test fun `no reader - TMDB's marks are trusted - the picture with the title comes first`() {
        val d = art.decide(arabic = false, read = null)
        assertEquals(ArtPick(ArtKind.TITLED, "T"), d.pick)
        assertNull(d.next)
    }

    @Test fun `cards that say where you are never show a picture with the title on it`() {
        assertEquals(ArtPick(ArtKind.LOGO, "S", "L"), art.decide(arabic = false, read = null, plainOnly = true).pick)
        // without a logo: the plain picture (the name goes on it)
        assertEquals(ArtPick(ArtKind.SCENE, "S"), CardArt(scene = "S", poster = "P").decide(false, null, plainOnly = true).pick)
    }

    @Test fun `no wide picture - the poster`() {
        assertEquals(ArtPick(ArtKind.POSTER, "P"), CardArt(poster = "P").decide(arabic = false, read = null).pick)
    }

    @Test fun `Arabic - the Arabic picture and logo come first, the English logo when there's no Arabic one`() {
        assertEquals(ArtPick(ArtKind.TITLED, "TA"), arabicArt.decide(arabic = true, read = null).pick)
        assertEquals(ArtPick(ArtKind.LOGO, "S", "LA"), arabicArt.decide(arabic = true, read = null, plainOnly = true).pick)
        val noArabicLogo = CardArt(scene = "S", logo = "L", poster = "P")
        assertEquals(ArtPick(ArtKind.LOGO, "S", "L"), noArabicLogo.decide(arabic = true, read = null).pick)
    }

    @Test fun `the reader hasn't answered yet - shown as marked meanwhile, and that picture is asked about`() {
        val d = art.decide(arabic = false, read = { null })
        assertEquals(ArtPick(ArtKind.TITLED, "T"), d.pick)
        assertEquals("T", d.next)
    }

    @Test fun `a picture with the title is used only when the title is seen written big`() {
        assertEquals(ArtPick(ArtKind.TITLED, "T"), art.decide(false, reader("T" to Writing.BIG)).pick)
        // seen tiny, twice, or not seen: the plain picture with the logo comes first
        assertEquals(ArtPick(ArtKind.LOGO, "S", "L"), art.decide(false, reader("T" to Writing.SMALL)).pick)
        assertEquals(ArtPick(ArtKind.LOGO, "S", "L"), art.decide(false, reader("T" to Writing.TWICE)).pick)
        assertEquals(ArtPick(ArtKind.LOGO, "S", "L"), art.decide(false, reader("T" to Writing.NONE)).pick)
    }

    @Test fun `no plain picture - a tiny title gets the logo, an unread one keeps its mark, a doubled one is never used`() {
        val titledOnly = CardArt(titled = "T", logo = "L", poster = "P")
        assertEquals(ArtPick(ArtKind.LOGO, "T", "L"), titledOnly.decide(false, reader("T" to Writing.SMALL)).pick)
        assertEquals(ArtPick(ArtKind.SCENE, "T"), CardArt(titled = "T", poster = "P").decide(false, reader("T" to Writing.SMALL)).pick)
        assertEquals(ArtPick(ArtKind.TITLED, "T"), titledOnly.decide(false, reader("T" to Writing.NONE)).pick)
        assertEquals(ArtPick(ArtKind.POSTER, "P"), titledOnly.decide(false, reader("T" to Writing.TWICE)).pick)
    }

    @Test fun `a plain picture with the title written big on it shows as it is (no logo over the title)`() {
        val plain = CardArt(scene = "S", logo = "L", poster = "P")
        assertEquals(ArtPick(ArtKind.TITLED, "S"), plain.decide(false, reader("S" to Writing.BIG)).pick)
        // with its title written twice: never used
        assertEquals(ArtPick(ArtKind.POSTER, "P"), plain.decide(false, reader("S" to Writing.TWICE)).pick)
    }

    @Test fun `writing the reader can't read (Arabic letters)`() {
        // on TMDB's Arabic picture with the title: the title
        assertEquals(ArtPick(ArtKind.TITLED, "TA"), arabicArt.decide(true, reader("TA" to Writing.OTHER)).pick)
        // on a plain picture of a title made in Arabic (Wanees's Diaries): the title, shown as it is
        val plain = CardArt(scene = "S", logoAr = "LA", poster = "P")
        assertEquals(ArtPick(ArtKind.TITLED, "S"), plain.decide(true, reader("S" to Writing.OTHER), ownArabic = true).pick)
        // on an Arabic copy of a foreign title: other writing (a sign), the Arabic logo is added as usual
        assertEquals(ArtPick(ArtKind.LOGO, "S", "LA"), plain.decide(true, reader("S" to Writing.OTHER), ownArabic = false).pick)
    }

    @Test fun `Change picture lists every look once - Arabic first in Arabic - then the poster`() {
        assertEquals(
            listOf(ArtPick(ArtKind.TITLED, "T"), ArtPick(ArtKind.TITLED, "TA"), ArtPick(ArtKind.LOGO, "S", "L"), ArtPick(ArtKind.POSTER, "P")),
            arabicArt.looks(arabic = false),
        )
        assertEquals(
            listOf(ArtPick(ArtKind.TITLED, "TA"), ArtPick(ArtKind.TITLED, "T"), ArtPick(ArtKind.LOGO, "S", "LA"), ArtPick(ArtKind.POSTER, "P")),
            arabicArt.looks(arabic = true),
        )
        // cards that say where you are: plain pictures only; the title's other backgrounds each once
        assertEquals(
            listOf(ArtPick(ArtKind.LOGO, "S", "L"), ArtPick(ArtKind.LOGO, "M", "L"), ArtPick(ArtKind.POSTER, "P")),
            arabicArt.looks(arabic = false, plainOnly = true, more = listOf("M", "S")),
        )
    }

    @Test fun `a chosen look is kept on the TV and read back the same`() {
        val pick = ArtPick(ArtKind.LOGO, "https://image.tmdb.org/t/p/w780/a.jpg", "https://image.tmdb.org/t/p/w300/l.png")
        assertEquals(pick, ArtPick.fromKey(pick.key))
        assertEquals(ArtPick(ArtKind.POSTER, ""), ArtPick.fromKey(ArtPick(ArtKind.POSTER, "").key))
        assertNull(ArtPick.fromKey("not a look"))
        assertNull(ArtPick.fromKey("SOMETHING|a|b"))
    }

    @Test fun `a page's logo is the bigger copy, the Arabic one first in Arabic`() {
        val a = CardArt(logo = "https://image.tmdb.org/t/p/w300/en.png", logoAr = "https://image.tmdb.org/t/p/w300/ar.png")
        assertEquals("https://image.tmdb.org/t/p/w500/ar.png", a.bigLogo(arabic = true))
        assertEquals("https://image.tmdb.org/t/p/w500/en.png", a.bigLogo(arabic = false))
        assertEquals("https://image.tmdb.org/t/p/w500/en.png", CardArt(logo = "https://image.tmdb.org/t/p/w300/en.png").bigLogo(arabic = true))
        assertEquals("", CardArt().bigLogo(arabic = false))
    }
}
