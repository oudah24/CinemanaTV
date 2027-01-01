package com.cinematv.app

import com.cinematv.app.PictureLookupTest.FakeTmdb
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.ART_VERSION
import com.cinematv.app.data.repo.ArtKind
import com.cinematv.app.data.repo.ArtPick
import com.cinematv.app.data.repo.Backdrops
import com.cinematv.app.data.repo.CardArt
import com.cinematv.app.data.repo.EpisodeTitles
import com.cinematv.app.data.repo.Writing
import com.cinematv.app.data.repo.artFromRow
import com.cinematv.app.data.repo.artRow
import com.cinematv.app.data.repo.bestStill
import com.cinematv.app.data.repo.keptArtFresh
import com.cinematv.app.data.repo.namesSame
import com.cinematv.app.data.repo.sparePictures
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A card gets a wide picture wherever the app can find one for the same title (1.67: four anime the owner found as
 * posters though their pages had backgrounds or episode stills): shows found by a shortened Japanese name, TVmaze's
 * backgrounds, an early episode's still, pictures the title's page finds later, and cards kept without one before.
 * TMDB and TVmaze are stand-ins: nothing goes out.
 */
class ArtworkCoverageTest {
    private val w780 = "https://image.tmdb.org/t/p/w780"
    private val static = "https://static.tvmaze.com/uploads/images/original_untouched"

    private fun backdrops(fake: FakeTmdb) = Backdrops(fake.client, null, EpisodeTitles(fake.client, null), tmdbKey = "test-key")

    private fun anime(id: String, name: String) = Video(nb = id, enTitle = name, year = "2026", kind = "2")

    private val saint = anime("9001", "Tensei Shita Daiseijo")

    private val noResults = """{"results":[],"total_results":0}"""
    private val saintOnTvmaze = """{"id":94415,"name":"A Tale of the Secret Saint","premiered":"2026-10-03","language":"Japanese","externals":{"imdb":null,"thetvdb":null},
        "_embedded":{"akas":[{"name":"Tensei Shita Daiseijo wa, Seijo de Aru Koto wo Hitakakusu"}]}}"""
    private val saintImages = """[{"type":"poster","resolutions":{"original":{"url":"$static/1/p.jpg","width":1000,"height":1500}}},
        {"type":"background","resolutions":{"original":{"url":"$static/1/big.jpg","width":3840,"height":2160}}},
        {"type":"background","resolutions":{"original":{"url":"$static/1/bg.jpg","width":1920,"height":1080}}}]"""

    /** TVmaze knows the show; TMDB doesn't. */
    private fun tvmazeOnly(show: String = saintOnTvmaze, images: String = saintImages, episodes: String = "[]") = FakeTmdb { ask ->
        when {
            ask.path == "/singlesearch/shows" || ask.path == "/shows/94415" -> show
            ask.path == "/shows/94415/images" -> images
            ask.path == "/shows/94415/episodes" -> episodes
            ask.path.startsWith("/3/search/") -> noResults
            else -> null
        }
    }

    private fun waitFor(what: String, done: () -> Boolean) = runBlocking {
        try { withTimeout(10_000) { while (!done()) delay(20) } } catch (e: kotlinx.coroutines.TimeoutCancellationException) { throw AssertionError("never came: $what") }
    }

    // --- names

    @Test fun `a shortened Japanese name is the long one it begins`() {
        assertTrue(namesSame("Kashita Maryoku", "Kashita Maryoku wa Ribo Barai de Kyousei Choushuu", japanese = true))
        assertTrue(namesSame("Tensei Shita Daiseijo", "Tensei Shita Daiseijo wa, Seijo de Aru Koto wo Hitakakusu", japanese = true))
        assertTrue(namesSame("Majutsu wo Kiwamete Tabi ni Deta Tensei Elf", "Majutsu o Kiwamete Tabi ni Deta Tensei Elf, Moteamashita Jumyō de…", japanese = true))
        assertTrue(namesSame("Tsuihou Sareta Tensei Juukishi", "Tsuihô Sareta Tensei Jûkishi wa Gêmu Chishiki de Musô Suru", japanese = true))
    }

    @Test fun `a name that only begins another title's isn't that title`() {
        assertFalse(namesSame("The Walking Dead", "The Walking Dead: Dead City", japanese = false))
        assertFalse(namesSame("Naruto", "Naruto Shippuuden", japanese = true))
        assertFalse(namesSame("Tensei Shita Daiseijo", "Tensei Shita Daiseijosama", japanese = true))
        assertFalse(namesSame("", "", japanese = true))
    }

    private fun result(id: Int, lang: String = "ja") =
        """{"id":$id,"name":"Magic Repo Man","original_name":"貸した魔力","original_language":"$lang","first_air_date":"2026-10-04"}"""

    private fun titles(vararg t: String) = """{"results":[${t.joinToString(",") { "{\"title\":\"$it\"}" }}]}"""

    @Test fun `TMDB - a show known by the long name is found by its beginning, never when two are`() {
        fun fake(vararg ids: Int) = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/tv" -> """{"results":[${ids.joinToString(",") { result(it) }}],"total_results":${ids.size}}"""
                ask.path.endsWith("/alternative_titles") -> titles("Kashita Maryoku wa Ribo Barai de Kyousei Choushuu")
                ask.path.startsWith("/3/search/") -> noResults
                ask.path.startsWith("/3/tv/333622") -> """{"id":333622,"name":"Magic Repo Man","images":{"backdrops":[{"width":1920,"height":1080,"iso_639_1":null,"file_path":"/w.jpg"}]}}"""
                else -> null
            }
        }
        val v = anime("9002", "Kashita Maryoku")
        val one = backdrops(fake(333622))
        val art = runBlocking { one.cards.cardArt(v) }!!
        assertEquals("$w780/w.jpg", art.scene)
        assertEquals("Magic Repo Man", art.name)
        assertFalse(runBlocking { backdrops(fake(333622, 7)).cards.cardArt(v) }!!.hasWide)
    }

    // --- other places

    @Test fun `not on TMDB - TVmaze's background, without its page being opened`() {
        val b = backdrops(tvmazeOnly())
        assertFalse("the card shows at once, with what there is", runBlocking { b.cards.cardArt(saint) }!!.hasWide)
        waitFor("TVmaze's background") { b.cards.cachedArt(saint)!!.hasWide }
        val art = b.cards.cachedArt(saint)!!
        // the smaller file first, no poster among them; its name there, so the text reader knows its title
        assertEquals(listOf("$static/1/bg.jpg", "$static/1/big.jpg"), art.spare)
        assertEquals("A Tale of the Secret Saint", art.name)
    }

    @Test fun `no background anywhere - an early episode's still, never a later one's or a small one`() {
        val episodes = """[{"season":1,"number":1,"image":{"medium":"https://static.tvmaze.com/uploads/images/medium_landscape/1/s.jpg"}},
            {"season":1,"number":2,"image":{"original":"$static/2/e2.jpg"}},{"season":1,"number":12,"image":{"original":"$static/2/e12.jpg"}}]"""
        val b = backdrops(tvmazeOnly(images = "[]", episodes = episodes))
        runBlocking { b.cards.cardArt(saint) }
        waitFor("the still") { b.cards.cachedArt(saint)!!.hasWide }
        assertEquals(listOf("$static/2/e2.jpg"), b.cards.cachedArt(saint)!!.spare)
    }

    @Test fun `another show TVmaze brings up is never used`() {
        val other = """{"id":94415,"name":"Another Saint","premiered":"2026-01-01","language":"Japanese","externals":{"imdb":"tt7777777"},"_embedded":{"akas":[]}}"""
        val fake = tvmazeOnly(show = other)
        val b = backdrops(fake)
        runBlocking { b.cards.cardArt(saint) }
        waitFor("the question which show it is") { synchronized(fake.asked) { fake.asked.any { it.path == "/shows/94415" } } }
        runBlocking { delay(300) }
        assertFalse(b.cards.cachedArt(saint)!!.hasWide)
    }

    @Test fun `a film never gets a still, and TVmaze isn't asked for pictures`() {
        val fake = tvmazeOnly()
        val b = backdrops(fake)
        runBlocking { b.cards.cardArt(Video(nb = "9003", enTitle = "Some Film", year = "2026", kind = "1")); delay(300) }
        // (finding out which title it is may ask TVmaze's search, as before: never its pictures or episodes)
        assertFalse(fake.asked.any { it.path.startsWith("/shows/") || "/season/" in it.path })
        assertFalse(b.cards.cachedArtOf("9003")!!.hasWide)
    }

    // --- later finds, and cards kept from before

    /** TMDB knows the show with a poster only for its card; its page's question finds a picture once [there]. */
    private class Later { @Volatile var there = false }

    private fun poster(later: Later) = FakeTmdb { ask ->
        when (ask.path) {
            "/3/search/tv" -> """{"results":[{"id":5,"name":"Tensei Shita Daiseijo","original_name":"x","original_language":"ja","first_air_date":"2026-10-03"}],"total_results":1}"""
            "/3/tv/5" -> """{"id":5,"name":"The Saint","images":{"posters":[{"width":1000,"height":1500,"iso_639_1":"en","file_path":"/p.jpg"}]}}"""
            "/3/tv/5/images" -> if (later.there) """{"backdrops":[{"width":1920,"height":1080,"iso_639_1":null,"file_path":"/late.jpg"}]}""" else """{"backdrops":[]}"""
            else -> null
        }
    }

    @Test fun `a picture the title's page finds later reaches its card, and a look chosen by hand stays`() {
        val later = Later()
        val b = backdrops(poster(later))
        val chosen = ArtPick(ArtKind.POSTER, "https://image.tmdb.org/t/p/w342/p.jpg").key
        b.cards.chooseLook(saint.showId, chosen)
        assertFalse(runBlocking { b.cards.cardArt(saint) }!!.hasWide)
        later.there = true
        assertEquals(1, runBlocking { b.backgrounds.forTitle(saint, true) }.size)
        waitFor("the page's picture on the card") { b.cards.cachedArt(saint)!!.scene.isNotEmpty() }
        val art = b.cards.cachedArt(saint)!!
        assertEquals("$w780/late.jpg", art.scene)
        assertEquals("its poster and name are kept", "The Saint", art.name)
        assertTrue(art.poster.isNotEmpty())
        assertEquals(chosen, b.cards.chosenLook(saint.showId))
    }

    @Test fun `a card kept without a wide picture shows as it was, and is completed behind it`() {
        val now = System.currentTimeMillis()
        val kept = CardArt(poster = "P", nameAr = "القديسة", at = now - 1000)
        val b = backdrops(tvmazeOnly())
        assertTrue(b.cards.takeKept(saint.showId, kept, ART_VERSION - 1, now))
        assertEquals("at once, as it was", kept, runBlocking { b.cards.cardArt(saint) })
        waitFor("its picture") { b.cards.cachedArt(saint)!!.hasWide }
        val art = b.cards.cachedArt(saint)!!
        assertEquals("$static/1/bg.jpg", art.spare[0])
        assertEquals("P", art.poster)
        assertEquals("القديسة", art.nameAr)
    }

    @Test fun `what is kept is asked again only when it's due`() {
        val day = 24 * 3600_000L
        val now = 100 * day
        val fake = tvmazeOnly()
        val b = backdrops(fake)
        // looked up in full yesterday: nothing is asked
        assertTrue(b.cards.takeKept(saint.showId, CardArt(poster = "P", at = now - day), ART_VERSION, now))
        runBlocking { b.cards.cardArt(saint); delay(300) }
        assertTrue(fake.asked.isEmpty())
        // an old one with pictures: looked up from the start, as before
        assertFalse(b.cards.takeKept("1", CardArt(scene = "s", at = now - 31 * day), ART_VERSION, now))
        // a poster is due after three days, another place's picture after a week
        assertTrue(keptArtFresh(CardArt(poster = "P", at = now - 3 * day + 1), ART_VERSION, now))
        assertFalse(keptArtFresh(CardArt(poster = "P", at = now - 3 * day), ART_VERSION, now))
        assertTrue(keptArtFresh(CardArt(spare = listOf("b"), at = now - 7 * day + 1), ART_VERSION, now))
        assertFalse(keptArtFresh(CardArt(spare = listOf("b"), at = now - 7 * day), ART_VERSION, now))
    }

    @Test fun `the other pictures are kept over a restart`() {
        val art = CardArt(poster = "$w780/p.jpg", name = "N", at = 5, spare = listOf("$static/1/bg.jpg", "$w780/e1.jpg"))
        val (back, version) = artFromRow(artRow(art), at = 5)!!
        assertEquals(ART_VERSION, version)
        assertEquals(art.spare, back.spare)
        assertEquals(emptyList<String>(), artFromRow("""["","","","","","","X","",9]""", 0)!!.first.spare)
    }

    // --- which look wins

    private fun reader(vararg seen: Pair<String, Writing?>): (String) -> Writing? = { p -> seen.toMap().let { if (p in it) it[p] else Writing.NONE } }

    @Test fun `the order - the title's picture, plain with logo, plain with name, another place's, the poster`() {
        val all = CardArt(titled = "T", scene = "S", logo = "L", poster = "P", spare = listOf("B", "E"))
        assertEquals(ArtPick(ArtKind.TITLED, "T"), all.decide(false, reader("T" to Writing.BIG)).pick)
        assertEquals(ArtPick(ArtKind.LOGO, "S", "L"), all.decide(false, reader()).pick)
        val none = CardArt(poster = "P", spare = listOf("B", "E"))
        assertEquals(ArtPick(ArtKind.SCENE, "B"), none.decide(false, reader()).pick)
        assertEquals(ArtPick(ArtKind.LOGO, "B", "L"), CardArt(logo = "L", poster = "P", spare = listOf("B")).decide(false, null).pick)
        // cards that say where you are: a title with only its written picture takes the other plain one
        val written = CardArt(titled = "T", logo = "L", poster = "P", spare = listOf("B"))
        assertEquals(ArtPick(ArtKind.LOGO, "B", "L"), written.decide(false, reader("T" to Writing.BIG), plainOnly = true).pick)
        // … and everywhere else it looks as it did
        assertEquals(ArtPick(ArtKind.TITLED, "T"), written.decide(false, reader()).pick)
    }

    @Test fun `another place's picture with writing on it is left out - no title over a title, no subtitles`() {
        val none = CardArt(poster = "P", spare = listOf("B", "E"))
        assertEquals(ArtPick(ArtKind.SCENE, "E"), none.decide(false, reader("B" to Writing.OTHER)).pick)
        assertEquals(ArtPick(ArtKind.SCENE, "E"), none.decide(false, reader(), low = { it == "B" }).pick)
        assertEquals("the title written big on it: as it is", ArtPick(ArtKind.TITLED, "B"), none.decide(false, reader("B" to Writing.BIG)).pick)
        assertEquals(ArtPick(ArtKind.SCENE, "E"), none.decide(false, reader("B" to Writing.BIG), plainOnly = true).pick)
        assertEquals(ArtPick(ArtKind.POSTER, "P"), none.decide(false, reader("B" to Writing.OTHER, "E" to Writing.SMALL)).pick)
        // not read yet: the poster stays, and that picture is asked about
        val d = none.decide(false, reader("B" to null))
        assertEquals(ArtPick(ArtKind.POSTER, "P"), d.pick)
        assertEquals("B", d.next)
        assertEquals(ArtPick(ArtKind.SCENE, "B"), d.unread)
    }

    @Test fun `backgrounds before stills, two of each, each once`() {
        assertEquals(listOf("a", "b", "s1", "s2"), sparePictures(listOf("a"), listOf("b", "c"), listOf("s1"), listOf("s2", "s3")))
        assertEquals(listOf("s1"), sparePictures(emptyList(), emptyList(), listOf("s1", "s1"), emptyList()))
    }

    @Test fun `an episode's still - wide, sharp, not marked with a language, the best liked`() {
        fun still(f: String, w: Int, h: Int, lang: String? = null, votes: Int = 0, rate: Double = 0.0) =
            """{"file_path":"$f","width":$w,"height":$h,"iso_639_1":${lang?.let { "\"$it\"" }},"vote_count":$votes,"vote_average":$rate}"""
        val j = """{"stills":[${still("/small.jpg", 400, 225)},${still("/tall.jpg", 1000, 1500)},${still("/ja.jpg", 3840, 2160, "ja")},
            ${still("/a.jpg", 1920, 1080)},${still("/liked.jpg", 1280, 720, null, 3, 5.5)}]}"""
        assertEquals("/liked.jpg", bestStill(JSONObject(j)))
        assertNull(bestStill(JSONObject("""{"stills":[${still("/small.jpg", 400, 225)}]}""")))
    }
}
