package com.cinematv.app

import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.player.SubtitleFiles
import com.cinematv.app.player.cleanUrl
import com.cinematv.app.player.pickStream
import com.cinematv.app.player.resumeStepBackMs
import com.cinematv.app.player.usualRate
import org.junit.Assert.assertEquals
import org.junit.Test

/** The player's own rules: where a title goes on from, which copy it starts with, the frame rate, subtitle files. */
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

    @Test fun `the copy a title starts with - the show's last chosen quality, else 1080p or lower`() {
        val streams = copies("2160p", "1080p", "720p", "480p")
        assertEquals(2, pickStream(streams, qualityHeight = 720))
        assertEquals(1, pickStream(streams, qualityHeight = null))
        // the chosen quality isn't there for this title: 1080p or lower
        assertEquals(1, pickStream(streams, qualityHeight = 360))
        assertEquals(0, pickStream(copies("2160p", "1440p"), qualityHeight = null))
        assertEquals(0, pickStream(emptyList(), qualityHeight = 720))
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
}
