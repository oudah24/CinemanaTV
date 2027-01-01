package com.cinematv.app

import com.cinematv.app.data.repo.Backdrops
import com.cinematv.app.data.repo.EpisodeTitles
import com.cinematv.app.data.repo.TitleBackgrounds
import com.cinematv.app.player.Reopening
import com.cinematv.app.player.Start
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.67's stabilization (the owner's TV, 1 Jan 2027): what the app opens on, and the picture a visit to a title starts with. */
class ReopeningTest {
    // ---- an episode never starts again by itself

    @Test fun `closed by the TV while the player was open - the app opens on Home, never on that page again`() {
        assertTrue("as declared", Reopening.plays("player/{id}/{start}")); assertTrue(Reopening.plays(Routes.player("19", Start.RESUME)))
        assertTrue("a trailer too", Reopening.plays("trailer?file={file}&yt={yt}&title={title}&pic={pic}"))
        assertTrue(Reopening.afresh(hadState = true, played = true, alive = false))
    }

    @Test fun `any other page comes back as it was`() {
        listOf(Routes.MAIN, "details/{id}?last={last}&play={play}", "person/{id}/{name}?photos={photos}", "group/{id}/{title}", null)
            .forEach { assertFalse("$it", Reopening.plays(it)) }
        assertFalse(Reopening.afresh(hadState = true, played = false, alive = false))
    }

    @Test fun `only the window made again (a change of the TV's settings) - the player goes on with its own episode`() =
        assertFalse(Reopening.afresh(hadState = true, played = true, alive = true))

    @Test fun `opened from its icon - from the start`() = assertTrue(Reopening.afresh(hadState = false, played = false, alive = false))

    @Test fun `the TV's own Continue watching card plays when it's picked, not when its window comes back`() {
        assertTrue(Reopening.follows(hadState = false, fromRecents = false))
        assertFalse(Reopening.follows(hadState = true, fromRecents = false)); assertFalse(Reopening.follows(hadState = false, fromRecents = true))
    }

    // ---- a visit starts with a picture that's there

    private fun backgrounds(): TitleBackgrounds {
        val nothing = PictureLookupTest.FakeTmdb { null }.client
        return Backdrops(nothing, null, EpisodeTitles(nothing, null)).backgrounds
    }
    private val list = (1..8).map { "https://pictures.test/$it.jpg" }

    @Test fun `the picture planned for this visit isn't on the TV - one that is starts it, the planned one waits`() {
        repeat(40) {
            val b = backgrounds()
            val (first, planned) = b.startOrder("1", list).let { it.first.first() to it.second!! }
            val (order, next) = b.startOrder("1", list, onTv = { it == first || it == list.first { p -> p != first && p != planned } })
            assertEquals("there, and not the last visit's", list.first { p -> p != first && p != planned }, order.first())
            assertEquals("fetched for the next visit", planned, next); assertEquals(list.toSet(), order.toSet())
            assertEquals("… which starts with it", planned, b.startOrder("1", list).first.first())
        }
    }

    @Test fun `only the last visit's picture is there - it starts this one too, at once`() {
        val b = backgrounds(); val first = b.startOrder("1", list).first.first()
        assertEquals(first, b.startOrder("1", list, onTv = { it == first }).first.first())
    }

    @Test fun `none there, or all of them - the planned one, as before`() {
        for (there in listOf(true, false)) {
            val b = backgrounds(); val planned = b.startOrder("1", list).second
            val (order, next) = b.startOrder("1", list, onTv = { there })
            assertEquals(planned, order.first()); assertNotEquals(planned, next)
        }
    }

    @Test fun `the picture on screen goes on, and the next visit's is still fetched`() {
        val b = backgrounds(); val (order, planned) = b.startOrder("1", list)
        val (on, next) = b.startOrder("1", list, going = order.first())
        assertEquals(order.first(), on.first()); assertEquals("left before it was fetched: the title's page does it", planned, next)
        assertNull("one picture: nothing to fetch", b.startOrder("2", list.take(1)).second)
    }
}
