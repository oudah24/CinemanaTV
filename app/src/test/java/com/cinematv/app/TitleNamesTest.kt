package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.arabicName
import com.cinematv.app.data.repo.arabicPlain
import com.cinematv.app.data.repo.arabicTitle
import com.cinematv.app.data.repo.collectionName
import com.cinematv.app.data.repo.imdbOf
import com.cinematv.app.data.repo.latinName
import com.cinematv.app.data.repo.partName
import com.cinematv.app.data.repo.personKey
import com.cinematv.app.data.repo.plainName
import com.cinematv.app.data.repo.showOf
import com.cinematv.app.data.repo.squeezed
import com.cinematv.app.data.repo.yearFits
import com.cinematv.app.data.repo.yearOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Names as TMDB matching compares them (until 1.65 private parts of Backdrops, tested only through whole lookups). */
class TitleNamesTest {
    @Test fun `a name is Latin or Arabic by its letters`() {
        assertTrue(latinName("Frieren"))
        assertTrue(latinName("Pokémon"))                     // accents are Latin
        assertFalse(latinName("فريرن"))
        assertFalse(latinName("2024"))                       // no letters at all
        assertTrue(arabicName("الرسالة"))
        assertFalse(arabicName("The Message"))
    }

    @Test fun `Arabic names are evened out - short vowels, alifs, ta marbuta, digits, spaces`() {
        assertEquals(arabicPlain("اسمك"), arabicPlain("أسمك"))
        assertEquals("الرساله", arabicPlain("الرِّسالة"))
        assertEquals("2024", arabicPlain("٢٠٢٤"))
        assertEquals("مدرسه الحب", arabicPlain("مدرسة  الحب!"))
        assertEquals("علي", arabicPlain("على"))
    }

    @Test fun `Latin names become plain words, or squeezed letters`() {
        assertEquals("frieren beyond journeys end", plainName("Frieren: Beyond Journey's End"))
        assertEquals("mugenresshahen", squeezed("Mugen Ressha-hen"))
        assertEquals("pokemon", squeezed("Pokémon"))
    }

    @Test fun `Cinemana's Arabic name loses dubbed and subtitled words, and needs Arabic letters`() {
        assertEquals("اسمك", arabicTitle(Video(arTitle = "اسمك مدبلج")))
        assertEquals("الرسالة", arabicTitle(Video(arTitle = "\u200Fالرسالة (مترجم)")))
        assertNull(arabicTitle(Video(arTitle = "Your Name")))
        assertNull(arabicTitle(Video()))
    }

    @Test fun `a show's first year may be up to 15 years before Cinemana's, a film's one year either side`() {
        fun show(date: String) = JSONObject().put("first_air_date", date)
        fun film(date: String) = JSONObject().put("release_date", date)
        assertEquals(2004, yearOf(show("2004-09-22"), true))
        assertTrue(yearFits(show("1995-01-01"), 2010, true))
        assertFalse(yearFits(show("1994-12-31"), 2010, true))
        assertTrue(yearFits(show("2011-01-01"), 2010, true))
        assertFalse(yearFits(show("2012-01-01"), 2010, true))
        assertTrue(yearFits(film("2009-03-01"), 2010, false))
        assertFalse(yearFits(film("2008-03-01"), 2010, false))
        assertFalse(yearFits(film(""), 2010, false))
    }

    @Test fun `a collection's name and its films' names as episodes`() {
        assertEquals("Mobile Suit Gundam: The Origin", collectionName(JSONObject().put("name", "Mobile Suit Gundam: The Origin Collection")))
        assertEquals("Artesia's Sorrow", partName("Mobile Suit Gundam: The Origin II - Artesia's Sorrow", "Mobile Suit Gundam: The Origin"))
        assertEquals("Other Film", partName("Other Film", "Mobile Suit Gundam: The Origin"))
    }

    @Test fun `IMDb ids, and an episode's show from TMDB's find answer`() {
        assertEquals("tt0074896", imdbOf(Video(imdbUrlRef = "https://www.imdb.com/title/tt0074896/")))
        assertNull(imdbOf(Video(imdbUrlRef = "https://example.com/")))
        assertEquals(1399, showOf(JSONObject("""{"tv_episode_results":[{"show_id":1399}]}""")))
        assertNull(showOf(JSONObject("""{"movie_results":[]}""")))
    }

    @Test fun `a person's name matches in any order, without accents, a long vowel once`() {
        assertEquals(personKey("Kamiki Ryuunosuke"), personKey("Ryûnosuke Kamiki"))
    }
}
