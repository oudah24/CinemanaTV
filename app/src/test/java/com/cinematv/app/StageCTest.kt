package com.cinematv.app

import com.cinematv.app.player.AudioPick
import com.cinematv.app.player.ConnectionWatch
import com.cinematv.app.player.DecoderWatch
import com.cinematv.app.player.Matching
import com.cinematv.app.player.ScreenMode
import com.cinematv.app.player.SWITCH_MS
import com.cinematv.app.player.audioFor
import com.cinematv.app.player.bestMode
import com.cinematv.app.player.easierFor
import com.cinematv.app.player.evenly
import com.cinematv.app.player.hardware
import com.cinematv.app.player.matching
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.66's Stage C: the screen's rate, the TV's decoder, the audio picked (FrameRateMatch, DecoderWatch, PlayerTracks). */
class StageCTest {
    private fun uhd(id: Int, hz: Float) = ScreenMode(id, 3840, 2160, hz)
    /** What a 4K TV on a Fire TV offers, as reported for them; 1080p at 24 besides. */
    private val offered = listOf(uhd(1, 60f), uhd(2, 59.940063f), uhd(3, 50f), uhd(4, 30f), uhd(5, 29.970032f), uhd(6, 25f), uhd(7, 24f), uhd(8, 23.976027f), ScreenMode(9, 1920, 1080, 24f))
    private val usual = offered[1]

    @Test fun `the screen's rate for a video - every frame shown as often, at the same resolution`() {
        assertEquals(24f, bestMode(usual, offered, 24f)!!.hz)
        assertEquals(23.976027f, bestMode(usual, offered, 23.976f)!!.hz)
        assertEquals(25f, bestMode(usual, offered, 25f)!!.hz)
        // without 25 Hz: 50, each frame twice; without 24.000: 23.976, a frame in 40 seconds off
        assertEquals(50f, bestMode(usual, offered.filter { it.hz != 25f }, 25f)!!.hz)
        assertEquals(23.976027f, bestMode(usual, offered.filter { it.hz != 24f }, 24f)!!.hz)
        // nothing at this resolution (1080p at 24 doesn't count)
        assertNull(bestMode(usual, listOf(usual, offered[0], offered[8]), 24f))
        assertEquals(120f, bestMode(usual, listOf(usual, uhd(10, 120f)), 24f)!!.hz)
    }

    @Test fun `no switch when the screen shows the video evenly already`() {
        for (fps in listOf(29.97f, 30f, 59.94f, 60f)) assertEquals("$fps", usual, bestMode(usual, offered, fps))
        // from a film to the next at 23.976: the screen, switched to 24, stays
        assertEquals(offered[6], bestMode(offered[6], offered, 23.976f))
        assertEquals(2, evenly(59.94f, 29.97f)); assertNull(evenly(59.94f, 24f)); assertNull(evenly(59.94f, 25f)); assertNull(evenly(60f, 0f))
    }

    @Test fun `whether it matched, and why not - by the mode the screen is really in`() {
        fun say(setting: String = "tv", asks: Boolean = true, fps: Float = 24f, now: ScreenMode = usual, modes: List<ScreenMode> = offered, since: Long = -1) =
            matching(setting, asks, fps, now, modes, since)
        assertEquals("the owner's TV, 26 Dec", Matching.NOT_ASKED, say(asks = false))
        assertEquals(Matching.MATCHED, say(now = offered[6], since = 1_000))
        assertEquals("evenly by itself", Matching.MATCHED, say(asks = false, fps = 29.97f))
        assertEquals(Matching.OFF, say(setting = "off", asks = false))
        assertEquals(Matching.WAITING, say(since = SWITCH_MS)); assertEquals(Matching.REFUSED, say(since = SWITCH_MS + 1))
        assertEquals(Matching.NO_MODE, say(modes = listOf(usual), since = 60_000)); assertEquals(Matching.UNKNOWN, say(fps = 0f))
    }

    /** Plays [seconds], half a second at a time; [late]: how many of the 12 frames are dropped at each second. When it's proven (s), or null. */
    private fun watch(seconds: Int, undisturbed: (Int) -> Boolean = { true }, late: (Int) -> Int): Int? {
        val w = DecoderWatch(); var shown = 0; var dropped = 0
        for (h in 1..seconds * 2) {
            val d = late(h / 2); shown += 12 - d; dropped += d
            if (w.step(h * 500L, shown, dropped, undisturbed(h / 2))) { assertTrue(w.behind); return h / 2 }
        }
        assertFalse(w.behind)
        return null
    }

    @Test fun `a decoder that can't keep up - proven over half a minute`() {
        assertEquals(35, watch(120) { 3 })                                       // a quarter of the frames, all the time
        assertTrue(watch(120) { if (it < 30) 0 else 6 }!! in 55..65)             // it begins later
    }

    @Test fun `what isn't the decoder - left alone`() {
        assertNull("the owner's 4K film: 5 of 22,325", watch(930) { if (it % 186 == 0) 1 else 0 })
        assertNull("a rough patch", watch(300) { if (it in 100..120) 8 else 0 })
        assertNull("the start", watch(300) { if (it < 15) 10 else 0 })
        assertNull("a hiccup every ten seconds", watch(300) { if (it % 10 == 0) 9 else 0 })
        assertNull("jumping about, or stopping to load", watch(300, undisturbed = { it % 20 > 2 }) { 6 })
    }

    @Test fun `another decoder's counts start again from nothing`() {
        val w = DecoderWatch()
        assertFalse(w.step(1_000, 5_000, 900, true))
        for (t in 2..60) assertFalse(w.step(t * 1_000L, t * 24, 0, true))
    }

    @Test fun `the quality for a TV that can't keep up - one down, never under 720p`() {
        assertEquals(1, easierFor(listOf(2160, 1080, 720, 480), 0)); assertEquals(2, easierFor(listOf(2160, 1080, 720, 480), 1))
        assertNull(easierFor(listOf(2160, 1080, 720, 480), 2)); assertNull(easierFor(listOf(2160), 0))
        assertTrue(hardware("OMX.amlogic.avc.decoder.awesome")); assertTrue(hardware("c2.amlogic.avc.decoder"))
        assertFalse(hardware("OMX.google.h264.decoder")); assertFalse(hardware("c2.android.avc.decoder"))
    }

    @Test fun `the audio picked by hand - the same in another file`() {
        val two = listOf("Arabic" to "ar", "English" to "en")
        val english = AudioPick("English" to "en", 1, 2)
        assertEquals(1, audioFor(english, two, sameTitle = true)); assertEquals(0, audioFor(english, two.reversed(), sameTitle = false))
        assertEquals("another label, the same language", 0, audioFor(english, listOf("Eng 5.1" to "en", "Arabic" to "ar", null to "fr"), sameTitle = false))
        // no names at all: the same place, in the same title only
        val second = AudioPick(null to null, 1, 2); val none = listOf<Pair<String?, String?>>(null to null, null to null)
        assertEquals(1, audioFor(second, none, sameTitle = true)); assertNull(audioFor(second, none, sameTitle = false))
        assertNull(audioFor(english, listOf("French" to "fr"), sameTitle = true))
        // two with the same name: the one picked
        assertEquals(1, audioFor(AudioPick(null to "en", 1, 2), listOf(null to "en", null to "en"), sameTitle = true))
    }

    @Test fun `the audio picked - its language before its place, when the labels change with the quality`() {
        val english = AudioPick("English" to "en", 0, 2)
        assertEquals(1, audioFor(english, listOf("Arabic" to "ar", "English 5.1" to "en"), sameTitle = true))
        assertEquals("a region", 1, audioFor(english, listOf("Arabic" to "ar", "English 5.1" to "en-US"), sameTitle = true))
        // the place never gives a language known to be another: the file's own default then
        assertNull(audioFor(english, listOf("Arabic" to "ar", "French" to "fr"), sameTitle = true))
        // ... but stands in when the language there isn't said ("und": MP4's word for it)
        assertEquals(0, audioFor(english, listOf(null to "und", null to "und"), sameTitle = true))
        assertEquals(1, audioFor(AudioPick(null to "und", 1, 2), listOf("Arabic" to "ar", "English" to "en"), sameTitle = true))
        assertNull("nothing to go by in another title", audioFor(AudioPick(null to "und", 1, 2), listOf(null to "und", null to "und", null to "und"), sameTitle = false))
        // the same label, its language said in one file only
        assertEquals(1, audioFor(english, listOf("Arabic" to "ar", "English" to null), sameTitle = true))
        // several in the language, relabelled: the one at its place, else the first of them
        val commentary = AudioPick("Commentary" to "en", 1, 3)
        assertEquals(1, audioFor(commentary, listOf("English 5.1" to "en", "Director" to "en", "Arabic" to "ar"), sameTitle = true))
        assertEquals(1, audioFor(commentary.copy(index = 0), listOf("Arabic" to "ar", "English 5.1" to "en", "Director" to "en"), sameTitle = true))
    }

    @Test fun `the details in Arabic - words right to left, each number with its unit whole`() {
        fun l(s: String) = "\u2066$s\u2069"
        assertEquals(l("5 / 22325 (0.02 %)"), com.cinematv.app.player.inOrder("5 / 22325 (0.02 %)"))
        assertEquals("\u2067${l("1080p")} (المفضّلة: ${l("2160p")})\u2069", com.cinematv.app.player.inOrder("1080p (المفضّلة: 2160p)"))
        assertEquals("\u2067لا: لم ينتقل التلفاز إلى ${l("24 Hz")} (إعداده ${l("Match Original Frame Rate")})\u2069",
            com.cinematv.app.player.inOrder("لا: لم ينتقل التلفاز إلى 24 Hz (إعداده Match Original Frame Rate)"))
    }

    @Test fun `how long the stops to load lasted - a change of quality in the middle of one doesn't lose it`() {
        val c = ConnectionWatch()
        c.loading(loading = true, playing = true, now = 10_000); assertEquals(4_000L, c.waited(14_000))
        c.loading(loading = false, playing = true, now = 15_000); assertEquals(5_000L, c.waited(90_000))
        c.loading(loading = true, playing = true, now = 100_000); c.newQuality(103_000); assertEquals(8_000L, c.waited(200_000))
        c.newTitle(); assertEquals(0L, c.waited(300_000))
    }
}
