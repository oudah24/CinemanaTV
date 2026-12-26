package com.cinematv.app

import androidx.compose.ui.focus.FocusRequester
import com.cinematv.app.data.model.Video
import com.cinematv.app.ui.components.AboutPanel
import com.cinematv.app.ui.components.FocusMemories
import com.cinematv.app.ui.components.FocusRestore
import com.cinematv.app.ui.components.PageEntry
import com.cinematv.app.ui.components.PanelFocus
import com.cinematv.app.ui.components.QuickOptions
import com.cinematv.app.ui.components.QuickRequest
import com.cinematv.app.ui.components.Toaster
import com.cinematv.app.ui.screens.UpdateUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A window opened fresh starts as the app does (1.65's review of state kept in objects): on Android TV the app stays in
 * memory after Back closes it, and the next window found the last one's state, its update check done among it.
 */
class UiSessionTest {
    @Test fun `a fresh window starts with nothing of the last one's`() {
        UpdateUi.checkedThisWindow = true
        QuickOptions.request = QuickRequest("Options", null, emptyList()); QuickOptions.holdingOk = true
        Toaster.show("Added to My List")
        AboutPanel.show(Video(nb = "24165", enTitle = "The Last Man on Earth"), false)
        FocusRestore.save("home|row:Recently watched/24165")
        PageEntry.request("search")
        FocusMemories.get("home|recent").last = "24165"; FocusMemories.page.last = "card"
        PanelFocus.set(FocusRequester(), onRight = true) { false }
        com.cinematv.app.ui.screens.ShownPicture.note("24165", "https://image.tmdb.org/t/p/w1280/a.jpg")
        com.cinematv.app.ui.screens.HeroZoom.keep("24165", 1.04f)
        assertTrue(FocusRestore.pendingFor("home"))

        UiSession.start()

        // a new visit: Home's picture is the one planned for it, its slow zoom from the start
        assertNull(com.cinematv.app.ui.screens.ShownPicture.of("24165"))
        assertEquals(1f, com.cinematv.app.ui.screens.HeroZoom.resume("24165"))

        assertFalse("the update check is made again when the window opens", UpdateUi.checkedThisWindow)
        assertNull(QuickOptions.request); assertFalse(QuickOptions.holdingOk)
        assertNull(Toaster.message)
        assertNull(AboutPanel.video)
        assertFalse("no return to the last window's card", FocusRestore.pendingFor("home"))
        assertFalse(PageEntry.pendingFor("search"))
        assertNull("rows start at their first card", FocusMemories.get("home|recent").last)
        assertNull(FocusMemories.page.last)
        assertNull("the closed window's opener let go", PanelFocus.opener); assertFalse(PanelFocus.openerOnRight)
        assertEquals(false, com.cinematv.app.ui.components.PageMove.running)
    }

    /** The card an arrow lands on as it comes into a row: only one that's here now. */
    @Test fun `entering a row - the card left there, else its first, else the one at the highlight`() {
        val m = com.cinematv.app.ui.components.FocusMemory()
        for (k in listOf("a", "b", "c")) m.register(k, FocusRequester())
        assertEquals("a", m.entering("a") { "c" })
        m.last = "b"; assertEquals("b", m.entering("a") { "c" })
        m.last = "gone"; assertEquals("a", m.entering("a") { "c" })       // taken out of the row meanwhile
        assertEquals("c", m.entering("far") { "c" })                      // the row stands further along
        assertNull(m.entering("far") { null })
    }

    /**
     * A recycled card comes on screen under its old key, then gets its new one: the card that has that key now is still
     * known after it (the owner's TV, 26 Dec: Home's rows slid to their fifth card).
     */
    @Test fun `a recycled card passing by doesn't take a card on screen with it`() {
        val m = com.cinematv.app.ui.components.FocusMemory()
        val first = FocusRequester(); val recycled = FocusRequester()
        m.register("a", first)
        m.register("a", recycled); m.unregister("a", recycled); m.register("b", recycled)
        assertTrue(m.target("a") === first)
        assertTrue(m.target("b") === recycled)
        m.unregister("a", first)
        assertTrue(m.target("a") === FocusRequester.Default)
    }

    /** An arrow held in a list: a line every 110 ms, whatever the remote's own repeats (the owner, 26 Dec: Settings). */
    @Test fun `a held arrow goes at the lists' pace`() {
        val pace = com.cinematv.app.ui.components.HeldPace()
        assertFalse("the press itself", pace.drops(0, 1_000))
        val steps = (1..20).filter { !pace.drops(it, 1_000L + it * 50) }          // a repeat every 50 ms
        assertEquals(listOf(3, 6, 9, 12, 15, 18), steps)
        assertFalse("a new press is never dropped", pace.drops(0, 2_010))
    }

    /** The white highlight set off again from rest at every line of a held arrow; it keeps its speed now. */
    @Test fun `the sliding highlight keeps its speed`() {
        fun at(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)
        val carried = { s: androidx.compose.ui.geometry.Offset, w: androidx.compose.ui.geometry.Offset -> com.cinematv.app.ui.components.carriedSpeed(s, w) }
        assertEquals(5f, carried(at(0f, 400f), at(0f, 80f)), 0.001f)
        assertEquals("turned round", 0f, carried(at(0f, 400f), at(0f, -80f)), 0f)
        assertEquals("already there", 0f, carried(at(0f, 400f), at(0f, 0f)), 0f)
        assertEquals("across", 0f, carried(at(400f, 0f), at(0f, 80f)), 0f)
    }

    /**
     * Only a window opening while no other of the app's is open starts afresh (1.65's final review): a link from the
     * TV's own Continue watching row can open a second window over the first, which still owns the state below it; and
     * a window Android recreates keeps its own.
     */
    @Test fun `a window over another, or recreated, keeps the state`() {
        val first = android.app.Activity()
        UiSession.opened(first, fresh = true)
        QuickOptions.holdingOk = true; FocusMemories.page.last = "card"
        val second = android.app.Activity()
        UiSession.opened(second, fresh = true)
        assertTrue("the first window's state stays", QuickOptions.holdingOk); assertEquals("card", FocusMemories.page.last)
        UiSession.closed(second)
        // Android recreating the first window: the old one closes, the new one opens with its state
        UiSession.closed(first)
        val recreated = android.app.Activity()
        UiSession.opened(recreated, fresh = false)
        assertEquals("a recreated window keeps it", "card", FocusMemories.page.last)
        UiSession.closed(recreated)
        val again = android.app.Activity()
        UiSession.opened(again, fresh = true)
        assertFalse("the app opened again, alone: afresh", QuickOptions.holdingOk); assertNull(FocusMemories.page.last)
        UiSession.closed(again)
    }
}
