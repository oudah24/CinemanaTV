package com.cinematv.app

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.player.INDEX_BYTES
import com.cinematv.app.player.OneAtATime
import com.cinematv.app.player.Part
import com.cinematv.app.player.Piece
import com.cinematv.app.player.RoomEvictor
import com.cinematv.app.player.byteAt
import com.cinematv.app.player.fillFrom
import com.cinematv.app.player.fillPlan
import com.cinematv.app.player.indexRange
import com.cinematv.app.player.jumpAfterMs
import com.cinematv.app.player.keptEndMs
import com.cinematv.app.player.partBytes
import com.cinematv.app.player.pickedByHand
import com.cinematv.app.player.roomFor
import com.cinematv.app.player.startStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The videos kept on the TV: their room, what goes first, the order of the downloads; and what a start waits for. */
class VideoStoreTest {
    private val mb = 1L shl 20
    private val gb = 1L shl 30

    @Test fun `the room for videos - half of what's free, some always left to the TV`() {
        assertEquals(6 * gb, roomFor(free = 20 * gb, used = 0))
        assertEquals(2 * gb, roomFor(free = 3 * gb, used = gb))
        assertEquals(100 * mb, roomFor(free = 300 * mb, used = 100 * mb))     // 300 MB stay free
        assertEquals(0L, roomFor(free = 200 * mb, used = 0))
    }

    /** A cache that only takes spans out, telling the evictor as the real one does. */
    private class Held(val evictor: RoomEvictor) {
        val gone = ArrayList<String>()
        val cache: Cache = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Cache::class.java)) { me, m, a ->
            if (m.name == "removeSpan") { val s = a[0] as CacheSpan; gone += "${s.key}@${s.position}"; evictor.onSpanRemoved(me as Cache, s) }
            null
        } as Cache
        private val held = HashMap<String, CacheSpan>()
        fun add(key: String, position: Long, mb: Long, read: Long) =
            CacheSpan(key, position, mb shl 20, read, null).let { held["$key@$position"] = it; evictor.onSpanAdded(cache, it) }
        /** The player reads it. */
        fun touch(key: String, position: Long) {
            val old = held.getValue("$key@$position")
            evictor.onSpanTouched(cache, old, CacheSpan(key, position, old.length, old.lastTouchTimestamp + 1_000, null).also { held["$key@$position"] = it })
        }
    }

    @Test fun `what makes room - old videos, then the furthest episode, the one playing last`() {
        var free = 10_000 * mb; var now = 0L
        val e = RoomEvictor({ free }, { now }); val h = Held(e)
        h.add("old", 0, 100, 5); h.add("e1", 0, 100, 1); h.add("e2", 0, 100, 2); h.add("older", 0, 100, 3); h.add("now", 0, 100, 0); h.add("now", 9, 100, 4)
        e.onCacheInitialized()
        e.needed = listOf("now", "e1", "e2")
        e.onStartFile(h.cache, "now", 10, mb)
        assertEquals(emptyList<String>(), h.gone)
        // the TV's storage filled up meanwhile: seen within a minute (600 held, 300 free: 450; then 300 of 600)
        free = 300 * mb; now = 59_000
        e.onStartFile(h.cache, "now", 10, mb)
        assertEquals(emptyList<String>(), h.gone)
        now = 60_000
        e.onStartFile(h.cache, "now", 10, mb)
        assertEquals(listOf("older@0", "old@0"), h.gone)
        free = 0; now = 120_000
        e.onStartFile(h.cache, "now", 10, mb)
        assertEquals(listOf("older@0", "old@0", "e2@0", "e1@0", "now@9"), h.gone.take(5))   // (of the one playing, the furthest ahead)
    }

    /** The owner's TV, 26 Dec: a 4K film, "7 min" on the TV and "nothing downloading" ten minutes in. */
    @Test fun `a film too big for the room - what's been watched makes way, never what's coming`() {
        var free = 10_000 * mb; var now = 0L
        val e = RoomEvictor({ free }, { now }); val h = Held(e)
        // the start with the index (longer than 4 MB), two watched stretches (read just now), two ahead (written a while ago), a stretch after a jump back
        h.add("film", 0, 4, 90); h.add("film", 4 * mb, 2, 90); h.add("film", 20 * mb, 90, 91); h.add("film", 110 * mb, 100, 92)
        h.add("film", 400 * mb, 100, 10); h.add("film", 500 * mb, 100, 11)
        e.onCacheInitialized(); e.needed = listOf("film", "next"); e.watching(430 * mb, -1)
        h.add("next", 0, 5, 50); h.touch("film", 400 * mb)
        free = 300 * mb; now = 60_000                                     // room: 355 of the 410 held
        e.onStartFile(h.cache, "film", 600 * mb, 100 * mb)
        assertEquals(listOf("film@${20 * mb}", "film@${110 * mb}"), h.gone)
        // nothing left behind: the furthest ahead, the start kept
        free = 0; now = 120_000
        e.onStartFile(h.cache, "film", 600 * mb, mb)
        assertEquals(listOf("next@0", "film@${500 * mb}"), h.gone.subList(2, 4))
    }

    /** The owner's TV, 26 Dec 08:41: resumed at 32 min with the room full, "On the TV" stayed at 0.0 s for minutes. */
    @Test fun `a film resumed with the room full keeps what's downloaded, though the player hasn't read the TV's copy`() {
        val e = RoomEvictor({ 1_000 * mb }, { 0L }); val h = Held(e)
        for (i in 0L until 200L) h.add("film", 1_000 * mb + i * 5 * mb, 5, i)     // watched before: 1000 of the 1000 there's room for
        e.onCacheInitialized(); e.needed = listOf("film")
        // it plays from the internet at 2100, loaded to 2150; the download goes on from there
        e.watching(2_100 * mb, 2_150 * mb)
        for (i in 0L until 100L) {
            val at = 2_150 * mb + i * 5 * mb
            e.onStartFile(h.cache, "film", at, 5 * mb); h.add("film", at, 5, 1_000 + i)
        }
        assertEquals((0L until 100L).map { "film@${1_000 * mb + it * 5 * mb}" }, h.gone)
        // the same place told again says nothing new: the player reads the TV's copy now, further back after a jump
        h.touch("film", 1_600 * mb)
        e.watching(2_100 * mb, 2_150 * mb)
        e.onStartFile(h.cache, "film", 2_650 * mb, 60 * mb)
        assertEquals(10, h.gone.drop(100).count { it.substringAfter('@').toLong() < 1_600 * mb })
    }

    /** Where it's watched is worked out from the time: only about right. */
    @Test fun `what the player hasn't read yet doesn't count as watched`() {
        var free = 10_000 * mb; var now = 0L
        val e = RoomEvictor({ free }, { now }); val h = Held(e)
        for (i in 1L..5L) h.add("film", i * 100 * mb, 100, i)
        e.onCacheInitialized(); e.needed = listOf("film"); e.watching(500 * mb, -1)
        h.touch("film", 300 * mb)
        free = 300 * mb; now = 60_000                                     // room: 400 of the 500 held
        e.onStartFile(h.cache, "film", 600 * mb, 100 * mb)
        assertEquals(listOf("film@${100 * mb}", "film@${500 * mb}"), h.gone)
        // another film: where the last one was watched says nothing about it
        e.needed = listOf("other"); assertEquals(0L, e.watchedAt)
    }

    @Test fun `the download goes on from the first byte missing`() {
        val held = { at: Long -> if (at in 100L until 400L) 400L - at else 0L }
        assertEquals(400L, fillFrom(loadedTo = 100, watched = 50, total = 1_000, cached = held))
        assertEquals(400L, fillFrom(loadedTo = 100, watched = 320, total = 1_000, cached = held))    // played on from the TV's copy
        assertEquals(620L, fillFrom(loadedTo = 100, watched = 640, total = 1_000, cached = held))    // beyond it, by a jump
        assertEquals(400L, fillFrom(loadedTo = -1, watched = 320, total = 1_000, cached = held))
        assertEquals(1_000L, fillFrom(loadedTo = 1_000, watched = 900, total = 1_000, cached = held))
        assertEquals(0L, fillFrom(loadedTo = -1, watched = 0, total = 1_000) { 0L })
    }

    /** The owner's TV, 26 Dec 12:49: out of memory on a 4K film; 192 MB for the whole app, 144 of them the video's. */
    @Test fun `the video's memory follows the TV's, and it rests between loads`() {
        assertEquals(72 * mb, com.cinematv.app.player.videoMemory(192 * mb).toLong())
        assertEquals(48 * mb, com.cinematv.app.player.videoMemory(128 * mb).toLong())
        assertEquals("never more than the player's own", 144 * mb, com.cinematv.app.player.videoMemory(1_024 * mb).toLong())
        // 21.9 Mbps played, 43 coming in, half a second at a time
        val rest = com.cinematv.app.player.MemoryRest((72 * mb).toInt())
        val played = 21_900_000L / 16; var held = 0L; var most = 0L; var turns = 0; var rested = 0; var was = true
        for (step in 1..1_200) {
            val go = rest.loads(wants = held < 72 * mb, held = held.toInt(), aheadMs = held * 500 / played)
            if (go) held += 43_000_000L / 16 else rested++
            if (go != was) { turns++; was = go }
            if (step > 6) held = (held - played).coerceAtLeast(0L)
            most = maxOf(most, held)
        }
        assertTrue("$most", most <= 72 * mb + 43_000_000L / 16)
        assertTrue("rests $rested of 1200 half seconds", rested > 480)
        assertTrue("$turns turns in ten minutes", turns < 100)
        assertTrue("nearly empty: loads", rest.loads(true, (60 * mb).toInt(), 4_000))
    }

    @Test fun `while the cache reads what it holds, nothing goes`() {
        val e = RoomEvictor({ 0L }, { 0L }); val h = Held(e)
        h.add("a", 0, 500, 1); h.add("b", 0, 500, 2)
        assertEquals(emptyList<String>(), h.gone)
        e.onCacheInitialized()
        e.onStartFile(h.cache, "c", 0, mb)
        assertEquals("a@0", h.gone.first())
    }

    @Test fun `the order of the downloads - what's next here, the next one's beginning, the rest`() {
        assertEquals(listOf(Piece(0, Part.INDEX), Piece(0, Part.AHEAD), Piece(1, Part.START), Piece(0, Part.REST), Piece(1, Part.WHOLE),
            Piece(2, Part.START), Piece(3, Part.START), Piece(2, Part.WHOLE), Piece(3, Part.WHOLE)), fillPlan(3, autoplay = true))
        // nothing plays by itself: its beginning only, in case
        assertEquals(listOf(Piece(0, Part.INDEX), Piece(0, Part.AHEAD), Piece(1, Part.START), Piece(0, Part.REST)), fillPlan(3, autoplay = false))
        assertEquals(listOf(Piece(0, Part.INDEX), Piece(0, Part.AHEAD), Piece(0, Part.REST)), fillPlan(0, autoplay = true))
        // a 45-minute episode of 2 GB: a third ahead, its beginning small, with room for its index
        assertEquals(2 * gb / 3, partBytes(Part.AHEAD, 2 * gb, 45 * 60_000L))
        assertEquals(16 * INDEX_BYTES, partBytes(Part.START, 2 * gb, 45 * 60_000L))
        assertEquals(2 * INDEX_BYTES, partBytes(Part.START, 100 * mb, 45 * 60_000L))
        assertEquals(3 * mb, partBytes(Part.START, 3 * mb, 45 * 60_000L))
    }

    @Test fun `how far the file is on the TV, on from what the player holds`() {
        assertEquals(500L, byteAt(30_000, 60_000, 1_000))
        assertEquals(45_000L, keptEndMs(at = 500, kept = 250, total = 1_000, durationMs = 60_000))
        assertEquals(0L, keptEndMs(at = 500, kept = -200, total = 1_000, durationMs = 60_000))   // a gap there
        assertEquals(60_000L, keptEndMs(at = 500, kept = 500, total = 1_000, durationMs = 60_000))
        assertEquals(60_000L, keptEndMs(at = 1_000, kept = 0, total = 1_000, durationMs = 60_000))   // the player has it to its end
    }

    @Test fun `where an MP4's index is`() {
        fun box(type: String, size: Long) = byteArrayOf((size shr 24).toByte(), (size shr 16).toByte(), (size shr 8).toByte(), size.toByte()) + type.toByteArray()
        val pad = ByteArray(24)
        assertEquals(32L..3_000_031L, indexRange(box("ftyp", 32) + pad + box("moov", 3_000_000) + pad, 900_000_000))
        // after the pictures (their length in 8 bytes: over 4 GB is written so)
        val wide = box("mdat", 1) + byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0)
        assertEquals((32 + (1L shl 32)) until 5_000_000_000L, indexRange(box("ftyp", 32) + pad + wide, 5_000_000_000L))
        assertNull(indexRange(box("ftyp", 32) + pad + box("moov", 3_000_000) + pad, 1_000))     // cut short
        assertNull(indexRange("#EXTM3U\n#EXT-X-VERSION:3\n".toByteArray(), 500))
        assertNull(indexRange(ByteArray(0), 0))
    }

    private val files = listOf("2160p", "1080p", "720p", "480p").map { TranscodedFile(resolution = it) }

    @Test fun `the next episode starts in what the connection keeps up, and is got ready in the same`() {
        fun start(picked: Int?, atMost: Int, whole: Int = -1) = startStream(files, picked, 1080, atMost) { it == whole }
        assertEquals(1, start(null, Int.MAX_VALUE))
        assertEquals(2, start(null, 720))
        assertEquals(2, start(1080, 720))                 // the usual one picked for the show: as if none were
        assertEquals(1, start(null, 720, whole = 1))      // its usual file is on the TV already
        assertEquals(3, start(480, 720))                  // picked by hand: that
        assertEquals(0, startStream(files, 2160, 1080, 720) { false })
        // nothing that low: the lowest there is; nothing lower at all: the usual
        assertEquals(1, startStream(files.take(2), null, 2160, 720) { false })
        assertEquals(0, startStream(files.take(1), null, 2160, 720) { false })
        assertTrue(pickedByHand(files, 480, 1080)); assertFalse(pickedByHand(files, 1080, 1080)); assertFalse(pickedByHand(files, 0, 1080))
        assertFalse(pickedByHand(files, 360, 1080))       // not among this title's
    }

    @Test fun `a jump waits out a held button only when its place must be opened`() {
        assertTrue(jumpAfterMs(here = false) > 500)
        assertTrue(jumpAfterMs(here = true) < 300)
    }

    /** Until 1.66 a slow subtitle held up the picture for as long as it took, its time limit unheeded. */
    @Test fun `giving up on a slow download doesn't wait for it, and asking twice downloads once`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val one = OneAtATime<Int> { scope }
        val slow = CompletableDeferred<Int>()
        var runs = 0
        val a = async { one.get("k") { runs++; java.util.concurrent.TimeUnit.MILLISECONDS.sleep(600); slow.await() } }
        kotlinx.coroutines.delay(100)
        val t = System.nanoTime()
        assertNull(withTimeoutOrNull(100) { one.get("k") { runs++; 0 } })
        assertTrue((System.nanoTime() - t) / 1_000_000 < 400)
        slow.complete(7)
        assertEquals(7, a.await())
        assertEquals(1, runs)
        assertEquals(8, one.get("k") { 8 })               // done: asked again, it's downloaded again
        scope.cancel()
    }
}
