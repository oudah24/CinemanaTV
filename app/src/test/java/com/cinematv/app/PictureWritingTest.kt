package com.cinematv.app

import com.cinematv.app.data.repo.Writing
import com.cinematv.app.data.repo.cornersIn
import com.cinematv.app.data.repo.readByThisReader
import com.cinematv.app.data.repo.writingCode
import com.cinematv.app.data.repo.writingOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the text reader found, as the small database keeps it: written and read back the same (the owner's TV keeps thousands). */
class PictureWritingTest {
    @Test fun `every answer and its corners are read back as written`() {
        for (w in Writing.entries) for (c in listOf<Int?>(null) + (0..15)) {
            val code = writingCode(w, old = false, corners = c)
            assertEquals(w, writingOf(code))
            assertTrue(readByThisReader(code))
            assertEquals(c, cornersIn(code))
        }
    }

    @Test fun `the kept form is as before 1_65`() {
        assertEquals("3Bl", writingCode(Writing.BIG, old = false, corners = 5))
        assertEquals("3T", writingCode(Writing.TWICE, old = false, corners = null))
        assertEquals("1O", writingCode(Writing.OTHER, old = true, corners = 3))
    }

    @Test fun `answers of earlier readers count, and are read again`() {
        for (code in listOf("1B", "B", "2S")) {
            assertFalse(readByThisReader(code))
            assertNull(cornersIn(code))
        }
        assertEquals(Writing.BIG, writingOf("B"))
        assertEquals(Writing.SMALL, writingOf("2S"))
        // 1.41's corners (one hex digit) are read again when a card needs them
        assertEquals(Writing.BIG, writingOf("3B5"))
        assertNull(cornersIn("3B5"))
        assertNull(writingOf("3X"))
    }
}
