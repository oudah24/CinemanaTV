package com.cinematv.app

import com.cinematv.app.ui.components.posterRoom
import com.cinematv.app.ui.screens.releaseNotes
import com.cinematv.app.ui.screens.updateSubtitle
import com.cinematv.app.update.UpdateInfo
import com.cinematv.app.update.Updater
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** The updater reads each release's build number: a release's from its tag, the development build's from its title. */
class UpdaterTest {
    @Test
    fun `a release's build is in its tag - a test build's in its title`() {
        assertEquals(175, Updater.buildNumberOf("v175", "Cinemana TV build 175", testBuild = false))
        assertEquals(180, Updater.buildNumberOf("dev-build", "Development build 180 (not a release)", testBuild = true))
        assertNull("a test build is never read from a release's tag", Updater.buildNumberOf("v175", "Cinemana TV build 175", testBuild = true))
        assertNull(Updater.buildNumberOf("dev-build", "Development build (not a release)", testBuild = true))
        assertNull(Updater.buildNumberOf("dev-build", "", testBuild = false))
    }

    @Test
    fun `the pop-up lists a release's notes - one line per change, no dashes, headings or blank lines`() {
        val notes = "## New\n- Test builds in Settings\n\n* Posters keep clear\n• Arabic quotes\n   - indented one  \n#heading"
        assertEquals(listOf("Test builds in Settings", "Posters keep clear", "Arabic quotes", "indented one"), releaseNotes(notes))
        assertEquals("at most 20 lines", 20, releaseNotes((1..30).joinToString("\n") { "- change $it" }).size)
        assertEquals(emptyList<String>(), releaseNotes(""))
    }

    @Test
    fun `the pop-up's subtitle says a test build is not a release`() {
        val release = UpdateInfo(versionCode = 283, build = 183, apkUrl = "", notes = "")
        assertEquals("1.62.175  →  build 183", updateSubtitle("1.62.175", release))
        assertEquals("1.62.175  →  build 183  ·  not a release", updateSubtitle("1.62.175", release.copy(testBuild = true)))
    }

    @Test fun `a check cut short (Settings closed during it) ends checking and concludes nothing`() = kotlinx.coroutines.runBlocking {
        val ui = com.cinematv.app.ui.screens.UpdateUi
        val asked = ui.checker
        ui.lastResult = "earlier"
        ui.checker = { kotlinx.coroutines.awaitCancellation() }      // GitHub slow to answer
        try {
            val job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { ui.check(manual = true) }
            assertTrue(ui.checking)
            job.cancelAndJoin()
            assertFalse(ui.checking)
            // until 1.65 it said "Couldn't check for updates" though nothing had failed
            assertEquals("earlier", ui.lastResult)
        } finally { ui.checker = asked; ui.lastResult = null }
    }
}

/** A card's poster ([com.cinematv.app.ui.components.PosterBanner]) and the room its bottom line leaves for it. */
class PosterRoomTest {
    @Test
    fun `the room is the poster's width and its inset - never less`() {
        // a 190 dp card at 2x (380 px): 214 px tall, its poster 186 px tall and 124 px wide, 14 px from the end
        assertEquals(138, with(androidx.compose.ui.unit.Density(2f)) { posterRoom(380) })
        // History's 201 dp cells (402 px): 226 px tall, the poster 198 × 132, 14 px in (146; the sums round up to 147)
        assertEquals(147, with(androidx.compose.ui.unit.Density(2f)) { posterRoom(402) })
        assertEquals("no card, no room but the inset", 7, with(androidx.compose.ui.unit.Density(1f)) { posterRoom(0) })
    }
}
