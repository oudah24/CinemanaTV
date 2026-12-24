package com.cinematv.app

import com.cinematv.app.ui.Strings
import com.cinematv.app.ui.components.SubtitleChoices
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The subtitles' typefaces and edges, as Settings and the player offer them (◀ ▶). */
class SubtitleChoicesTest {
    @After fun english() { Strings.arabic = false }

    @Test
    fun `the typefaces in the owner's order - round both ways`() {
        assertEquals(listOf("tv", "default", "lateef", "alyamama", "cascadia"), SubtitleChoices.fontKeys)
        assertEquals(listOf("TV default", "Google Sans", "Lateef", "Alyamama", "Cascadia Code"), SubtitleChoices.fonts())
        assertEquals("▶ from Google Sans: Lateef", "lateef", SubtitleChoices.nextFont("default", 1))
        assertEquals("◀ from Google Sans: the TV's own", "tv", SubtitleChoices.nextFont("default", -1))
        assertEquals("◀ from the TV's own: round to Cascadia Code", "cascadia", SubtitleChoices.nextFont("tv", -1))
        assertEquals("a choice no longer offered counts as Google Sans", "lateef", SubtitleChoices.nextFont("plex", 1))
    }

    @Test
    fun `in Arabic the Arabic typefaces have their Arabic names - Google Sans and Cascadia Code keep theirs`() {
        Strings.arabic = true
        assertEquals(listOf("خط التلفاز", "Google Sans", "لطيف", "اليمامة", "Cascadia Code"), SubtitleChoices.fonts())
    }

    @Test
    fun `the edges - the soft shadow first as before - round both ways`() {
        assertEquals("soft", SubtitleChoices.edgeKeys.first())
        assertEquals(listOf("Soft shadow", "Outline and shadow", "Outline", "Sharp shadow", "None"), SubtitleChoices.edges())
        assertEquals("outline_shadow", SubtitleChoices.nextEdge("soft", 1))
        assertEquals("none", SubtitleChoices.nextEdge("soft", -1))
        assertEquals("soft", SubtitleChoices.nextEdge("none", 1))
        assertEquals("an unknown edge counts as the soft shadow", "outline_shadow", SubtitleChoices.nextEdge("raised", 1))
    }

    @Test
    fun `Lateef is set larger - its letters are drawn small in their em - the rest at the size chosen`() {
        assertTrue(SubtitleChoices.sizeFactor("lateef") > 1.2f)
        for (k in listOf("tv", "default", "alyamama", "cascadia")) assertEquals(k, 1f, SubtitleChoices.sizeFactor(k))
    }
}
