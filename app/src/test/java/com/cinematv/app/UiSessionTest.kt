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
import com.cinematv.app.ui.components.UiSession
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
        assertTrue(FocusRestore.pendingFor("home"))

        UiSession.start()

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
}
