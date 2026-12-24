package com.cinematv.app

import com.cinematv.app.ui.components.stepRound
import org.junit.Assert.assertEquals
import org.junit.Test

/** The ‹ › lines of a card's menu (Picture, Episode names): ◀ ▶ step through their choices. */
class MenuLinesTest {
    @Test
    fun `the arrows step both ways through a line's choices - round at either end`() {
        // Picture with 14 looks: Automatic (0), then 1…14
        assertEquals("▶ from Automatic: the first look", 1, stepRound(0, 1, 15))
        assertEquals("◀ from Automatic: the last look", 14, stepRound(0, -1, 15))
        assertEquals("▶ from the last look: Automatic again", 0, stepRound(14, 1, 15))
        assertEquals("◀ goes back one (before 1.62 only round again, up to 14 presses)", 6, stepRound(7, -1, 15))
        assertEquals(0, stepRound(0, 1, 1))
        assertEquals("nothing to choose from: stays put", 0, stepRound(3, -1, 0))
    }
}
