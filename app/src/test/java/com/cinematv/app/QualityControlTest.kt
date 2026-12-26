package com.cinematv.app

import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.player.ConnectionWatch
import com.cinematv.app.player.QualityControl
import com.cinematv.app.player.Reading
import com.cinematv.app.player.bitrateOf
import com.cinematv.app.player.emptyIn
import com.cinematv.app.player.lowerFor
import com.cinematv.app.player.waitAhead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The quality decisions (QualityControl.kt), alone and in a small stand-in for the player: half-second steps, the app's
 * own loading rules (rests at 90 s ahead, loads again at 30, starts at 1.5, goes on after a stop at 3), the background
 * download while it rests, 1.5 s to open a file. The same connection is played with 1.65's rule and with 1.66's. The
 * numbers are the stand-in's, not the TV's.
 */
class QualityControlTest {
    private val files = listOf("1080p", "720p", "480p", "360p").map { TranscodedFile(resolution = it) }
    private val rates = listOf(6_000_000L, 3_000_000L, 1_500_000L, 800_000L)
    private val mbps = 1_000_000.0

    private class Played(val waitedS: Double, val stops: Int, val changes: List<Pair<Int, Int>>, val height: Double, val end: Int) {
        override fun toString() = "waited %.1f s, %d stops, changes %s, average %.0fp".format(waitedS, stops, changes, height)
    }

    /** Plays [minutes] of a video [ofMinutes] long over a connection of [link] bits a second at each second. */
    private fun play(
        new: Boolean, minutes: Int = 10, ofMinutes: Int = 100, known: Boolean = true, onTv: Boolean = false,
        byHand: Boolean = false, speed: Float = 1f, indexBytes: Long = 0L, rest: Pair<Int, Int> = 90_000 to 30_000, link: (Int) -> Double,
    ): Played {
        val dur = ofMinutes * 60_000L
        val watch = ConnectionWatch().apply { sought(-10_000) }
        val control = QualityControl().apply { newTitle(1080, byHand, 0L) }
        var file = 0
        val kept = LongArray(files.size).also { if (onTv) it[0] = dur }
        var pos = 0.0; var edge = 0.0; var openUntil = 1_500L
        var loading = true; var playing = false; var started = false; var shown = false; var askedAtStop = false
        var readBytes = 0L; var downBytes = 0L
        var waited = 0L; var stops = 0; var heights = 0.0; var n = 0
        val changes = ArrayList<Pair<Int, Int>>()
        // each file's index is read before anything plays from it ([indexBytes]); got ready ahead: beside the player
        val index = LongArray(files.size) { indexBytes }
        var now = 0L
        while (now < minutes * 60_000L && pos < dur - 1) {
            now += 500
            var bps = link((now / 1000).toInt())
            // loading
            val fromTv = kept[file] > edge
            if (edge - pos >= rest.first || edge >= dur) loading = false else if (edge - pos < rest.second) loading = true
            val ready = control.preparing
            if (new && ready != null && index[ready] > 0) {
                index[ready] -= (bps / 32).toLong(); readBytes += (bps / 32).toLong(); bps /= 2
            }
            if (loading && now > openUntil && index[file] > 0) index[file] -= (bps / 16).toLong()
            else if (loading && now > openUntil) {
                if (fromTv) edge = minOf(kept[file].toDouble(), edge + 30_000)
                else { readBytes += (bps / 16).toLong(); edge = minOf(dur.toDouble(), edge + bps * 500 / rates[file]) }
            } else if (!loading && bps > 0 && maxOf(kept[file].toDouble(), edge) < dur) {
                downBytes += (bps / 16).toLong()
                kept[file] = minOf(dur.toDouble(), maxOf(kept[file].toDouble(), edge) + bps * 500 / rates[file]).toLong()
            }
            // playing
            val ahead = edge - pos
            if (!playing && now > openUntil && (ahead >= (if (started) 3_000 else 1_500) || edge >= dur)) {
                playing = true; started = true; shown = true
                watch.loading(loading = false, playing = true, now = now)
            }
            if (playing) {
                pos = minOf(edge, pos + 500 * speed)
                if (edge - pos < 1 && edge < dur) {
                    playing = false; stops++
                    askedAtStop = watch.loading(loading = true, playing = true, now = now)
                }
            } else if (shown) waited += 500
            heights += files[file].height; n++
            // deciding
            val to = if (new) control.step(
                Reading(now, pos.toLong(), dur, edge.toLong(), if (kept[file] > pos) kept[file] else 0L, speed, loading,
                    fromNetwork = !fromTv, playerBytes = readBytes, downloadBytes = downBytes,
                    stoppedMs = watch.stoppedFor(!playing, now), stoppedTooLong = watch.stoppedTooLong(!playing, now),
                    threeStops = watch.threeStops(now), openMs = 1_500L),
                files, file, if (known) rates else rates.map { 0L },
            ) else if (bps > 0 && (askedAtStop || watch.stoppedTooLong(!playing, now))) (file + 1).takeIf { it < files.size } else null   // 1.65's rule
            askedAtStop = false
            if (to != null) {
                control.changed(files[file].height, files[to].height, now)
                changes += (now / 1000).toInt() to files[to].height
                file = to; edge = pos; playing = false; started = false; loading = true; openUntil = now + 1_500
                watch.sought(now); watch.newQuality()
            }
        }
        return Played(waited / 1000.0, stops, changes, heights / n, files[file].height)
    }

    private fun old(minutes: Int = 10, onTv: Boolean = false, link: (Int) -> Double) = play(false, minutes, onTv = onTv, link = link)
    private fun new(minutes: Int = 10, onTv: Boolean = false, link: (Int) -> Double) = play(true, minutes, onTv = onTv, link = link)

    // ---- the same connections, 1.65's rule and 1.66's

    @Test fun `a connection that keeps up - the highest quality, untouched`() {
        for (bps in listOf(6.6, 9.0, 20.0, 80.0)) {
            val n = new(30) { bps * mbps }
            assertEquals("$bps: $n", emptyList<Pair<Int, Int>>(), n.changes)
            assertEquals(0.0, n.waitedS, 0.0)
        }
        // unsteady, but enough on the whole
        val n = new(30) { if (it / 15 % 2 == 0) 14 * mbps else 4 * mbps }
        assertEquals("$n", emptyList<Pair<Int, Int>>(), n.changes)
        // short breaks
        assertEquals(emptyList<Pair<Int, Int>>(), new(20) { if (it % 20 < 14) 12 * mbps else 0.0 }.changes)
    }

    /** 4K on a TV with 192 MB: 72 MB of it are 26 s of 21.9 Mbps, loading again at 19 (as a share of these files, here). */
    @Test fun `less loaded ahead in memory - the same decisions`() {
        val less = 26_000 to 19_000
        for (bps in listOf(9.0, 12.0, 20.0)) assertEquals(emptyList<Pair<Int, Int>>(), play(true, 30, rest = less) { bps * mbps }.changes)
        assertEquals(emptyList<Pair<Int, Int>>(), play(true, 20, rest = less) { if (it % 20 < 14) 12 * mbps else 0.0 }.changes)
        for (bps in listOf(4.0, 1.0)) {
            assertEquals("$bps", new(30) { bps * mbps }.toString(), play(true, 30, rest = less) { bps * mbps }.toString())
        }
    }

    @Test fun `too slow a connection - one change, before the stops, and less waiting than before`() {
        for (bps in listOf(5.6, 4.0, 1.0)) {
            val o = old(30) { bps * mbps }; val n = new(30) { bps * mbps }
            assertEquals("$bps: $n", 1, n.changes.size)
            assertTrue("$bps: was $o, is $n", n.waitedS <= o.waitedS / 2 && n.stops < o.stops)
        }
        // straight to what it can carry, not a step at a time
        assertEquals(360, new { 1 * mbps }.changes.single().second)
        assertEquals(720, new { 4 * mbps }.changes.single().second)
    }

    @Test fun `a connection that collapses - changed in time, once`() {
        val link = { t: Int -> if (t < 60) 20 * mbps else 2.2 * mbps }
        val o = old(link = link); val n = new(link = link)
        assertEquals("$n", listOf(480), n.changes.map { it.second })
        assertEquals("$n", 0, n.stops)
        assertTrue("was $o, is $n", n.waitedS < o.waitedS / 5)
        // not sooner than it must: what was loaded plays first
        assertTrue("$n", n.changes.single().first > 200)
    }

    @Test fun `no connection at all - no change, it goes on in the same quality`() {
        assertEquals(emptyList<Pair<Int, Int>>(), new { if (it in 5..170) 0.0 else 20 * mbps }.changes)
        assertEquals(emptyList<Pair<Int, Int>>(), new { if (it in 120..500) 0.0 else 9 * mbps }.changes)
        // break after break just after the start (1.65 waited 34 s, build 227 57.5 s)
        val link = { t: Int -> if (t in 10..30 || t in 40..60 || t in 70..95) 0.0 else 9 * mbps }
        val o = old(link = link); val n = new(link = link)
        assertTrue("was $o, is $n", n.waitedS <= 40 && n.stops < o.stops)
    }

    @Test fun `a connection that keeps breaking off - the quality that outlasts the breaks, from the second one on`() {
        // build 227 kept the quality and waited 226 and 301 s
        for ((period, minutes) in listOf(60 to 15, 120 to 20)) {
            val n = new(minutes) { if (it % period < period / 2) 9 * mbps else 0.0 }
            assertEquals("$n", listOf(720), n.changes.map { it.second })
            assertTrue("$n", n.changes[0].first >= period * 3 / 2 && n.waitedS < period + 10)
        }
        // fast enough between its breaks to outlast them: untouched
        assertEquals(emptyList<Pair<Int, Int>>(), new(20) { if (it % 80 < 40) 15 * mbps else 0.0 }.changes)
        assertEquals(emptyList<Pair<Int, Int>>(), new(30) { if (it in 10..30 || it in 40..60 || it in 70..95) 0.0 else 20 * mbps }.changes)
        // by hand: stays
        assertEquals(emptyList<Pair<Int, Int>>(), play(true, byHand = true) { if (it % 60 < 30) 9 * mbps else 0.0 }.changes)
    }

    @Test fun `not up again soon after a break that stopped the video`() {
        val c = QualityControl().apply { newTitle(1080, false, 0L); changed(1080, 480, 0L) }
        // stopped for 10 s with nothing coming, then 20 Mbps
        val good = { t: Int -> reading(t, player = 20 * mbps, loading = true) }
        (1..20).forEach { c.step(good(it), files, 2, rates) }
        (21..40).forEach { c.step(good(20).copy(now = it * 500L, stoppedMs = (it - 20) * 500L), files, 2, rates) }
        val up = (41..2_000).first { c.step(good(it), files, 2, rates) != null } * 500L
        assertTrue("up at $up ms", up in 200_000L..205_000L)
    }

    @Test fun `the new file's index read beforehand - the picture holds for less at a change`() {
        val link = { t: Int -> if (t < 60) 20 * mbps else 2.2 * mbps }
        val o = play(false, indexBytes = 3_000_000L, link = link); val n = play(true, indexBytes = 3_000_000L, link = link)
        // 1.65: 52 s; build 227, reading it only then: 13.5 s
        assertEquals("$n", listOf(480), n.changes.map { it.second })
        assertTrue("was $o, is $n", n.waitedS < 5 && n.stops == 0)
    }

    @Test fun `the next episode - as low as this one had to go, until the connection has recovered`() {
        val c = QualityControl().apply { newTitle(1080, false, 0L) }
        assertEquals(Int.MAX_VALUE, c.nextAtMost(files, 0))
        c.changed(1080, 480, 0L)
        assertEquals(480, c.nextAtMost(files, 2))
        // the connection carries 1080p again, though too near the end to change now: the next one starts in it
        (1..200).forEach { t -> assertNull(c.step(reading(t, downloads = 20 * mbps).let { it.copy(durationMs = it.positionMs + 300_000L) }, files, 2, rates)) }
        assertEquals(Int.MAX_VALUE, c.nextAtMost(files, 2))
        // it slows again
        c.changed(1080, 720, 200_000L)
        assertEquals(720, c.nextAtMost(files, 1))
        // picked by hand: no limit of ours
        assertEquals(Int.MAX_VALUE, c.apply { picked() }.nextAtMost(files, 2))
        // another episode, started in 480p of its 1080: still limited
        assertEquals(480, QualityControl().apply { newTitle(1080, false, 0L) }.nextAtMost(files, 2))
    }

    @Test fun `a connection that recovers - the first quality again, once it has held`() {
        val link = { t: Int -> if (t < 240) 3.5 * mbps else 25 * mbps }
        val o = old(40, link = link); val n = new(40, link = link)
        assertEquals("$n", listOf(480, 1080), n.changes.map { it.second })
        assertTrue("$n", n.changes[1].first >= 300)
        assertTrue("was $o, is $n", n.end == 1080 && n.height > o.height + 200 && n.waitedS < o.waitedS)
        // not with little left to watch, and only as far as it carries with room to spare
        assertEquals(1, play(true, 14, ofMinutes = 14, link = link).changes.size)
        assertEquals(listOf(480, 720), new(40) { if (it < 240) 3.5 * mbps else 8 * mbps }.changes.map { it.second })
    }

    @Test fun `a connection that keeps failing - fewer and fewer changes`() {
        // good long enough to go up, then bad long enough to come down, for an hour and a half
        val n = new(90) { if (it % 600 < 270) 1.9 * mbps else 14 * mbps }
        val every = 2 * 90 / 10
        assertTrue("$n", n.changes.size <= every / 2)
        n.changes.zipWithNext { a, b -> assertTrue("$n", b.first - a.first >= 100) }
    }

    @Test fun `the file is on the TV - nothing changes, connection or not`() {
        for (l in listOf(0.0, 0.5, 20.0)) {
            val n = new(onTv = true) { l * mbps }
            assertTrue("$n", n.changes.isEmpty() && n.waitedS == 0.0)
        }
    }

    @Test fun `a quality picked by hand stays`() {
        assertEquals(emptyList<Pair<Int, Int>>(), play(true, byHand = true) { 4 * mbps }.changes)
    }

    @Test fun `sizes not known - judged by how the video itself comes in, one quality at a time`() {
        assertEquals(720, play(true, 30, known = false) { 4 * mbps }.changes.first().second)
        assertEquals(emptyList<Pair<Int, Int>>(), play(true, 30, known = false) { 9 * mbps }.changes)
    }

    @Test fun `played faster it needs more`() {
        assertEquals(emptyList<Pair<Int, Int>>(), play(true, 30) { 9 * mbps }.changes)
        assertEquals(720, play(true, 30, speed = 2f) { 9 * mbps }.changes.first().second)
    }

    // ---- the parts

    private fun reading(t: Int, player: Double = 0.0, downloads: Double = 0.0, loading: Boolean = false) = Reading(
        now = t * 500L, positionMs = t * 500L, durationMs = 6_000_000L, bufferedToMs = t * 500L + 60_000L, loading = loading,
        fromNetwork = loading, playerBytes = (player * t / 16).toLong(), downloadBytes = (downloads * t / 16).toLong(),
    )

    /** At 480p, two and a half minutes of [each] reading: the change asked for, if any. */
    private fun QualityControl.rises(each: (Int) -> Reading): Int? = (1..1_000).firstNotNullOfOrNull { step(each(it), files, 2, rates) }

    @Test fun `the background download shows a recovered connection, the TV's copy doesn't`() {
        fun control() = QualityControl().apply { newTitle(1080, false, 0L); changed(1080, 480, 0L) }
        assertEquals(0, control().rises { reading(it, downloads = 20 * mbps) })
        assertNull(control().rises { reading(it, loading = false) })                    // resting, or read from the TV
        assertEquals(1, control().rises { reading(it, downloads = 5 * mbps) })          // as far as it carries: 720p
        // the whole file is on the TV already: it plays to its end whatever comes, so it stays
        assertNull(control().rises { reading(it, downloads = 20 * mbps).copy(keptToMs = 6_000_000L) })
        // a file this TV can't play isn't gone back to
        assertEquals(1, control().apply { cantPlayAbove(720) }.rises { reading(it, downloads = 20 * mbps) })
        assertNull(control().apply { picked() }.rises { reading(it, downloads = 20 * mbps) })
    }

    @Test fun `a jump goes up again with less left to watch, as the file is opened there anyway`() {
        val c = QualityControl().apply { newTitle(1080, false, 0L); changed(1080, 480, 0L) }
        // 5 minutes left: not while playing...
        val near = { t: Int -> reading(t, downloads = 20 * mbps).let { it.copy(durationMs = it.positionMs + 300_000L) } }
        assertNull(c.rises(near))
        // ...but at a jump, with 4 left; not with one
        assertEquals(0, c.atJump(560_000L, files, 2, rates))
        assertNull(c.atJump(740_000L, files, 2, rates))
    }

    @Test fun `went up and had to come down soon - the next time it waits four times as long`() {
        fun waited(fails: Int): Long {
            val c = QualityControl().apply { newTitle(1080, false, 0L) }
            repeat(fails) { c.changed(480, 1080, 100L); c.changed(1080, 480, 200L) }
            return (1..2_000).first { c.step(reading(it, downloads = 20 * mbps), files, 2, rates) != null } * 500L
        }
        assertEquals(120_000L, waited(0))
        assertEquals(480_500L, waited(1))
    }

    @Test fun `going down is judged by what the player itself gets, not the downloads beside it`() {
        val c = QualityControl().apply { newTitle(1080, false, 0L) }
        // nearly empty and draining: 1 Mbps for the player, 20 beside it
        fun low(t: Int) = reading(t, player = 1 * mbps, downloads = 20 * mbps, loading = true).let { it.copy(bufferedToMs = it.positionMs + 40_000L - 200L * t) }
        assertEquals(3, (1..200).firstNotNullOf { c.step(low(it), files, 0, rates) })
    }

    @Test fun `a stop of a few seconds on a good connection changes nothing`() {
        val c = QualityControl().apply { newTitle(1080, false, 0L) }
        assertNull((1..100).firstNotNullOfOrNull { t ->
            c.step(reading(t, player = 9 * mbps, loading = true).copy(bufferedToMs = t * 750L, positionMs = t * 500L, stoppedMs = 5_000L), files, 0, rates)
        })
        // paused: nothing either, whatever the connection
        assertNull((101..300).firstNotNullOfOrNull { t ->
            c.step(reading(t, player = 1 * mbps, loading = true).copy(positionMs = 50_000L, bufferedToMs = 51_000L, wantsToPlay = false), files, 0, rates)
        })
    }

    @Test fun `the sums - bitrate, waiting ahead, time until empty, the quality to go down to`() {
        assertEquals(8_000_000L, bitrateOf(6_000_000_000L, 6_000_000L))
        assertEquals(0L, bitrateOf(0L, 6_000_000L)); assertEquals(0L, bitrateOf(5_000L, 6_000_000L)); assertEquals(0L, bitrateOf(5L, 0L))
        assertEquals(0.0, waitAhead(1.2, 0L, 600_000L, 1f), 0.0)
        assertEquals(290_000 / 0.8 - 300_000, waitAhead(0.8, 10_000L, 6_000_000L, 1f), 1.0)
        assertEquals(0.0, waitAhead(0.5, 10_000L, 15_000L, 1f), 0.0)                    // so near its end, it makes it
        assertEquals(20_000.0, emptyIn(0.5, 10_000L, 1f), 1.0)
        assertEquals(Double.POSITIVE_INFINITY, emptyIn(1.0, 10_000L, 1f), 0.0)
        assertEquals(1, lowerFor(4 * mbps, 1f, files, 0, rates))
        assertEquals(3, lowerFor(0.2 * mbps, 1f, files, 0, rates))
        assertNull(lowerFor(4 * mbps, 1f, files, 3, rates))
    }
}
