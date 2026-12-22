package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.model.roleLabel
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app reads from Cinemana's titles, which aren't always tidy ([Video]). */
class VideoTest {
    private fun json(s: String) = JsonParser.parseString(s)

    @Test fun `the cast - Cinemana's stand-ins for missing names are left out, role codes become words, no doubles`() {
        val v = Video(
            actorsInfo = json(
                """[{"nb":"1","name":"Anthony Quinn","role":"2"},{"nb":"2","name":"Several Actors"},{"nb":"3","name":"Unknown"},
                   {"nb":"4","name":"Moustapha Akkad","role":"1"},{"nb":"1","name":"Anthony Quinn"},{"nb":"5","name":"غير معروف"}]"""
            ),
            directorsInfo = json("""[{"nb":"9","name":"Someone","staff_img":"https://x/9.jpg"},{"nb":"8","name":"Several Directors"}]"""),
        )
        assertEquals(listOf("Anthony Quinn" to "Actor", "Moustapha Akkad" to "Director", "Someone" to "Director"), v.cast.map { it.name to it.role })
        assertEquals(listOf("Anthony Quinn"), v.actors)
        assertEquals("https://x/9.jpg", v.directors.last().image)
        // not a list (Cinemana sends {} at times): no one
        assertTrue(Video(actorsInfo = json("{}")).cast.isEmpty())
    }

    @Test fun `staff role codes and words`() {
        assertEquals("Director", roleLabel("1"))
        assertEquals("Actor", roleLabel("2"))
        assertEquals("Actor", roleLabel("actress"))
        assertEquals("Writer", roleLabel("WRITER"))
        assertEquals("Producer", roleLabel("producer"))
        assertNull(roleLabel("13"))
        assertNull(roleLabel(" "))
        assertNull(roleLabel(null))
    }

    @Test fun `subtitles - the kind from the file when not given, files without an address left out`() {
        val v = Video(
            translations = json(
                """[{"name":"Arabic","type":"ar","file":"https://x/a.srt"},{"file":"https://x/b.vtt","extention":"VTT"},{"name":"no file"}]"""
            )
        )
        val subs = v.subtitles
        assertEquals(2, subs.size)
        assertEquals("srt", subs[0].extension)
        assertTrue(subs[0].isArabic)
        assertEquals("vtt", subs[1].extension)
        assertEquals("Subtitle · VTT", subs[1].label)
        assertFalse(subs[1].isArabic)
    }

    @Test fun `intro times - numbers or text, whole seconds, a range that ends before it starts is dropped`() {
        val v = Video(introSkipping = json("""[{"start":"10","end":"95.5"},{"start":50,"end":30},{"start":"x","end":"9"},{"start":120,"end":200}]"""))
        assertEquals(listOf(10L..95L, 120L..200L), v.introScenes)
        assertTrue(Video(introSkipping = json("{}")).introScenes.isEmpty())
    }

    @Test fun `scenes marked as unsuitable for families are pairs of start and end lists, never intros`() {
        val v = Video(skippingDurations = json("""{"start":["100","300"],"end":["120"]}"""), introSkipping = null)
        assertEquals(listOf(100L..120L), v.markedScenes)
        assertTrue(v.introScenes.isEmpty())
        // an empty list instead of an object (as Cinemana sends it): none
        assertTrue(Video(skippingDurations = json("[]")).markedScenes.isEmpty())
    }

    @Test fun `length as HH-MM-SS or seconds`() {
        assertEquals(5415L, Video(duration = "01:30:15").durationSeconds)
        assertEquals(65L, Video(duration = "1:05").durationSeconds)
        assertEquals(95L, Video(duration = "95").durationSeconds)
        assertEquals(0L, Video(duration = "").durationSeconds)
        assertEquals(0L, Video().durationSeconds)
    }

    @Test fun `age ratings - only real ones (Cinemana's rating field may hold a bare 1)`() {
        assertEquals("PG-13", Video(filmRating = "PG-13").ageRating)
        assertEquals("TV-MA", Video(seriesRating = "TV-MA").ageRating)
        assertEquals("+13", Video(filmRating = "+13").ageRating)
        assertEquals("18+", Video(filmRating = "18+").ageRating)
        assertNull(Video(filmRating = "1").ageRating)
        assertNull(Video(filmRating = "0").ageRating)
        assertNull(Video(filmRating = "7.5").ageRating)
    }

    @Test fun `episodes and the show they belong to`() {
        val film = Video(nb = "5", rootSeries = "0", episodeNummer = "0")
        assertFalse(film.isEpisode)
        assertEquals("5", film.showId)
        val episode = Video(nb = "7", rootSeries = "5", season = "2", episodeNummer = "3")
        assertTrue(episode.isEpisode)
        assertEquals("5", episode.showId)
        assertEquals(2, episode.seasonNo)
        assertEquals(3, episode.episodeNo)
        assertTrue(Video(nb = "8", episodeNummer = "4").isEpisode)
    }

    @Test fun `in Arabic - Arabic audio, or a copy whose name says it's dubbed`() {
        assertTrue(Video(languageNb = "9").isArabicAudio)
        assertTrue(Video(enTitle = "Toy Story DUBBED", languageNb = "7").isArabicAudio)
        assertTrue(Video(arTitle = "حكاية لعبة مدبلج").saysDubbed)
        assertFalse(Video(enTitle = "Toy Story", languageNb = "7").isArabicAudio)
    }

    @Test fun `a title's name - its own (the collection name only when it has none), Arabic first when asked`() {
        val v = Video(enTitle = "The Message", arTitle = "الرسالة", customEnTitle = "Collection")
        assertEquals("The Message", v.title())
        assertEquals("الرسالة", v.title(preferArabic = true))
        assertEquals("Collection", Video(enTitle = " ", customEnTitle = "Collection").title())
        assertEquals("الرسالة", Video(arTitle = "الرسالة").title())
    }

    @Test fun `genres without Cinemana's uncategorized`() {
        val v = Video(categories = json("""[{"nb":"1","en_title":"Drama","ar_title":"دراما"},{"nb":"2","en_title":"Uncategorized","ar_title":"غير مصنف"}]"""))
        assertEquals(listOf("Drama"), v.genres)
        assertEquals(listOf("1"), v.genreIds)
    }
}
