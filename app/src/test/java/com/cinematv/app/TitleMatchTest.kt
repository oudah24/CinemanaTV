package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.finishedPhrases
import com.cinematv.app.data.repo.sameTitleElsewhere
import com.cinematv.app.data.repo.standInTargets
import com.cinematv.app.data.repo.withoutShortWords
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Titles matched by their names (the owner's TV, 25 Dec): the entry that opens for one Cinemana answers with nothing,
 * a last word still being typed, and a dubbed copy known by Cinemana's own category.
 */
class TitleMatchTest {
    private val dubbedCategory = JsonParser.parseString(
        """[{"nb":"77","en_title":"Arabic dubbed","ar_title":"مدبلج"},{"nb":"5","en_title":"Adventure","ar_title":"مغامرة"}]""",
    )
    private val adventure = JsonParser.parseString("""[{"nb":"5","en_title":"Adventure","ar_title":"مغامرة"}]""")

    private fun title(
        id: String, name: String, year: String?, series: Boolean = true, lang: String? = null, views: String? = null,
        categories: JsonElement? = null, ar: String? = null, kindSaid: Boolean = true,
    ) = Video(
        nb = id, enTitle = name, arTitle = ar, year = year, kind = if (!kindSaid) null else if (series) "2" else "1",
        languageNb = lang, views = views, categories = categories,
    )

    /** Kristen Schaal's page names an entry of The Last Man on Earth that comes back empty: the show's other entry opens. */
    @Test fun aDeadEntryOpensAsTheSameShowsOtherEntry() {
        val dead = title("1001", "The Last Man on Earth", "2015")
        val found = listOf(
            dead,                                                                        // itself
            title("2001", "The Last Man on Earth", "1964", series = false),             // the 1964 film
            title("2101", "The Last Man on Earth", "2015", series = false),             // a film of that name and year
            title("3001", "Y: The Last Man", "2021"),                                   // another show
            title("4001", "The Last Man on Earth", "2015", lang = "9", views = "900", ar = "آخر رجل على الأرض مدبلج"),
            title("5001", "The Last Man on Earth", "2015", lang = "7", views = "50"),   // the show's other entry
        )
        // the original's audio first (the dubbed copy only after it, however watched)
        assertEquals(listOf("5001", "4001"), sameTitleElsewhere(dead, found).map { it.id })
    }

    /**
     * The same, where the person's list doesn't say whether it's a show (build 197 searched films for it, found the
     * 1964 film, and rightly didn't open it, 25 Dec): its year decides.
     */
    @Test fun withNoKindSaidTheYearDecides() {
        val dead = title("1101", "The Last Man on Earth", "2015", kindSaid = false)
        val found = listOf(
            title("2001", "The Last Man on Earth", "1964", series = false),
            title("5001", "The Last Man on Earth", "2015"),
            title("3001", "Y: The Last Man", "2021"),
        )
        assertEquals(listOf("5001"), sameTitleElsewhere(dead, found).map { it.id })
        // no year either: nothing to tell the show from the film by, so neither opens
        assertTrue(sameTitleElsewhere(title("1102", "The Last Man on Earth", null, kindSaid = false), found).isEmpty())
    }

    @Test fun aDubbedEntryOpensAsTheDubbedCopy() {
        val dead = title("1002", "Gravity Falls", "2012", lang = "9", categories = dubbedCategory)
        val found = listOf(
            title("2002", "Gravity Falls", "2012", lang = "7"),
            title("3002", "Gravity Falls", "2012", lang = "9", categories = dubbedCategory),
        )
        assertEquals(listOf("3002"), sameTitleElsewhere(dead, found).map { it.id })
    }

    @Test fun anotherYearIsAnotherTitle() {
        val dead = title("1003", "The Office", "2005")
        assertTrue(sameTitleElsewhere(dead, listOf(title("2003", "The Office", "2001"))).isEmpty())
        // a year missing on either side doesn't rule it out
        assertEquals(listOf("2004"), sameTitleElsewhere(dead, listOf(title("2004", "The Office", null))).map { it.id })
    }

    /**
     * Kristen Schaal's page listed an episode of The Last Man on Earth (24169, "ep"), and the copy search found was an
     * episode too (24165, "ep"): build 200's page said so, 25 Dec. An episode stands in by its show: first the dead
     * one's own, then the copy's.
     */
    @Test fun anEpisodeOpensAsItsShow() {
        val dead = title("24169", "The Last Man on Earth", "2015").copy(rootSeries = "24100")
        val found = listOf(
            title("90906", "The Last Man on Earth", "1964", series = false),
            title("24165", "The Last Man on Earth", "2015", lang = "7").copy(rootSeries = "24200"),
        )
        val copies = sameTitleElsewhere(dead, found)
        assertEquals(listOf("24165"), copies.map { it.id })
        assertEquals(listOf("24100", "24165", "24200"), standInTargets(dead, copies))
        // a show (no episode) stands in as itself; the dead entry is never opened again
        assertEquals(listOf("5001"), standInTargets(title("1001", "X", "2015"), listOf(title("5001", "X", "2015"), title("1001", "X", "2015"))))
    }

    /** A show's year may be its first season's or its last: within 3 years. A film's within 1. */
    @Test fun aShowsYearMayDifferALittle() {
        val dead = title("1201", "The Last Man on Earth", "2016")
        assertEquals(listOf("5001"), sameTitleElsewhere(dead, listOf(title("5001", "The Last Man on Earth", "2015"))).map { it.id })
        val film = title("1202", "Heat", "1995", series = false)
        assertTrue(sameTitleElsewhere(film, listOf(title("5002", "Heat", "1993", series = false))).isEmpty())
        assertEquals(listOf("5003"), sameTitleElsewhere(film, listOf(title("5003", "Heat", "1996", series = false))).map { it.id })
        // the nearest year first
        val two = listOf(title("5004", "The Last Man on Earth", "2018"), title("5005", "The Last Man on Earth", "2015"))
        assertEquals(listOf("5005", "5004"), sameTitleElsewhere(dead, two).map { it.id })
    }

    /** Cinemana's search for shows didn't take a short word: it's asked without them too. */
    @Test fun shortWordsLeftOut() {
        assertEquals("the last man earth", withoutShortWords(listOf("the", "last", "man", "on", "earth")))
        assertEquals("game thrones", withoutShortWords(listOf("game", "of", "thrones")))
        // the last word stays (an unfinished one is finished instead), and nothing to leave out: nothing asked
        assertEquals(null, withoutShortWords(listOf("the", "last", "ma")))
        assertEquals(null, withoutShortWords(listOf("the", "office")))
    }

    /** "the last ma" found films and no show; the word finished by a film's name ("man") finds the shows. */
    @Test fun anUnfinishedWordIsFinishedByTheTitlesFound() {
        val titles = listOf("The Last Man on Earth", "The Last Black Man in San Francisco", "Grounded II: Making The Last of Us Part II")
        assertEquals(listOf("the last man"), finishedPhrases(listOf("the", "last", "ma"), titles))
        // a whole word already: nothing to finish
        assertTrue(finishedPhrases(listOf("the", "last", "man"), titles).isEmpty())
        // one word: the search already took it as it is
        assertTrue(finishedPhrases(listOf("ma"), titles).isEmpty())
    }

    /** Cinemana's own category says it, where the name doesn't. */
    @Test fun cinemanasCategorySaysDubbed() {
        assertTrue(title("9001", "Gravity Falls", "2012", categories = dubbedCategory).saysDubbed)
        assertFalse(title("9002", "Gravity Falls", "2012", categories = adventure).saysDubbed)
        assertTrue(title("9003", "Steps DUBBED", "2020").saysDubbed)
    }
}
