package com.cinematv.app

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.cinematv.app.ui.components.SubtitleChoices
import com.cinematv.app.ui.theme.ARABIC_LINE
import com.cinematv.app.ui.theme.ARABIC_MARKED_LINE
import com.cinematv.app.ui.theme.hasArabicMarks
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
    fun `with vowel marks Arabic lines are set further apart still`() {
        val story = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
        assertTrue(hasArabicMarks("اللَّيْلَةَ"))
        assertTrue("a shadda with its fatha", hasArabicMarks("إنَّ"))
        assertFalse(hasArabicMarks("الليلة"))
        assertFalse("a stray tanween: as most text is written", hasArabicMarks("لا ينبغي أن يكون موجوداً. ومع اقتراب العاصفة"))
        assertEquals(16f * ARABIC_MARKED_LINE, story.linesFor("أَيْنَ كُنْتَ اللَّيْلَةَ؟").lineHeight.value, 0.01f)
        assertTrue(ARABIC_MARKED_LINE > ARABIC_LINE)
    }

    private val arabic = "أين كنت الليلة الماضية؟\nكنت في المنزل طوال الليل."
    private val marked = "أَيْنَ كُنْتَ اللَّيْلَةَ؟\nفِي الْمَنْزِلِ."
    private val english = "Where were you last night?\nI was at home all night."

    @Test
    fun `subtitles - Arabic lines never touch at any Line spacing in any typeface`() {
        for (key in SubtitleChoices.fontKeys) for (text in listOf(arabic, marked)) {
            val span = SubtitleChoices.reach(key, text).span
            val usual = SubtitleChoices.lineSpacing(key, text, 1.25f)
            assertTrue("$key at ×1.25: an eighth of the size clear", usual >= span + 0.1f)
            for (step in 0..22) {
                val spacing = 0.9f + step * 0.05f
                assertTrue("$key at ×$spacing: never touching", SubtitleChoices.lineSpacing(key, text, spacing) >= span + 0.03f)
            }
            assertTrue("$key: ×2.0 further apart than ×1.25", SubtitleChoices.lineSpacing(key, text, 2.0f) > usual + 0.5f)
        }
    }

    /**
     * Every Line spacing step moves the lines, Arabic and English, in every typeface. Until 1.64 the steps went down to
     * ×0.90, and with Arabic every one below ×1.15 looked the same (the owner, 25 Dec 14:59): they were all set at the
     * closest two lines come without touching. A setting saved lower is read as ×1.15 (how it looked).
     */
    @Test
    fun `subtitles - every Line spacing step moves the lines`() {
        val steps = SubtitleChoices.spacingSteps()
        assertEquals(1.15f, steps.first(), 0.001f)
        assertEquals(2.0f, steps.last(), 0.001f)
        assertEquals(steps.size, SubtitleChoices.spacings().size)
        for (key in SubtitleChoices.fontKeys) for (text in listOf(arabic, marked, english)) {
            val apart = steps.map { SubtitleChoices.lineSpacing(key, text, it) }
            for (i in 1 until apart.size)
                assertTrue("$key ×${steps[i]}: further apart than ×${steps[i - 1]}", apart[i] > apart[i - 1] + 0.02f)
        }
        assertEquals(1.15f, com.cinematv.app.data.repo.lineSpacingKept(0.9f), 0.001f)
        assertEquals(1.25f, com.cinematv.app.data.repo.lineSpacingKept(1.25f), 0.001f)
        assertEquals(2.0f, com.cinematv.app.data.repo.lineSpacingKept(2.5f), 0.001f)
        // ×1.15 is how the steps below it looked, with Arabic
        for (key in SubtitleChoices.fontKeys)
            assertEquals(key, SubtitleChoices.lineSpacing(key, arabic, 0.9f), SubtitleChoices.lineSpacing(key, arabic, 1.15f), 0.0001f)
    }

    @Test
    fun `subtitles - vowel marks reach higher - English keeps its spacing as before`() {
        for (key in SubtitleChoices.fontKeys) {
            assertTrue(key, SubtitleChoices.reach(key, marked).top > SubtitleChoices.reach(key, arabic).top)
            assertTrue(key, SubtitleChoices.lineSpacing(key, marked, 1.25f) > SubtitleChoices.lineSpacing(key, arabic, 1.25f))
            assertEquals("$key: English at ×1.25 as before", 1.25f, SubtitleChoices.lineSpacing(key, english, 1.25f), 0.001f)
            assertEquals("$key: English at ×1.6 as before", 1.6f, SubtitleChoices.lineSpacing(key, english, 1.6f), 0.001f)
        }
        // Google Sans's Arabic at the usual spacing: as measured (alef 1.02 over, yeh 0.55 under, an eighth clear)
        assertEquals(1.69f, SubtitleChoices.lineSpacing("default", arabic, 1.25f), 0.01f)
        assertEquals("a line with both scripts: the farther reach of each", 1.02f, SubtitleChoices.reach("default", "Where? أين؟").top, 0.001f)
    }
}
