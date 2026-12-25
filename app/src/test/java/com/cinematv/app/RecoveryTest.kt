package com.cinematv.app

import com.cinematv.app.player.ConnectionWatch
import com.cinematv.app.player.NET_TRIES
import com.cinematv.app.player.Recovery
import com.cinematv.app.player.loadMessage
import com.cinematv.app.player.netRetryWaitMs
import com.cinematv.app.player.recoveryFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the player does when playback fails or keeps stopping (until 1.65 inside its listener and its tick). */
class RecoveryTest {
    private fun step(
        network: Boolean = false, fromCinemana: Boolean = false, dropped: Boolean = false, tries: Int = 0,
        tvCopy: Boolean = false, subtitleOn: Boolean = false, index: Int = 0, count: Int = 1,
    ) = recoveryFor(network, fromCinemana, dropped, tries, { tvCopy }, subtitleOn, index, count)

    @Test fun `a dropped connection tries the same file again, waiting longer each time, eight times`() {
        assertEquals(Recovery.SameFileAgain(2_000), step(network = true))
        assertEquals(Recovery.SameFileAgain(8_000), step(network = true, tries = 3))
        assertEquals(Recovery.SameFileAgain(10_000), step(network = true, tries = 7))
        assertEquals(Recovery.GiveUp, step(network = true, tries = NET_TRIES))
        assertEquals(listOf(2_000L, 4_000L, 6_000L, 8_000L, 10_000L, 10_000L), (1..6).map(::netRetryWaitMs))
    }

    @Test fun `a subtitle read from Cinemana is let go before the connection is blamed, once`() {
        assertEquals(Recovery.WithoutSubtitle, step(network = true, fromCinemana = true, subtitleOn = true))
        assertEquals(Recovery.SameFileAgain(2_000), step(network = true, fromCinemana = true, dropped = true, subtitleOn = true))
    }

    @Test fun `a file that won't play drops the TV's copy first, then the subtitle, then goes one quality on`() {
        assertEquals(Recovery.WithoutTvCopy, step(tvCopy = true, subtitleOn = true, count = 3))
        assertEquals(Recovery.WithoutSubtitle, step(subtitleOn = true, count = 3))
        assertEquals(Recovery.NextQuality(1), step(subtitleOn = true, dropped = true, count = 3))
        assertEquals(Recovery.NextQuality(2), step(index = 1, count = 3))
        assertEquals(Recovery.GiveUp, step(index = 2, count = 3))
    }

    @Test fun `the TV's copy is looked for only when nothing before it applies`() {
        var asked = 0
        recoveryFor(network = true, subtitleFromCinemana = false, subtitleDropped = false, netTries = 0,
            canDropTvCopy = { asked++; true }, subtitleOn = false, streamIndex = 0, streamCount = 1)
        assertEquals(0, asked)
        recoveryFor(network = false, subtitleFromCinemana = false, subtitleDropped = false, netTries = 0,
            canDropTvCopy = { asked++; false }, subtitleOn = false, streamIndex = 0, streamCount = 1)
        assertEquals(1, asked)
    }

    @Test fun `three stops to load within two minutes, not right after a jump, call for a lower quality`() {
        val c = ConnectionWatch()
        assertFalse(c.loading(loading = true, playing = true, now = 10_000))
        assertFalse(c.loading(loading = false, playing = true, now = 11_000))
        assertFalse(c.loading(loading = true, playing = true, now = 60_000))
        c.sought(100_000)
        assertFalse(c.loading(loading = true, playing = true, now = 102_000))   // after the jump: not counted
        assertFalse(c.loading(loading = true, playing = false, now = 110_000))  // paused: not counted
        assertTrue(c.loading(loading = true, playing = true, now = 120_000))    // the third within two minutes
        assertEquals(3, c.stops)
        c.newQuality()
        assertFalse(c.loading(loading = true, playing = true, now = 125_000))
        assertFalse(c.loading(loading = true, playing = true, now = 300_000))   // the first ones have gone by
        assertEquals(5, c.stops)
        c.newTitle()
        assertEquals(0, c.stops)
    }

    @Test fun `stops further apart than two minutes don't add up`() {
        val c = ConnectionWatch()
        c.loading(loading = true, playing = true, now = 10_000)
        c.loading(loading = true, playing = true, now = 100_000)
        assertFalse(c.loading(loading = true, playing = true, now = 130_001))   // the first is 2 minutes old: gone
        assertTrue(c.loading(loading = true, playing = true, now = 135_000))
    }

    @Test fun `one stop longer than eight seconds also calls for a lower quality`() {
        val c = ConnectionWatch()
        c.loading(loading = true, playing = true, now = 10_000)
        assertFalse(c.stoppedTooLong(loading = true, now = 18_000))
        assertTrue(c.stoppedTooLong(loading = true, now = 18_001))
        assertFalse(c.stoppedTooLong(loading = false, now = 18_001))
        c.loading(loading = false, playing = true, now = 19_000)
        assertFalse(c.stoppedTooLong(loading = true, now = 40_000))             // that stop ended
    }

    @Test fun `tries start over after half a minute of playing, and with each title`() {
        val c = ConnectionWatch()
        c.failed(10_000); c.failed(14_000)
        assertEquals(2, c.tries)
        c.playing(44_000)
        assertEquals(2, c.tries)
        c.playing(44_001)
        assertEquals(0, c.tries)
        c.failed(50_000)
        c.newTitle()
        assertEquals(0, c.tries)
    }

    @Test fun `a title that couldn't load says why, with what failed under it`() {
        assertEquals("Can't reach Cinemana. Check the connection and try again.\n\u2066SocketException: Connection reset\u2069",
            loadMessage(java.net.SocketException("Connection reset")))
        assertTrue(loadMessage(java.io.EOFException("End of input at line 1 column 1 path \$")).startsWith("Cinemana sent an empty answer."))
        assertEquals("No playable files for this title", loadMessage(IllegalStateException("No playable files for this title")))
        assertEquals("Couldn't load this video\n\u2066RuntimeException: odd\u2069", loadMessage(RuntimeException("odd")))
    }
}
