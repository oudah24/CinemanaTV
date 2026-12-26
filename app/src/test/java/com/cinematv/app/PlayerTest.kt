package com.cinematv.app

import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.data.model.Video
import com.cinematv.app.player.MediaCache
import com.cinematv.app.player.SubtitleFiles
import com.cinematv.app.player.bitrateText
import com.cinematv.app.player.cleanUrl
import com.cinematv.app.player.codecName
import com.cinematv.app.player.droppedText
import com.cinematv.app.player.durationText
import com.cinematv.app.player.loadSpeedText
import com.cinematv.app.player.pictureInText
import com.cinematv.app.player.stopsText
import com.cinematv.app.player.fpsText
import com.cinematv.app.player.videoText
import com.cinematv.app.player.episodesAfter
import com.cinematv.app.player.clockText
import com.cinematv.app.player.autoSkipRange
import com.cinematv.app.player.skipButtonRange
import com.cinematv.app.player.clockOfDay
import com.cinematv.app.player.endsAtMs
import com.cinematv.app.player.rippleSide
import com.cinematv.app.player.speedText
import com.cinematv.app.player.SpeedMeter
import com.cinematv.app.player.downloadText
import com.cinematv.app.player.pickStream
import com.cinematv.app.player.resumeStepBackMs
import com.cinematv.app.player.roomForNext
import com.cinematv.app.player.startHeightFor
import com.cinematv.app.player.lowerFor
import com.cinematv.app.player.usualRate
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The player's own rules: where a title goes on from, which copy it starts with (and one lower when it keeps
 * stopping to load), the next episodes got ready on the TV, the frame rate, subtitle files.
 */
class PlayerTest {
    private val minute = 60_000L

    @Test fun `after a break a title goes back a little - nothing after a short pause, 5 s after minutes, 10 s after an hour`() {
        assertEquals(0L, resumeStepBackMs(30_000))
        assertEquals(0L, resumeStepBackMs(3 * minute - 1))
        assertEquals(5_000L, resumeStepBackMs(3 * minute))
        assertEquals(5_000L, resumeStepBackMs(59 * minute))
        assertEquals(10_000L, resumeStepBackMs(60 * minute))
        assertEquals(10_000L, resumeStepBackMs(24 * 60 * minute))
    }

    private fun copies(vararg resolutions: String) = resolutions.map { TranscodedFile(resolution = it) }

    @Test fun `the copy a title starts with - the quality picked for the show, else the highest the screen shows`() {
        val streams = copies("2160p", "1080p", "720p", "480p")
        // a Full HD TV: 1080p, the highest it shows
        assertEquals(1, pickStream(streams, qualityHeight = null, maxHeight = 1080))
        // a 4K TV: 4K
        assertEquals(0, pickStream(streams, qualityHeight = null, maxHeight = 2160))
        // the quality picked for this show (in the Quality panel) comes first
        assertEquals(2, pickStream(streams, qualityHeight = 720, maxHeight = 2160))
        // the picked quality isn't there for this title: the highest the screen shows
        assertEquals(0, pickStream(streams, qualityHeight = 360, maxHeight = 2160))
        assertEquals(1, pickStream(streams, qualityHeight = 360, maxHeight = 1080))
        assertEquals(0, pickStream(copies("2160p", "1440p"), qualityHeight = null, maxHeight = 1080))
        assertEquals(0, pickStream(emptyList(), qualityHeight = 720))
    }

    @Test fun `4K only on a 4K TV - a title starts no higher than the screen, never below 1080p`() {
        assertEquals(1080, startHeightFor(0))       // (the screen couldn't be read)
        assertEquals(1080, startHeightFor(720))
        assertEquals(1080, startHeightFor(1080))
        assertEquals(2160, startHeightFor(2160))
    }

    /** The files' bitrates not known: one lower, as until 1.66. */
    private fun lower(streams: List<com.cinematv.app.data.model.TranscodedFile>, current: Int) = lowerFor(1.0, 1f, streams, current, emptyList())

    @Test fun `when playback keeps stopping to load - one quality lower, none below the lowest`() {
        val streams = copies("2160p", "1080p", "720p", "480p")
        assertEquals(2, lower(streams, 1))
        assertEquals(1, lower(streams, 0))
        assertNull(lower(streams, 3))
        assertNull(lower(emptyList(), 0))
        // whatever order the files come in
        assertEquals(0, lower(copies("480p", "1080p", "720p"), 2))
    }

    @Test fun `the next episodes got ready on the TV - the next one first, three at most, none after the last`() {
        val eps = (1..6).map { Video(nb = "e$it") }
        assertEquals(listOf("e3", "e4", "e5"), episodesAfter(eps, "e2"))
        assertEquals(listOf("e6"), episodesAfter(eps, "e5"))
        assertEquals(emptyList<String>(), episodesAfter(eps, "e6"))
        // a film (not among a show's episodes): none
        assertEquals(emptyList<String>(), episodesAfter(eps, "film"))
        assertEquals(emptyList<String>(), episodesAfter(emptyList(), "e1"))
    }

    @Test fun `the next episodes only take the room left after the one being watched`() {
        val gb = 1L shl 30
        // 6 GB for videos, this episode 1 GB: 4.4 GB for the next ones (only older videos make way for them)
        assertEquals(6 * gb * 9 / 10 - gb, roomForNext(6 * gb, gb))
        // no room left: none
        assertTrue(roomForNext(1 * gb, gb) < 0)
    }

    @Test fun `a file is kept under the same name whatever its web address, so the next episode is found when it plays`() {
        val f = TranscodedFile(resolution = "1080p", fileName = "ep2_1080.mp4", videoUrl = "https://cdn.example.com/ep2_1080.mp4?token=1")
        assertEquals(MediaCache.key("e2", f), MediaCache.key("e2", f.copy(videoUrl = "https://cdn.example.com/ep2_1080.mp4?token=2")))
        assertNotEquals(MediaCache.key("e2", f), MediaCache.key("e2", f.copy(fileName = "ep2_720.mp4", resolution = "720p")))
        assertNotEquals(MediaCache.key("e2", f), MediaCache.key("e3", f))
        assertTrue(MediaCache.canKeep("https://cdn.example.com/ep2_1080.mp4?token=1"))
        assertFalse(MediaCache.canKeep("https://cdn.example.com/live/index.m3u8?token=1"))
    }

    @Test fun `a video's frame rate snaps to the usual rates (within 1 percent), others are kept as they are`() {
        assertEquals(23.976f, usualRate(23.9759f), 0f)
        assertEquals(24f, usualRate(24.02f), 0f)
        assertEquals(25f, usualRate(25f), 0f)
        assertEquals(29.97f, usualRate(29.97f), 0f)
        assertEquals(59.94f, usualRate(59.94f), 0f)
        assertEquals(27.3f, usualRate(27.3f), 0f)
        assertEquals(12.5f, usualRate(12.5f), 0f)
    }

    @Test fun `the details panel writes what the player measured plainly - and a dash for what it doesn't know`() {
        assertEquals("4.8 Mbps", bitrateText(4_800_000))
        assertEquals("850 kbps", bitrateText(850_000))
        assertEquals("—", bitrateText(0))
        assertEquals("23.976", fpsText(23.976f))
        assertEquals("25", fpsText(25f))
        assertEquals("59.94", fpsText(59.94f))
        assertEquals("—", fpsText(-1f))
        assertEquals("0", droppedText(0, 1200))
        assertEquals("12 / 35212 (0.03 %)", droppedText(12, 35_200))
        assertEquals("50 / 1000 (5.0 %)", droppedText(50, 950))
        assertEquals("1.8 s", durationText(1_800))
        assertEquals("42 s", durationText(42_000))
        assertEquals("31 min", durationText(31 * 60_000L))
        fun picture(ms: Long, open: Long, play: Long) = pictureInText(ms, open, play, "file open:", "from Play:")
        assertEquals("3.2 s (file open: 0.9 s · from Play: 4.0 s)", picture(3_200, 900, 4_000))
        assertEquals("3.2 s (file open: 0.9 s)", picture(3_200, 900, -1))
        assertEquals("3.2 s", picture(3_200, -1, -1)); assertEquals("—", picture(-1, 900, -1))
        assertEquals("0", stopsText(0, 0)); assertEquals("2 (14 s)", stopsText(2, 14_000))
        assertEquals("43.0 Mbps (behind: 21.0 Mbps)", loadSpeedText(43_000_000, 21_000_000, "behind:"))
        assertEquals("43.0 Mbps", loadSpeedText(43_000_000, 0, "behind:"))
        assertEquals("—", durationText(-1))
        assertEquals("H.264", codecName("avc1.640028", "video/avc"))
        assertEquals("HEVC", codecName("hvc1.1.6.L120.90", null))
        assertEquals("AV1", codecName(null, "video/av01"))
        assertEquals("—", codecName(null, null))
        assertEquals("1920×1080 · 23.976 fps · H.264 · 4.8 Mbps", videoText(1920, 1080, 23.976f, "H.264", 4_800_000))
        assertEquals("1280×720", videoText(1280, 720, -1f, "—", 0))
        assertEquals("—", videoText(-1, -1, -1f, "—", 0))
    }

    @Test fun `subtitle addresses - spaces and a missing https fixed`() {
        assertEquals("https://cdn.example.com/a%20b.srt", cleanUrl(" //cdn.example.com/a b.srt "))
        assertEquals("https://cdn.example.com/a.srt", cleanUrl("cdn.example.com/a.srt"))
        assertEquals("http://cdn.example.com/a.srt", cleanUrl("http://cdn.example.com/a.srt"))
        assertEquals("file:///data/subs/1.srt", cleanUrl("file:///data/subs/1.srt"))
    }

    private val arabicLine = "1\n00:00:01,000 --> 00:00:02,000\nمرحبا بكم\n"

    @Test fun `Arabic subtitle files are read right - UTF-8, Windows-1256, UTF-16, with or without a BOM`() {
        assertEquals(arabicLine, SubtitleFiles.decode(arabicLine.toByteArray(Charsets.UTF_8)))
        assertEquals(arabicLine, SubtitleFiles.decode(arabicLine.toByteArray(charset("windows-1256"))))
        assertEquals(arabicLine, SubtitleFiles.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + arabicLine.toByteArray(Charsets.UTF_8)))
        assertEquals(arabicLine, SubtitleFiles.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + arabicLine.toByteArray(Charsets.UTF_16LE)))
        assertEquals(arabicLine, SubtitleFiles.decode(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + arabicLine.toByteArray(Charsets.UTF_16BE)))
    }

    @Test
    fun `times and speeds are written with 0-9 on every TV - whatever language the TV is set to`() {
        val before = Locale.getDefault()
        try {
            for (tag in listOf("en-US", "ar-IQ", "fa-IR", "de-DE")) {
                Locale.setDefault(Locale.forLanguageTag(tag))
                assertEquals(tag, "0:00", clockText(0))
                assertEquals(tag, "0:00", clockText(-5_000))
                assertEquals(tag, "4:05", clockText(245_900))
                assertEquals(tag, "1:04:05", clockText(3_845_000))
                assertEquals(tag, "\u20661.25×\u2069", speedText(1.25f))
                assertEquals(tag, "\u20660.75×\u2069", speedText(0.75f))
                assertEquals(tag, "\u20661.5×\u2069", speedText(1.5f))
                assertEquals(tag, "\u20662×\u2069", speedText(2f))
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun `when a title ends - what is left at the speed chosen, nothing while its length isn't known`() {
        val now = 1_000_000L
        assertNull(endsAtMs(now, 0, 0, 1f))
        assertEquals(now + 30 * minute, endsAtMs(now, 10 * minute, 40 * minute, 1f))
        assertEquals(now + 20 * minute, endsAtMs(now, 10 * minute, 40 * minute, 1.5f))
        assertEquals(now, endsAtMs(now, 41 * minute, 40 * minute, 1f))   // past its end: now
    }

    @Test fun `a time of day as the TV shows it - 24 hours, or 12 with AM PM (Arabic marks), digits kept together`() {
        val utc = TimeZone.getTimeZone("UTC")
        val at = (22 * 60 + 41) * minute                  // 22:41 on 1 January 1970
        assertEquals("\u206622:41\u2069", clockOfDay(at, is24h = true, arabic = false, zone = utc))
        assertEquals("\u206610:41\u2069 PM", clockOfDay(at, is24h = false, arabic = false, zone = utc))
        assertEquals("\u206610:41\u2069 م", clockOfDay(at, is24h = false, arabic = true, zone = utc))
        assertEquals("\u206612:05\u2069 AM", clockOfDay(5 * minute, is24h = false, arabic = false, zone = utc))
        assertEquals("\u206612:00\u2069 PM", clockOfDay(12 * 60 * minute, is24h = false, arabic = false, zone = utc))
        assertEquals("\u206609:05\u2069", clockOfDay((9 * 60 + 5) * minute, is24h = true, arabic = false, zone = utc))
    }

    @Test fun `the skip ripple shows on the side of the arrow pressed - the left for back, in Arabic too`() {
        val ripple = IntSize(100, 100); val screen = IntSize(1000, 500)
        for (dir in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            assertEquals(0, rippleSide(-1).align(ripple, screen, dir).x)
            assertEquals(900, rippleSide(1).align(ripple, screen, dir).x)
        }
    }

    @Test fun `a few seconds - 14s, in Arabic with the Arabic unit`() {
        try {
            assertEquals("14s", com.cinematv.app.ui.Labels.seconds(14))
            com.cinematv.app.ui.Strings.arabic = true
            assertEquals("\u206614\u2069 ث", com.cinematv.app.ui.Labels.seconds(14))
        } finally { com.cinematv.app.ui.Strings.arabic = false }
    }

    @Test fun `an intro skips itself only when playback runs into its start`() {
        val intro = 60L..140L                       // seconds
        val dur = 44 * minute
        assertEquals(intro, autoSkipRange(61, dur, listOf(intro), emptySet()))
        assertNull(autoSkipRange(75, dur, listOf(intro), emptySet()))           // a resume or a seek landed in its middle
        assertNull(autoSkipRange(61, dur, listOf(intro), setOf(intro)))         // skipped once already (◀ undid it, or seeking back)
        assertNull(autoSkipRange(61, dur, listOf(60L..300L), emptySet()))       // over 3 minutes: the button's job
        assertNull(autoSkipRange(15 * 60L + 1, dur, listOf(15 * 60L..15 * 60L + 80), emptySet()))   // after the first quarter
    }

    @Test fun `the Skip intro button shows inside the intro, not in its last seconds, not once passed`() {
        val intro = 60L..140L
        assertEquals(intro, skipButtonRange(100, listOf(intro), emptySet()))
        assertNull(skipButtonRange(138, listOf(intro), emptySet()))
        assertNull(skipButtonRange(59, listOf(intro), emptySet()))
        assertNull(skipButtonRange(100, listOf(intro), setOf(intro)))
    }

    @Test
    fun `download speed - over the last 3 seconds, and nothing downloading once nothing comes in`() {
        val m = SpeedMeter()
        assertEquals("one reading: not known yet", -1L, m.read(0, 0))
        assertEquals(1_000_000L, m.read(1_000, 125_000))          // 125 KB in a second
        assertEquals(1_000_000L, m.read(2_000, 250_000))
        m.read(3_000, 250_000)
        assertEquals("the last 3 seconds: 125 KB", 333_333L, m.read(4_000, 250_000))
        assertEquals("nothing in the last 3 seconds", 0L, m.read(5_000, 250_000))
        assertEquals("—", downloadText(-1))
        assertEquals("1.0 Mbps", downloadText(1_000_000))
        assertEquals("nothing downloading", downloadText(0))
    }
}
