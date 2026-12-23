package com.cinematv.app

import com.cinematv.app.ui.components.AR_KEYS
import com.cinematv.app.ui.components.EN_KEYS
import com.cinematv.app.ui.components.normalizeForSearch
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

    @Test fun `searches match however the Arabic was typed - hamza forms, taa marbuta, diacritics, Arabic-Indic digits`() {
        assertEquals("اسد", normalizeForSearch("أسد"))
        assertEquals("الملكه", normalizeForSearch("الملكة"))
        assertEquals("موسي", normalizeForSearch("موسى"))
        assertEquals("كتاب", normalizeForSearch("كِتَاب"))
        assertEquals("2024", normalizeForSearch("٢٠٢٤"))
        assertEquals("the boys", normalizeForSearch("  The   Boys "))
    }

    @Test fun `a Kurdish or Persian keyboard finds the same titles - its yeh, kaf, ae and digits`() {
        assertEquals(normalizeForSearch("كريم"), normalizeForSearch("کریم"))       // Persian kaf and yeh
        assertEquals(normalizeForSearch("ليلى"), normalizeForSearch("لیلی"))
        assertEquals(normalizeForSearch("هه ولير"), normalizeForSearch("ھە ولێر"))
        assertEquals("1404", normalizeForSearch("۱۴۰۴"))
    }
}
