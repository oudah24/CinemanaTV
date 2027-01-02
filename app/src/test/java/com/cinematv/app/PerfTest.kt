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
import com.cinematv.app.perf.Tick
import com.cinematv.app.perf.Ticks
import com.cinematv.app.perf.Timeline
import com.cinematv.app.perf.Work
import com.cinematv.app.perf.WorkKind
import com.cinematv.app.perf.WorkSums
import com.cinematv.app.perf.clock
import com.cinematv.app.perf.kindOf
import com.cinematv.app.perf.lasted
import com.cinematv.app.perf.middle
import com.cinematv.app.perf.missed
import com.cinematv.app.perf.ownName
import com.cinematv.app.perf.share
import com.cinematv.app.perf.timeText
import com.cinematv.app.perf.workIn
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

    @Test fun `stalls - the longest kept, all added up by moment`() {
        fun stall(total: Int, layout: Int = 0, sync: Int = 0, m: Moment = Moment.BACK, queued: Int = 0) = Stall(m, 300, "home", total, 5, 10, layout, sync, queued)
        val s = Stalls(most = 3)
        s.add(stall(100, layout = 65)); s.add(stall(300, sync = 200, queued = 7)); s.add(stall(90)); s.add(stall(200, layout = 90, m = Moment.IDLE)); s.add(stall(85))
        assertEquals(listOf(300, 200, 100), s.longest.map { it.total })
        assertEquals("what's left is the graphics chip's and the wait for the screen", 85, s.longest[0].render); assertEquals(300, s.longest[0].parts.sum())
        assertEquals("those not listed too", listOf(4, 20, 40, 65, 200, 250, 7), s.of(Moment.BACK)); assertEquals(1, s.of(Moment.IDLE)[0]); assertEquals(List(7) { 0 }, s.of(Moment.MOVING))
    }

    @Test fun `stalls - waiting for the frame before is that one's time, not counted twice`() {
        // the one before worked until 300; this one was due at 100 and waited 250: 200 of it for that one
        assertEquals(200L, Stall.ofBefore(beforeEnded = 300, due = 100, wait = 250))
        assertEquals("never more than it waited", 250L, Stall.ofBefore(beforeEnded = 900, due = 100, wait = 250))
        assertEquals("the one before long done", 0L, Stall.ofBefore(beforeEnded = 50, due = 100, wait = 250))
        assertEquals("no frame before", 0L, Stall.ofBefore(beforeEnded = 0, due = 100, wait = 250))
    }

    private fun at(cls: String, method: String) = StackTraceElement(cls, method, null, -1)

    @Test fun `the app's thread - what it's doing is told from where it stands in the code`() {
        assertNull("waiting for something to do", workIn(arrayOf(at("android.os.MessageQueue", "nativePollOnce"), at("android.os.MessageQueue", "next"), at("android.os.Looper", "loop"))))
        assertNull(workIn(emptyArray()))
        val compose = arrayOf(at("androidx.compose.runtime.ComposerImpl", "start"), at("com.cinematv.app.ui.components.BannersKt", "BannerArt"), at("com.cinematv.app.ui.components.BannersKt\$WideCard\$2\$1", "invoke"))
        val inList = compose + arrayOf(at("androidx.compose.ui.layout.LayoutNodeSubcompositionsState", "subcompose"), at("androidx.compose.ui.layout.SubcomposeLayoutState", "x"))
        assertEquals(Work(WorkKind.CARDS, "BannerArt"), workIn(inList))
        assertEquals("made ahead, though a list's card too", WorkKind.AHEAD, workIn(inList + at("androidx.compose.foundation.lazy.layout.AndroidPrefetchScheduler", "run"))!!.kind)
        assertEquals(WorkKind.REMAKING, workIn(compose + at("androidx.compose.runtime.Recomposer", "performRecompose"))!!.kind)
        assertEquals(Work(WorkKind.COROUTINE, "HomeViewModel.load"), workIn(arrayOf(at("java.util.ArrayList", "add"), at("com.cinematv.app.ui.screens.HomeViewModel\$load\$1", "invokeSuspend"), at("kotlinx.coroutines.DispatchedTask", "run"))))
        assertEquals("none of the app's own: Android's, by name", Work(WorkKind.OTHER, "Choreographer.doFrame"), workIn(arrayOf(at("java.lang.Object", "wait"), at("android.view.Choreographer", "doFrame"))))
    }

    @Test fun `the app's own functions are named as in the code`() {
        assertEquals("BannerArt", ownName(at("com.cinematv.app.ui.components.BannersKt", "BannerArt")))
        assertEquals("WideCard", ownName(at("com.cinematv.app.ui.components.BannersKt\$WideCard\$2\$1", "invoke")))
        assertEquals("PosterWarmer.prepare", ownName(at("com.cinematv.app.ui.components.PosterWarmer\$prepare\$1", "invokeSuspend")))
        assertEquals("Library.marks", ownName(at("com.cinematv.app.data.repo.Library", "marks")))
        assertNull("a part the build made, under any name", ownName(at("com.cinematv.app.player.ConnectionWatch\$\$ExternalSyntheticLambda0", "invoke")))
        assertNull("several put in one by the build", ownName(at("com.cinematv.app.player.WatchRecord\$save\$1", "invokeSuspend")) { true })
        assertEquals("the next one in the code is named instead", "HomeSection", workIn(arrayOf(at("com.cinematv.app.NetworkFade", "getCacheValue"), at("com.cinematv.app.ui.screens.HomeSectionKt", "HomeSection"), at("androidx.compose.runtime.Recomposer", "x"))) { it.endsWith("NetworkFade") }!!.own)
        assertNull("the measuring itself", ownName(at("com.cinematv.app.perf.Perf", "key"))); assertNull(ownName(at("androidx.compose.ui.node.LayoutNode", "place")))
    }

    @Test fun `the watch - what was seen within a stall, and how long no processor was free`() {
        val a = Work(WorkKind.CARDS, "a"); val b = Work(WorkKind.DRAWING, "b")
        fun t(ms: Int) = ms * 1_000_000L
        val ticks = Ticks()
        ticks.add(Tick(t(30), 30f, 30f, 0f, a)); ticks.add(Tick(t(60), 30f, 20f, 10f, b)); ticks.add(Tick(t(90), 30f, 15f, 15f, b)); ticks.add(Tick(t(120), 30f, 1f, 0f, null))
        assertEquals(b to 25, ticks.between(t(0), t(120)))
        assertEquals("only what's within it", a to 0, ticks.between(t(0), t(30)))
        assertEquals("part of a tick, by its share", a to 5, ticks.between(t(10), t(45)))
        assertEquals("not looked at", null to 0, ticks.between(t(500), t(600)))
        val sums = WorkSums(most = 2)
        sums.add(a, Moment.IDLE, 30f); sums.add(b, Moment.BACK, 90f); sums.add(a, Moment.BACK, 20f); sums.add(Work(WorkKind.KEYS, "c"), Moment.IDLE, 500f)
        assertEquals("the longest first; no more kinds than there's room for", listOf(b, a), sums.top(5).map { it.first })
        assertEquals(30, sums.top(5)[1].second[Moment.IDLE.ordinal]); assertEquals(20, sums.top(5)[1].second[Moment.BACK.ordinal])
    }

    @Test fun `a change at rest - told by what made it, in Compose and in the app`() {
        val state = arrayOf(at("java.lang.Throwable", "<init>"), at("androidx.compose.runtime.snapshots.SnapshotKt", "notifyWrite"), at("androidx.compose.runtime.SnapshotMutableStateImpl", "setValue"))
        val pulse = state + at("androidx.compose.animation.core.InfiniteTransition\$TransitionAnimationState", "setValue") + at("androidx.compose.runtime.Recomposer", "performRecompose")
        assertEquals("InfiniteTransition.setValue", com.cinematv.app.perf.changedBy(pulse) { false })
        val own = state + at("com.cinematv.app.ui.components.BadgePlace", "setAt") + at("androidx.compose.runtime.Composer", "invoke")
        assertEquals("Composer.invoke · BadgePlace.setAt", com.cinematv.app.perf.changedBy(own) { false })
        assertEquals("—", com.cinematv.app.perf.changedBy(emptyArray()) { false })
    }

    @Test fun `a page's looks at rest - the busiest kept, all counted`() {
        fun look(frames: Int) = com.cinematv.app.perf.Rest("home", frames, 0)
        val r = look(1).after(look(60).after(look(37).after(null)))
        assertEquals(Triple(60, 3, 2), Triple(r.frames, r.looks, r.busy))
    }

    @Test fun `only a test build measures`() {
        // (the build's own channel: GitHub runs these for test builds and for releases)
        assertEquals(BuildConfig.DEV_BUILD, Perf.on)
        if (!BuildConfig.VERSION_NAME.contains("-dev")) assertFalse(Perf.on)
    }
}
