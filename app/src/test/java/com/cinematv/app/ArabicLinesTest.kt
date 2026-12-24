package com.cinematv.app

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.cinematv.app.ui.components.SubtitleChoices
import com.cinematv.app.ui.theme.ARABIC_LINE
import com.cinematv.app.ui.theme.hasArabic
import com.cinematv.app.ui.theme.linesFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Room between lines of Arabic (Google Sans's Arabic reaches much higher and lower than its Latin). */
class ArabicLinesTest {
    @Test
    fun `Arabic text gets room between its lines - English keeps its own spacing`() {
        val story = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
        assertEquals(22f, story.linesFor("A lighthouse keeper on a remote coast finds a stranger").lineHeight.value, 0.01f)
        assertEquals(16f * ARABIC_LINE, story.linesFor("تعثر حارسة منارة على ساحل ناءٍ").lineHeight.value, 0.01f)
        assertEquals("a cue with both: the Arabic decides", 16f * ARABIC_LINE, story.linesFor("Where were you?\nأين كنت؟").lineHeight.value, 0.01f)
        assertEquals("already roomier: kept", 30f, TextStyle(fontSize = 10.sp, lineHeight = 30.sp).linesFor("أين").lineHeight.value, 0.01f)
        assertTrue("at least the tallest and deepest Arabic letters, semi-bold (1.57 of the size), and a gap", ARABIC_LINE >= 1.65f)
    }

    @Test
    fun `what counts as Arabic`() {
        assertTrue(hasArabic("أين كنت"))
        assertTrue("Persian letters", hasArabic("پ"))
        assertTrue("presentation forms", hasArabic("ﻻ"))
        assertFalse(hasArabic("Wait! Don't go."))
        assertFalse(hasArabic("S1 · E3 ×1.25 100%"))
    }

    @Test
    fun `subtitles - at the usual spacing Arabic lines are further apart than the typeface's letters reach`() {
        // each typeface's reach from the top of an alef to the bottom of a yeh, semi-bold, in its own size (HarfBuzz)
        val reach = mapOf("default" to 1.565f, "cascadia" to 1.359f, "alyamama" to 1.284f, "lateef" to 1.182f)
        for ((key, span) in reach) assertTrue(key, 1.25f * SubtitleChoices.arabicSpacing(key) >= span + 0.07f)
        assertEquals("the TV's own as before", 1f, SubtitleChoices.arabicSpacing("tv"))
    }
}
