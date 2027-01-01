package com.cinematv.app

import com.cinematv.app.perf.FrameRun
import com.cinematv.app.perf.Before
import com.cinematv.app.perf.Frames
import com.cinematv.app.perf.Moment
import com.cinematv.app.perf.Perf
import com.cinematv.app.perf.Repeats
import com.cinematv.app.perf.Spread
import com.cinematv.app.perf.Stall
import com.cinematv.app.perf.Stalls
import com.cinematv.app.perf.Start
import com.cinematv.app.perf.Stretch
import com.cinematv.app.perf.Timeline
import com.cinematv.app.perf.clock
import com.cinematv.app.perf.kindOf
import com.cinematv.app.perf.lasted
import com.cinematv.app.perf.middle
import com.cinematv.app.perf.missed
import com.cinematv.app.perf.share
import com.cinematv.app.perf.timeText
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.67's measuring (perf/): what it adds up is right, and only test builds have it. */
class PerfTest {
    private val hz60 = 16_683_350L
    private fun ms(n: Double) = (n * 1e6).toLong()

    @Test fun `times - the typical, the 95 percent and the worst`() {
        val s = Spread()
        assertNull(s.within(0.5f))
        for (i in 1..100) s.add(i.toFloat() - 0.5f)
        assertEquals(50f, s.within(0.5f)!!, 0f); assertEquals(95f, s.within(0.95f)!!, 0f)
        s.add(450f); s.add(2_340f); s.add(1_000_000f)
        assertEquals(1_000_000f, s.worst, 0f); assertEquals(103, s.count)
        // never more than the worst itself
        val one = Spread(); one.add(412f); assertEquals(412f, one.within(0.95f)!!, 0f)
    }

    @Test fun `missed refreshes - only while the app was busy`() {
        fun lost(work: Double, gap: Int, late: Double = 0.0) = missed(ms(work), gap * hz60, ms(late), hz60)
        assertEquals("in time", 0, lost(9.0, 1))
        assertEquals("a little over, the next right on time", 0, lost(20.0, 1))
        assertEquals("over by one", 1, lost(20.0, 2))
        assertEquals("nothing moving for a second", 0, lost(9.0, 60))
        assertEquals("over by one, then nothing moving", 1, lost(20.0, 60))
        assertEquals("a long one", 5, lost(98.0, 6))
        assertEquals("a long one, the next due right after it: counted once", 4, lost(98.0, 5, late = 4 * 16.68))
        assertEquals("busy with something else, between two easy frames", 5, lost(4.0, 6, late = 5 * 16.68))
        assertEquals("no rate known", 0, missed(ms(98.0), 6 * hz60, 0, 0))
    }

    @Test fun `frames are counted under their page, a miss under the page it began on`() {
        val run = FrameRun(); val home = Frames(); val title = Frames(); val all = Frames()
        run.next(0L, ms(10.0), 0, hz60, all, home)
        run.next(hz60, ms(40.0), 0, hz60, all, home)
        run.next(4 * hz60, ms(10.0), 0, hz60, all, title)        // two refreshes missed by Home's last
        assertEquals(2, home.dropped); assertEquals(0, title.dropped); assertEquals(2, all.dropped)
        assertEquals(1, home.slow); assertEquals(2, home.drawn); assertEquals(1, title.drawn); assertEquals(3, all.drawn)
        assertEquals(2f / 5f, all.droppedShare, 1e-6f)
        // late by two refreshes: that's part of how long it took
        run.next(7 * hz60, ms(10.0), 2 * hz60, hz60, all, title)
        assertEquals(2, title.dropped); assertEquals(1, title.slow); assertEquals(43.4f, title.times.worst, 0.1f)
        // cut (the page left, the counts cleared): the next frame blames nobody
        run.next(8 * hz60, ms(200.0), 0, hz60, all); run.cut()
        run.next(60 * hz60, ms(10.0), 0, hz60, all); assertEquals(4, all.dropped)
    }

    @Test fun `the starts kept are read back, a damaged one left out`() {
        val a = Start('C', 3_420, 610, 930, 2_760); val b = Start('W', 890)
        assertEquals(listOf(a, b), Start.list(a.kept() + ";broken;C,1,x,2,3;" + b.kept()))
        assertEquals(emptyList<Start>(), Start.list(null)); assertEquals(emptyList<Start>(), Start.list(""))
        assertEquals(3, middle(listOf(9, 1, 3))); assertNull(middle(emptyList()))
    }

    @Test fun `asked again - within ten minutes, by kind`() {
        val r = Repeats(withinMs = 600_000L, most = 3)
        r.asked(1, "a", 0); assertEquals(0, r.count)
        r.asked(1, "a", 599_000); r.asked(1, "a", 1_199_000); assertEquals(2, r.count)
        r.asked(1, "a", 1_800_000); assertEquals("over ten minutes since", 2, r.count)
        r.asked(2, "b", 1_800_000); r.asked(2, "b", 1_800_001); assertEquals(listOf("a" to 2, "b" to 1), r.top(5))
        // only so many are remembered: the longest unasked goes
        r.asked(3, "c", 1_800_002); r.asked(4, "d", 1_800_003); r.asked(1, "a", 1_800_004); assertEquals(3, r.count)
    }

    @Test fun `a request's kind has no number, name or file in it`() {
        assertEquals("cinemana/allVideoInfo/id", kindOf("cinemana.shabakaty.com", listOf("api", "android", "allVideoInfo", "id", "84211")))
        assertEquals("themoviedb/#/tv", kindOf("api.themoviedb.org", listOf("3", "tv", "1399")))
        assertEquals("cinemana/video/V", kindOf("cinemana.shabakaty.com", listOf("api", "android", "video", "V", "2", "video_title_search", "batman")))
        assertEquals("cnth2/#/#", kindOf("cnth2.shabakaty.com", listOf("m240", "3F2A_thumb.jpg")))
    }

    @Test fun `the same request is known again, signing in never looked at`() {
        fun form(v: String) = Request.Builder().url("https://a.b/api/history/").post(FormBody.Builder().add("userID", v).build()).build()
        assertEquals(Perf.identity(form("1")), Perf.identity(form("1"))); assertNotEquals(Perf.identity(form("1")), Perf.identity(form("2")))
        val get = Request.Builder().url("https://a.b/api/history/").build()
        assertNotEquals(Perf.identity(get), Perf.identity(form("1")))
        assertEquals(0L, Perf.identity(Request.Builder().url("https://a.b/core/connect/token").post(FormBody.Builder().add("password", "x").build()).build()))
        assertEquals(0L, Perf.identity(Request.Builder().url("https://a.b/api/login/").post(FormBody.Builder().add("password", "x").build()).build()))
        assertEquals("a body not read", 0L, Perf.identity(Request.Builder().url("https://a.b/x").post("{}".toRequestBody()).build()))
    }

    @Test fun `a long session stays in twelve stretches, nothing lost`() {
        val t = Timeline(most = 12)
        val minutes = 500
        for (i in 1..minutes) t.add(Stretch(i * 60_000L, 60_000L, 100 + i % 7, if (i % 2 == 0) 400 else 0, 6_000L, 100, 2, 1_000L))
        val s = t.stretches
        assert(s.size in 7..12) { "${s.size}" }
        assertEquals(minutes * 60_000L, s.last().untilMs); assertEquals(minutes * 60_000L, s.sumOf { it.lastedMs })
        assertEquals(minutes * 100, s.sumOf { it.drawn }); assertEquals(minutes * 1_000L, s.sumOf { it.bytes })
        assertEquals("each at its highest", 106, s.first().heapMb); assertEquals(400, s.first().totalMb); assertEquals(10, s.first().cpu)
        assert(s.dropLast(1).all { it.lastedMs == t.stretchMs })
        // as they really come, 60 to 65 seconds long: still as many each
        val real = Timeline(most = 12)
        for (i in 1..20) real.add(Stretch(i * 63_000L, 63_000L, 100, 0, 0, 0, 0, 0))
        assertEquals(List(10) { 126_000L }, real.stretches.map { it.lastedMs })
    }

    @Test fun `how the page writes them`() {
        assertEquals("—", timeText(null)); assertEquals("999 ms", timeText(999f)); assertEquals("3.4 s", timeText(3_420f))
        assertEquals("0 %", share(0f)); assertEquals("4.1 %", share(0.041f)); assertEquals("12 %", share(0.123f))
        assertEquals("2:05", clock(7_500_000L)); assertEquals("0:00", clock(0L))
        assertEquals("45 s", lasted(45_900L)); assertEquals("12 min", lasted(12 * 60_000L)); assertEquals("2 h 05 min", lasted(7_500_000L))
    }

    @Test fun `a frame's moment - by what came just before it`() {
        fun at(ms: Int) = ms * 1_000_000L + 1
        fun moment(made: Int, starting: Boolean = false, started: Int? = null, page: Int? = null, back: Boolean = false, arrow: Int? = null) =
            Before(starting, started?.let(::at) ?: 0, page?.let(::at) ?: 0, back, arrow?.let(::at) ?: 0).momentOf(at(made))
        assertEquals(Moment.STARTING to -1, moment(500, starting = true, page = 400))
        assertEquals(Moment.STARTED to 2_000, moment(3_000, started = 1_000, arrow = 2_900))
        assertEquals(Moment.BACK to 300, moment(10_300, started = 1_000, page = 10_000, back = true, arrow = 10_200))
        assertEquals(Moment.OPENING to 1_500, moment(11_500, page = 10_000))
        assertEquals(Moment.MOVING to 400, moment(12_000, page = 10_000, arrow = 11_600))
        assertEquals(Moment.IDLE to -1, moment(20_000, started = 1_000, page = 10_000, arrow = 11_600)); assertEquals(Moment.IDLE to -1, moment(20_000))
        assertEquals("made before the page came on: not its", Moment.MOVING to 200, moment(9_900, page = 10_000, arrow = 9_700))
    }

    @Test fun `stalls - the longest kept, all added up by moment, a cause named only when one part is over half`() {
        fun stall(total: Int, layout: Int = 0, sync: Int = 0, m: Moment = Moment.BACK) = Stall(m, 300, "home", total, 5, 10, layout, 5, sync)
        val s = Stalls(most = 3)
        s.add(stall(100, layout = 60)); s.add(stall(300, sync = 200)); s.add(stall(90)); s.add(stall(200, layout = 90, m = Moment.IDLE)); s.add(stall(85))
        assertEquals(listOf(300, 200, 100), s.longest.map { it.total })
        assertEquals("sync", 4, s.longest[0].most); assertNull("no one part", s.longest[1].most); assertEquals("layout", 2, s.longest[2].most)
        assertEquals("what's left is the graphics chip's and the wait for the screen", 80, s.longest[0].render); assertEquals(300, s.longest[0].parts.sum())
        assertEquals("those not listed too", listOf(4, 20, 40, 60, 20, 200, 235), s.of(Moment.BACK)); assertEquals(1, s.of(Moment.IDLE)[0]); assertEquals(List(7) { 0 }, s.of(Moment.MOVING))
    }

    @Test fun `only a test build measures`() {
        // (the build's own channel: GitHub runs these for test builds and for releases)
        assertEquals(BuildConfig.DEV_BUILD, Perf.on)
        if (!BuildConfig.VERSION_NAME.contains("-dev")) assertFalse(Perf.on)
    }
}
