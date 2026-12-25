package com.cinematv.app

import com.cinematv.app.data.model.Person
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.episodeName
import com.cinematv.app.data.repo.episodePicture
import com.cinematv.app.data.repo.joinSplitNames
import com.cinematv.app.data.repo.personKey
import com.cinematv.app.data.repo.sharedPictures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** People's names across sites (#241), and the names and pictures episodes show. */
class NamesTest {

    @Test fun `a person's name matches across sites - accents, order and long vowels don't matter`() {
        assertEquals(personKey("Ryûnosuke Kamiki"), personKey("Kamiki Ryuunosuke"))
        assertEquals(personKey("Ōtomo Katsuhiro"), personKey("Katsuhiro Ootomo"))
        assertEquals(personKey("Takashi Imanishi"), personKey("IMANISHI, Takashi"))
        assertNotEquals(personKey("Takashi Imanishi"), personKey("Takeshi Imanishi"))
    }

    @Test fun `one person listed in two halves is one person, with the name TMDB lists, where the first half was`() {
        val people = listOf(
            Person("1", "Imanishi", "Director", "photo-1"),
            Person("2", "Takashi", "Director", null),
            Person("3", "Someone Else", "Actor", "photo-3"),
        )
        val joined = joinSplitNames(people, mapOf(personKey("Takashi Imanishi") to "Takashi Imanishi"))
        assertEquals(listOf("Takashi Imanishi", "Someone Else"), joined.map { it.name })
        // the half with a photo is kept
        assertEquals("photo-1", joined[0].image)
    }

    @Test fun `two halves side by side sharing a photo nobody else has are one person (TMDB not knowing them)`() {
        val people = listOf(
            Person("1", "Yasuhiko", "Director", "shared"),
            Person("2", "Yoshikazu", "Director", "shared"),
            Person("3", "Ann", "Actor", "own"),
        )
        assertEquals(listOf("Yasuhiko Yoshikazu", "Ann"), joinSplitNames(people, null).map { it.name })
    }

    @Test fun `names are not joined across roles, with full names, or by a photo three people share`() {
        val roles = listOf(Person("1", "Imanishi", "Director", "p"), Person("2", "Takashi", "Actor", "p"))
        assertEquals(listOf("Imanishi", "Takashi"), joinSplitNames(roles, mapOf(personKey("Takashi Imanishi") to "Takashi Imanishi")).map { it.name })
        val full = listOf(Person("1", "Anthony Quinn", "Actor", "p"), Person("2", "Irene Papas", "Actor", "p"))
        assertEquals(listOf("Anthony Quinn", "Irene Papas"), joinSplitNames(full, null).map { it.name })
        val three = listOf(Person("1", "A", "Actor", "same"), Person("2", "B", "Actor", "same"), Person("3", "C", "Actor", "same"))
        assertEquals(listOf("A", "B", "C"), joinSplitNames(three, null).map { it.name })
    }

    @Test fun `an episode's name - Cinemana's real one, else TVmaze's - never a bare number`() {
        assertEquals("The Return", episodeName("Episode 5", "The Return", preferArabic = false))
        assertEquals("The Return", episodeName("الحلقة 5", "The Return", preferArabic = true))
        assertEquals("The Return", episodeName("Pilot", "The Return", preferArabic = false))
        assertEquals("Pilot", episodeName("Pilot", "The Return", preferArabic = true))
        assertEquals("Pilot", episodeName(" Pilot ", null, preferArabic = false))
        assertNull(episodeName("Ep. 12", null, preferArabic = false))
        assertNull(episodeName(null, null, preferArabic = true))
    }

    @Test fun `an episode's picture - its still, else its own picture when no other episode or the show uses it`() {
        val show = Video(nb = "show", imgObjUrl = "show.jpg")
        val eps = listOf(
            Video(nb = "1", imgMediumThumbObjUrl = "same.jpg"),
            Video(nb = "2", imgMediumThumbObjUrl = "same.jpg"),
            Video(nb = "3", imgMediumThumbObjUrl = "own.jpg"),
            Video(nb = "4", imgMediumThumbObjUrl = "show.jpg"),
        )
        val shared = sharedPictures(show, eps)
        assertEquals(setOf("same.jpg", "show.jpg"), shared)
        assertNull(episodePicture(eps[0], null, shared))
        assertEquals("own.jpg", episodePicture(eps[2], null, shared))
        assertNull(episodePicture(eps[3], null, shared))
        assertEquals("still.jpg", episodePicture(eps[0], "still.jpg", shared))
    }

    @Test fun `a person's page tries Cinemana's photos, then the ones the card had`() {
        val page = com.cinematv.app.data.model.StaffPage(imgMediumThumbObjUrl = "https://c/m.jpg", imgObjUrl = "")
        assertEquals(listOf("https://c/m.jpg", "https://t/p.jpg"),
            com.cinematv.app.ui.screens.personPhotos(page, listOf("https://t/p.jpg")))
        assertEquals(listOf("https://c/m.jpg", "https://t/p.jpg"),                   // each once
            com.cinematv.app.ui.screens.personPhotos(page, listOf("https://c/m.jpg", "https://t/p.jpg")))
        // Cinemana has none (Ahmed Zaki, 25 Dec): the card's
        assertEquals(listOf("https://t/p.jpg"), com.cinematv.app.ui.screens.personPhotos(com.cinematv.app.data.model.StaffPage(), listOf("https://t/p.jpg", " ")))
        assertEquals(listOf("https://t/p.jpg"), com.cinematv.app.ui.screens.personPhotos(null, listOf("https://t/p.jpg")))
    }

    @Test fun `a person's photos reach the page whole, spaces and all`() {
        val photos = listOf("https://c/a b.jpg", "//cdn/x.jpg", " ", "https://t/p.jpg")
        assertEquals(listOf("https://c/a b.jpg", "//cdn/x.jpg", "https://t/p.jpg"), Routes.photosFrom(Routes.photosArg(photos)))
        assertEquals(null, Routes.photosArg(listOf("", " ")))                  // none: no photos in the address
        assertEquals(emptyList<String>(), Routes.photosFrom(null))
    }
}
