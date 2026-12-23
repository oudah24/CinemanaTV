package com.cinematv.app

import com.cinematv.app.ui.components.AR_KEYS
import com.cinematv.app.ui.components.EN_KEYS
import org.junit.Assert.assertEquals
import org.junit.Test

/** The search keyboard's keys, as they stand on the screen. */
class SearchKeyboardTest {
    /** A row as seen from the left: Arabic rows are laid out right to left (their first key at the right). */
    private fun seen(row: List<String>, rtl: Boolean) = if (rtl) row.reversed() else row

    @Test fun `the digits read 1 to 0 from the left on both keyboards, as on phone keyboards`() {
        for ((rows, rtl) in listOf(EN_KEYS to false, AR_KEYS to true)) {
            val digits = rows.flatMap { seen(it, rtl) }.filter { it[0].isDigit() }
            assertEquals("1234567890", digits.joinToString(""))
        }
    }

    @Test fun `Arabic letters run right to left from the top right, in alphabetical order`() {
        assertEquals("ا", AR_KEYS[0][0])                          // the first key, at the top right
        assertEquals(listOf("ا", "ب", "ت", "ث", "ج", "ح"), AR_KEYS[0])
        assertEquals(listOf("1", "2", "3", "4", "أ", "ى"), seen(AR_KEYS[5], rtl = true))   // ى أ then the digits
        assertEquals(6, AR_KEYS.dropLast(1).map { it.size }.distinct().single())
    }
}
