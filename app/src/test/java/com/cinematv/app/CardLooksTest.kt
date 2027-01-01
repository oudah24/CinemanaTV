package com.cinematv.app

import com.cinematv.app.data.repo.ART_VERSION
import com.cinematv.app.data.repo.CardArt
import com.cinematv.app.data.repo.Pic
import com.cinematv.app.data.repo.artFromRow
import com.cinematv.app.data.repo.artRow
import com.cinematv.app.data.repo.backgroundsFrom
import com.cinematv.app.data.repo.keptArtFresh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A card's look as the small database keeps it, when a kept one is looked up again, and a title's backgrounds' order. */
class CardLooksTest {
    private val art = CardArt(
        titled = "https://image.tmdb.org/t/p/w780/a.jpg", logo = "https://image.tmdb.org/t/p/w300/l.png",
        poster = "https://other.example/p.jpg", name = "The Message", nameAr = "الرسالة", at = 5,
    )

    @Test fun `a card's look is kept as before 1_65, and read back the same`() {
        val row = artRow(art)
        assertEquals("""["w780\/a.jpg","","","w300\/l.png","","https:\/\/other.example\/p.jpg","The Message","الرسالة",$ART_VERSION]""", row)
        val (back, version) = artFromRow(row, at = 5)!!
        assertEquals(ART_VERSION, version)
        assertEquals(listOf(art.titled, art.titledAr, art.scene, art.logo, art.logoAr, art.poster, art.name, art.nameAr, art.at),
            listOf(back.titled, back.titledAr, back.scene, back.logo, back.logoAr, back.poster, back.name, back.nameAr, back.at))
    }

    @Test fun `a look kept by an early version reads as version 1, an unreadable one not at all`() {
        assertEquals(1, artFromRow("""["","","s.jpg","","","","X",""]""", 0)!!.second)
        assertEquals("https://image.tmdb.org/t/p/s.jpg", artFromRow("""["","","s.jpg","","","","X",""]""", 0)!!.first.scene)
        assertNull(artFromRow("not a list", 0))
    }

    @Test fun `a kept look is looked up again after a month, a title with no wide picture after three days (1.67; a week, or a month with a poster, before)`() {
        val day = 24 * 3600_000L
        val now = 100 * day
        assertTrue(keptArtFresh(CardArt(scene = "s", at = now - 30 * day + 1), ART_VERSION, now))
        assertFalse(keptArtFresh(CardArt(scene = "s", at = now - 30 * day), ART_VERSION, now))
        assertTrue(keptArtFresh(CardArt(at = now - 3 * day + 1), ART_VERSION, now))
        assertFalse(keptArtFresh(CardArt(at = now - 3 * day), ART_VERSION, now))
    }

    @Test fun `an older version's look with nothing wide is looked for again at once (it finds more now)`() {
        val now = 100L
        assertFalse(keptArtFresh(CardArt(at = now), ART_VERSION - 1, now))
        assertFalse(keptArtFresh(CardArt(poster = "p", at = now), ART_VERSION - 1, now))
        assertTrue(keptArtFresh(CardArt(titled = "t", at = now), ART_VERSION - 1, now))
    }

    @Test fun `backgrounds - TMDB's plain ones first, TVmaze's when they're few, written ones only when there's nothing else`() {
        fun tmdb(url: String, width: Int, writing: Boolean = false) = Pic(url, width, writing)
        assertEquals(listOf("a", "b", "c"), backgroundsFrom(listOf(tmdb("b", 1280), tmdb("a", 3840), tmdb("c", 1280), tmdb("w", 3840, true)), listOf(Pic("m", 9000))))
        assertEquals(listOf("a", "m2", "m1"), backgroundsFrom(listOf(tmdb("a", 1920), tmdb("w", 3840, true)), listOf(Pic("m1", 1000), Pic("m2", 2000))))
        assertEquals(listOf("a", "b", "m"), backgroundsFrom(listOf(tmdb("a", 1920), tmdb("b", 1280)), listOf(Pic("m", 1000))))
        assertEquals(listOf("w"), backgroundsFrom(listOf(tmdb("w", 3840, true)), null))
        assertEquals(listOf("m"), backgroundsFrom(null, listOf(Pic("m", 1000))))
        assertEquals(emptyList<String>(), backgroundsFrom(null, null))
        assertEquals(10, backgroundsFrom((1..12).map { tmdb("p$it", 2000 + it) }, null).size)
        assertEquals(listOf("a"), backgroundsFrom(listOf(tmdb("a", 2000), tmdb("a", 1000)), null))
    }
}
