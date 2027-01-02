package com.cinematv.app.perf

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.KeyEvent
import android.view.Window
import com.cinematv.app.BuildConfig
import com.cinematv.app.CinemaApp

/**
 * How the app itself performs on the TV it's on, for Settings → About → Performance (1.67; development builds only: in a
 * release [on] is false, nothing here is called and the build leaves it out). It only watches: frames through Android's own
 * frame times (each window's, handed over on a thread of its own), pictures and requests through the listeners Coil and
 * OkHttp have for it, memory looked at every few seconds while the app is on screen. Nothing leaves the TV, and no
 * address or title is kept: counts and times only.
 */
object Perf {
    const val on: Boolean = BuildConfig.DEV_BUILD

    private const val LOOK_MS = 5_000L
    private const val WEIGH_MS = 60_000L
    /** Frames this soon after an arrow count as moving through the page. */
    private const val MOVING_NS = 600_000_000L
    /** An arrow that changed nothing on screen by then isn't waiting for a picture. */
    private const val ANSWER_NS = 700_000_000L
    private const val PAGE_NS = 3_000_000_000L
    /** A page on this long with nothing pressed is at rest (Home's slow zoom takes 9 s). */
    private const val REST_NS = 14_000_000_000L
    private const val LOOK_AGAIN_NS = 28_000_000_000L

    private val lock = Any()
    private val worker by lazy { Handler(HandlerThread("measure", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper) }

    // ---- the session (all under [lock]) ----
    private var frames = HashMap<String, Frames>()
    private var moving = Frames()
    private var whole = Frames()
    private val run = FrameRun()
    private var frozen = 0
    private var stalls = Stalls()
    private var works = WorkSums()
    private val ticks = Ticks()
    /** The app's work on the frame before, until when (on [worker]). */
    private var beforeEnded = 0L
    private val moments = java.util.EnumMap<Moment, Frames>(Moment::class.java)
    private var answers = Spread()
    private var pages = Spread()
    private val pictureLanes = LinkedHashMap<String, Lane>()
    private val requestLanes = LinkedHashMap<String, Lane>()
    private var connections = 0
    private var repeats = Repeats()
    private var timeline = Timeline()
    private var usedMs = 0L         // on screen, and the processor's time while it was
    private var usedCpu = 0L
    private var cpuAt = 0L
    private var peakHeap = 0L
    private var peakNative = 0L
    private var weight = Weight()
    private var peakTotal = 0
    // what counted from the process's start when the session began
    private var gc0 = gcNow()
    private var own0 = 0L
    // the stretch being measured
    private var stretchCpu = 0L
    private var stretchDrawn = 0
    private var stretchDropped = 0
    private var stretchBytes = 0L
    private var stretchUsed = 0L

    // ---- what's going on now ----
    @Volatile private var page = "home"
    @Volatile private var refreshNs = 16_683_350L
    @Volatile private var arrowAt = 0L          // the last arrow, held ones too
    @Volatile private var askedAt = 0L          // an arrow just pressed, its picture not drawn yet: when the remote sent it
    @Volatile private var askedHere = 0L        // ... and when it got here
    @Volatile private var okAt = 0L             // the last OK or Back
    @Volatile private var wasBack = false       // … and which
    @Volatile private var pageAt = 0L           // when the page on now came on, and whether by Back
    @Volatile private var pageByBack = false
    @Volatile private var startedAt = 0L        // when the last start was over
    @Volatile private var openedFrom = 0L       // a page opened by it, not drawn yet
    @Volatile private var openedAt = 0L
    @Volatile private var visibleSince = 0L
    private var lookedAt = 0L

    // ---- starting ----
    private var appMade = 0L
    private var windows = 0
    private class Starting(val kind: Char, val from: Long) { var window = 0; var picture = 0; var rows = 0; @Volatile var readyAt = 0L }
    @Volatile private var starting: Starting? = null

    /** The app's process is up (called first thing; it was started a little before). */
    fun appStarted() { appMade = System.nanoTime() }

    /** A window of the app is being made. [home]: it opens on Home (not on signing in). */
    fun windowMade(activity: Activity, home: Boolean) {
        val now = System.nanoTime()
        val cold = windows++ == 0 && now - appMade < 3_000_000_000L
        starting = if (!home) null
            else if (cold) Starting('C', now - (SystemClock.elapsedRealtime() - processStarted()) * 1_000_000L).also { it.window = ms(now - it.from) }
            else Starting('W', now)
        if (Build.VERSION.SDK_INT >= 24) runCatching {
            activity.window.addOnFrameMetricsAvailableListener(FrameWatch(), worker)
        }
    }

    private fun processStarted(): Long =
        if (Build.VERSION.SDK_INT >= 24) Process.getStartElapsedRealtime() else SystemClock.elapsedRealtime() - (System.nanoTime() - appMade) / 1_000_000L

    /** Home's rows are here. */
    fun homeRows() { starting?.let { if (it.rows == 0) it.rows = ms(System.nanoTime() - it.from) } }

    /** Home's first card has the highlight: the remote works from here on. */
    fun homeReady() { starting?.let { if (it.readyAt == 0L) it.readyAt = System.nanoTime() } }

    /** The app came to the front, or left it. */
    fun visible(activity: Activity, shown: Boolean, again: Boolean) {
        if (shown) {
            window = java.lang.ref.WeakReference(activity.window.decorView)
            @Suppress("DEPRECATION") val hz = runCatching { activity.windowManager.defaultDisplay.refreshRate }.getOrDefault(0f)
            if (hz > 10f) refreshNs = (1e9 / hz).toLong()
            if (again && starting == null) starting = Starting('R', System.nanoTime()).also { it.readyAt = it.from }
        } else starting = null
        worker.post {
            worker.removeCallbacks(look)
            if (shown) {
                visibleSince = SystemClock.uptimeMillis(); lookedAt = visibleSince
                worker.postDelayed(look, LOOK_MS)
                watch.start()
            } else if (visibleSince > 0) { lookNow(); visibleSince = 0L; watch.stop(); downloaded.save() }
            synchronized(lock) { run.cut(); cpuAt = Process.getElapsedCpuTime() }
        }
    }

    // ---- the remote and the pages ----

    /** A button of the remote, sent at [sentAt] (the clock [System.nanoTime] is on, in ms). */
    fun key(code: Int, sentAt: Long, repeat: Int, down: Boolean) {
        val here = System.nanoTime()
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!down) return
                arrowAt = here
                if (repeat == 0) { askedHere = 0L; askedAt = sentAt * 1_000_000L; askedHere = here }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK -> {
                wasBack = code == KeyEvent.KEYCODE_BACK
                okAt = sentAt * 1_000_000L       // (let go of too: that's when most of them act)
            }
        }
    }

    /** The page of the side menu's on now ([section]), or was when another opened over it ([main]: back to it). */
    @Volatile private var sectionOn = "home"
    fun section(name: String) { sectionOn = name; if (inMain) page(name) }
    fun main() { inMain = true; page(sectionOn) }
    @Volatile private var inMain = true

    /** Another page is on. */
    fun page(name: String) {
        if (name == page) return
        if (name != sectionOn) inMain = false
        page = name
        val now = System.nanoTime()
        pageByBack = wasBack && okAt > 0 && now - okAt < PAGE_NS; pageAt = now
        if (name != "home") starting?.let { if (it.kind != 'R') starting = null }
        if (okAt > 0 && now - okAt < PAGE_NS && name != SELF) { openedFrom = 0L; openedAt = now; openedFrom = okAt }
        okAt = 0L
    }

    // ---- frames ----

    @androidx.annotation.RequiresApi(24)
    private class FrameWatch : Window.OnFrameMetricsAvailableListener {
        override fun onFrameMetricsAvailable(window: Window, m: FrameMetrics, dropCountSinceLastInvocation: Int) {
            val took = m.getMetric(FrameMetrics.TOTAL_DURATION)
            if (took <= 0) return
            // the app's own work on it, without the wait for the screen after it: on the Cube (Android 9) that wait puts every
            // frame at two refreshes, the easiest too (the owner's photos, 1 Jan 2027: "slow" 100 %, missed 1.2 %)
            val work = m.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION) + m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) +
                m.getMetric(FrameMetrics.ANIMATION_DURATION) + m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
                m.getMetric(FrameMetrics.DRAW_DURATION) + m.getMetric(FrameMetrics.SYNC_DURATION)
            // (Android 7: no time of its own on a frame; about when it's told here, then)
            val due = if (Build.VERSION.SDK_INT >= 26) m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) else System.nanoTime() - took
            val late = if (Build.VERSION.SDK_INT >= 26) (m.getMetric(FrameMetrics.VSYNC_TIMESTAMP) - due).coerceIn(0L, work) else 0L
            val before = beforeEnded
            beforeEnded = due + work
            frame(due, late, work, took, first = m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) { moment, after, page ->
                // (a long one's parts, asked only then; without its wait for the frame before)
                val waited = m.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION)
                val others = Stall.ofBefore(before, due, waited)
                if (took - others < Stall.FROM_MS * 1_000_000L) return@frame null
                fun part(id: Int) = ms(m.getMetric(id))
                val (seen, queued) = ticks.between(due + others, due + work)
                Stall(
                    moment, after, page, ms(took - others), wait = ms(waited - others),
                    build = part(FrameMetrics.INPUT_HANDLING_DURATION) + part(FrameMetrics.ANIMATION_DURATION),
                    layout = part(FrameMetrics.LAYOUT_MEASURE_DURATION) + part(FrameMetrics.DRAW_DURATION), sync = part(FrameMetrics.SYNC_DURATION),
                    queued = queued, work = seen,
                )
            }
        }
    }

    /**
     * A frame drawn, on [worker] (ns): when it was due ([due]), how much later it began, how long from [due] the app was at
     * work on it, and how long until it was with the screen ([took]). What happened before the app's work on a frame ended
     * is in that frame: that's the one to wait for after a press, a page opened or Home ready.
     */
    private fun frame(due: Long, late: Long, work: Long, took: Long, first: Boolean, long: (Moment, Int, String) -> Stall?) {
        val end = due + took
        val made = due + work
        val start = starting?.takeIf { it.kind != 'R' }
        starting?.let { s ->
            if (s.picture == 0) s.picture = ms(end - s.from)
            val ready = s.readyAt
            if (ready > 0 && made >= ready) { starting = null; if (s.kind != 'R') startedAt = made; started(Start(s.kind, ms(end - s.from), s.window, s.picture, s.rows)) }
        }
        val asked = askedAt; val here = askedHere
        if (here > 0 && made >= here) {
            askedHere = 0L
            if (due - here < ANSWER_NS) synchronized(lock) { answers.add((end - asked) / 1e6f) }
        }
        val from = openedFrom; val at = openedAt
        if (from > 0 && made >= at) {
            openedFrom = 0L
            synchronized(lock) { pages.add((end - from) / 1e6f) }
        }
        val on = page
        // (a window's first frame is its start; this page's own frames would only say how it draws itself)
        if (first || on == SELF) { synchronized(lock) { run.cut() }; return }
        synchronized(lock) {
            val began = due + late; val own = work - late
            // (until Home answers, its making: on its own, or a short session's figures would be mostly that)
            val mine = frames.getOrPut(if (start != null) STARTING else on) { Frames() }
            val (moment, after) = Before(start != null, startedAt, pageAt, pageByBack, arrowAt).momentOf(made)
            val then = moments.getOrPut(moment) { Frames() }
            if (start != null) run.next(began, own, late, refreshNs, mine, then)
            else if (began - arrowAt in 0L..MOVING_NS) run.next(began, own, late, refreshNs, whole, mine, then, moving)
            else run.next(began, own, late, refreshNs, whole, mine, then)
            if (took >= Stall.FROM_MS * 1_000_000L) long(moment, after, on)?.let { stalls.add(it) }
            if (work > 700_000_000L) frozen++
        }
    }

    // ---- what the app's thread does ----

    private val watch by lazy { MainWatch(on = { visibleSince > 0 && page != "player" && page != SELF }) { t ->
        ticks.add(t)
        t.work?.let { w ->
            val moment = Before(starting?.let { it.kind != 'R' } == true, startedAt, pageAt, pageByBack, arrowAt).momentOf(t.until).first
            synchronized(lock) { works.add(w, moment, t.ms) }
        }
    } }

    // ---- pictures and requests ----

    /** Coil's listener for a loader's pictures ([lane]: whose). */
    fun pictures(lane: String): coil.EventListener.Factory {
        val l = synchronized(lock) { pictureLanes.getOrPut(lane) { Lane() } }
        return coil.EventListener.Factory { PictureWatch(l) }
    }

    private class PictureWatch(private val lane: Lane) : coil.EventListener {
        private val from = System.nanoTime()
        override fun onSuccess(request: coil.request.ImageRequest, result: coil.request.SuccessResult) = synchronized(lock) {
            lane.asked++
            when (result.dataSource) {
                coil.decode.DataSource.MEMORY_CACHE, coil.decode.DataSource.MEMORY -> lane.memory++
                coil.decode.DataSource.DISK -> { lane.tv++; lane.times.add((System.nanoTime() - from) / 1e6f) }
                coil.decode.DataSource.NETWORK -> { lane.internet++; lane.times.add((System.nanoTime() - from) / 1e6f) }
            }
            Unit
        }
        override fun onError(request: coil.request.ImageRequest, result: coil.request.ErrorResult) = synchronized(lock) {
            lane.asked++; lane.failed++
            val e = result.throwable
            if (e is coil.network.HttpException) { if (e.response.code in 400..499) lane.gone++ } else if (e !is java.io.IOException) {
                lane.unreadable++
                e.javaClass.simpleName.removeSuffix("Exception").let { k -> lane.why[k] = (lane.why[k] ?: 0) + 1 }
            }
        }
    }

    /** OkHttp's listener for a client's requests ([lane]: whose). [repeated]: count those asked again (not a video's parts). */
    fun requests(lane: String, repeated: Boolean = true): okhttp3.EventListener.Factory {
        val l = synchronized(lock) { requestLanes.getOrPut(lane) { Lane() } }
        return okhttp3.EventListener.Factory { RequestWatch(l, repeated) }
    }

    private class RequestWatch(private val lane: Lane, private val repeated: Boolean) : okhttp3.EventListener() {
        private val from = System.nanoTime()
        private var bytes = 0L
        private var internet = false
        private var kept = false
        override fun connectStart(call: okhttp3.Call, inetSocketAddress: java.net.InetSocketAddress, proxy: java.net.Proxy) { synchronized(lock) { connections++ } }
        override fun cacheHit(call: okhttp3.Call, response: okhttp3.Response) { kept = true }
        override fun responseHeadersStart(call: okhttp3.Call) { internet = true }
        override fun responseBodyEnd(call: okhttp3.Call, byteCount: Long) { bytes += byteCount }
        override fun callEnd(call: okhttp3.Call) = done(call, false)
        override fun callFailed(call: okhttp3.Call, ioe: java.io.IOException) = done(call, !call.isCanceled())
        private fun done(call: okhttp3.Call, failed: Boolean) {
            val req = call.request()
            val what = if (repeated && internet && !failed) identity(req) else 0L
            if (what != 0L && PICTURE.containsMatchIn(req.url.encodedPath)) downloaded.add(what)
            synchronized(lock) {
                lane.asked++
                lane.bytes += bytes
                // (one given up by the app itself is neither: asked, no more)
                when {
                    failed -> lane.failed++
                    call.isCanceled() -> {}
                    kept -> lane.tv++
                    internet -> { lane.internet++; lane.times.add((System.nanoTime() - from) / 1e6f) }
                }
                if (what != 0L) repeats.asked(what, kindOf(req.url.host, req.url.pathSegments), SystemClock.uptimeMillis())
            }
        }
    }

    private val PICTURE = Regex("""\.(jpe?g|png|webp)$""", RegexOption.IGNORE_CASE)

    /**
     * The pictures downloaded on this TV since this was first counted, by number ([identity]), kept over restarts: one
     * downloaded again was let go by the TV's room for pictures, or never kept. (The latest 20,000.)
     */
    private val downloaded = object {
        private val file get() = java.io.File(CinemaApp.instance.filesDir, "performance_pictures")
        private val known by lazy {
            val s = LinkedHashSet<Long>()
            runCatching { java.io.DataInputStream(file.inputStream().buffered()).use { d -> repeat(d.readInt()) { s += d.readLong() } } }
            s
        }
        private var changed = false
        var again = 0; private set
        var all = 0; private set
        @Synchronized fun add(id: Long) {
            all++
            if (!known.add(id)) { again++; return }
            changed = true
            if (known.size > 20_000) known.remove(known.first())
        }
        @Synchronized fun save() {
            if (!changed) return
            changed = false
            runCatching { java.io.DataOutputStream(file.outputStream().buffered()).use { d -> d.writeInt(known.size); known.forEach(d::writeLong) } }
        }
        @Synchronized fun clear() { again = 0; all = 0 }
    }

    /** A number standing for a request (its address and form), to know it again: neither can be read back from it. 0: not one to count (signing in, anything sent that isn't a plain form). */
    internal fun identity(req: okhttp3.Request): Long {
        if (req.body != null && req.body !is okhttp3.FormBody || req.url.pathSegments.any { it == "login" || it == "connect" }) return 0L
        var h = 1_125_899_906_842_597L
        fun mix(s: String) { for (c in s) h = 31 * h + c.code }
        mix(req.method); mix(req.url.toString())
        (req.body as? okhttp3.FormBody)?.let { f -> for (i in 0 until f.size) { mix(f.encodedName(i)); mix(f.encodedValue(i)) } }
        return if (h == 0L) 1L else h
    }

    // ---- memory and long use, on [worker] ----

    private val look = object : Runnable {
        override fun run() { lookNow(); restNow(); worker.postDelayed(this, LOOK_MS) }
    }

    /** The pages seen at rest, the busiest look at each ([Rest]; under [lock]). */
    private val rests = LinkedHashMap<String, Rest>()
    @Volatile private var window: java.lang.ref.WeakReference<android.view.View>? = null
    @Volatile private var resting = false
    private var restedAt = 0L
    @Volatile private var restCost = 0L

    /** A page on for a while with nothing pressed: looked at for two seconds, every half minute at most, on a thread of its own. */
    private fun restNow() {
        val on = page; val now = System.nanoTime()
        if (resting || on == SELF || on == "player" || on == "trailer" || starting?.let { it.kind != 'R' } == true) return
        if (now - maxOf(arrowAt, pageAt, startedAt) < REST_NS || now - restedAt < LOOK_AGAIN_NS) return
        resting = true; restedAt = now
        Thread({
            try {
                // (a look that fails is only a look missed)
                val r = runCatching { lookAtRest(on, 2_000L, window?.get()) { synchronized(lock) { whole.drawn } } }.getOrNull() ?: return@Thread
                // (a key pressed meanwhile: it wasn't at rest)
                if (page == on && maxOf(arrowAt, pageAt) < now) synchronized(lock) { rests[on] = r.after(rests[on]) }
                restCost += SystemClock.currentThreadTimeMillis()
            } finally { resting = false }
        }, "rest").apply { isDaemon = true }.start()
    }

    private fun lookNow() {
        val now = SystemClock.uptimeMillis()
        val heap = heapNow(); val native = Debug.getNativeHeapAllocatedSize()
        val weigh = now - weight.at > WEIGH_MS
        val w = if (weigh) weighed(now) else null
        synchronized(lock) {
            usedMs += now - lookedAt
            val cpu = Process.getElapsedCpuTime(); usedCpu += cpu - cpuAt; cpuAt = cpu
            if (heap > peakHeap) peakHeap = heap
            if (native > peakNative) peakNative = native
            if (w != null) { weight = w; if (w.totalMb > peakTotal) peakTotal = w.totalMb }
            // (a stretch a minute; the timeline puts them together)
            if (usedMs - stretchUsed >= WEIGH_MS) closeStretch(heap)
        }
        lookedAt = now
    }

    private fun closeStretch(heap: Long) {
        val bytes = requestLanes.values.sumOf { it.bytes }
        timeline.add(Stretch(usedMs, usedMs - stretchUsed, mb(heap), weight.totalMb, usedCpu - stretchCpu, whole.drawn - stretchDrawn, whole.dropped - stretchDropped, bytes - stretchBytes))
        stretchUsed = usedMs; stretchCpu = usedCpu; stretchDrawn = whole.drawn; stretchDropped = whole.dropped; stretchBytes = bytes
    }

    /** The app's whole weight on the TV (Android's count, shared parts by their share); worked out by Android, so only once a minute. */
    internal class Weight(val at: Long = -WEIGH_MS, val totalMb: Int = 0, val graphicsMb: Int = 0)
    private fun weighed(now: Long): Weight {
        val m = Debug.MemoryInfo()
        Debug.getMemoryInfo(m)
        return Weight(now, m.totalPss / 1024, (m.getMemoryStat("summary.graphics")?.toIntOrNull() ?: 0) / 1024)
    }

    internal class Gc(val count: Long, val ms: Long, val waited: Long)
    private fun gcNow(): Gc {
        fun stat(name: String) = runCatching { Debug.getRuntimeStat(name)?.toLongOrNull() }.getOrNull() ?: 0L
        return Gc(stat("art.gc.gc-count"), stat("art.gc.gc-time"), stat("art.gc.blocking-gc-time"))
    }

    private fun heapNow() = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    private fun mb(bytes: Long) = (bytes shr 20).toInt()
    private fun ms(ns: Long) = (ns / 1_000_000L).toInt()

    // ---- the starts kept, over restarts of the app ----

    private fun kept(): android.content.SharedPreferences = CinemaApp.instance.getSharedPreferences("performance", Context.MODE_PRIVATE)
    private fun started(s: Start) {
        val all = (Start.list(kept().getString("starts", null)) + s)
        // the last eight of each kind
        val keep = all.withIndex().filter { (i, one) -> all.drop(i + 1).count { it.kind == one.kind } < 8 }.map { it.value }
        kept().edit().putString("starts", keep.joinToString(";") { it.kept() }).apply()
    }

    // ---- the page ----

    /** The page these numbers are on (its own frames aren't counted). */
    const val SELF = "performance"
    private const val STARTING = "starting"

    /** Everything so far, read off the main thread (it reads files, and weighs the app if that's a while ago). */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun now(): PerfNow {
        val app = CinemaApp.instance
        val starts = Start.list(kept().getString("starts", null))
        val gc = gcNow()
        val cards = coil.Coil.imageLoader(app)
        val memory = listOf(cards, app.bigPictures).mapNotNull { it.memoryCache }.let { c -> mb(c.sumOf { it.size.toLong() }) to mb(c.sumOf { it.maxSize.toLong() }) }
        val disk = mb(runCatching { listOf(cards, app.bigPictures).sumOf { it.diskCache?.size ?: 0L } }.getOrDefault(0L))
        val threads = Thread.activeCount()
        return synchronized(lock) {
            PerfNow(
                version = BuildConfig.VERSION_NAME, android = Build.VERSION.RELEASE.orEmpty(), tv = Build.MODEL.orEmpty(), at = System.currentTimeMillis(), usedMs = usedMs, refreshHz = 1e9f / refreshNs, starts = starts,
                answers = answers.now(), pages = pages.now(),
                moving = moving.now(), frames = (listOf("" to whole) + frames.entries.sortedByDescending { it.value.drawn }.map { it.key to it.value }).map { it.first to it.second.now() }, frozen = frozen,
                heapMb = mb(heapNow()), peakHeapMb = mb(maxOf(peakHeap, heapNow())), limitMb = mb(Runtime.getRuntime().maxMemory()),
                nativeMb = mb(Debug.getNativeHeapAllocatedSize()), peakNativeMb = mb(peakNative),
                totalMb = weight.totalMb, peakTotalMb = peakTotal, graphicsMb = weight.graphicsMb,
                gcCount = gc.count - gc0.count, gcMs = gc.ms - gc0.ms, gcWaitedMs = gc.waited - gc0.waited,
                cpuShare = if (usedMs > 0) usedCpu * 100f / usedMs else 0f, ownShare = if (usedMs > 0) (ownCpu - own0) * 100f / usedMs else 0f, threads = threads,
                stretches = timeline.stretches,
                pictures = pictureLanes.map { it.key to it.value.copy() }, pictureMemoryMb = memory, pictureTvMb = disk,
                requests = requestLanes.map { it.key to it.value.copy() }, connections = connections, repeated = repeats.count, repeatedTop = repeats.top(5),
                works = works.top(9), watched = watch.works, downloadedAgain = downloaded.again, picturesDownloaded = downloaded.all,
                rests = rests.values.sortedByDescending { it.frames },
                stalls = stalls.longest, moments = Moment.values().map { m -> MomentNow(m, moments[m]?.now() ?: FramesNow(), moments[m]?.dropped ?: 0, stalls.of(m)) },
            )
        }
    }

    /** What the measuring itself has cost: its thread's time on the processor (ms). */
    @Volatile private var ownCpu = 0L

    /** The page is open: the app is weighed now, and the measuring's own cost read. */
    fun lookSoon() {
        worker.post {
            lookNow()
            ownCpu = SystemClock.currentThreadTimeMillis() + watch.costMs + restCost
        }
    }

    /** Starts the session over: every count, the starts kept too. */
    fun reset() {
        kept().edit().clear().apply()
        synchronized(lock) {
            frames = HashMap(); moving = Frames(); whole = Frames(); run.cut(); frozen = 0; stalls = Stalls(); moments.clear(); works = WorkSums(); downloaded.clear(); rests.clear()
            answers = Spread(); pages = Spread(); connections = 0; repeats = Repeats(); timeline = Timeline()
            clear(pictureLanes); clear(requestLanes)
            usedMs = 0L; peakHeap = 0L; peakNative = 0L; peakTotal = weight.totalMb
            gc0 = gcNow(); usedCpu = 0L; own0 = ownCpu
            stretchCpu = 0L; stretchDrawn = 0; stretchDropped = 0; stretchBytes = 0L; stretchUsed = 0L
        }
    }

    // (the lanes themselves stay: the loaders and clients made at the start hold them)
    private fun clear(lanes: Map<String, Lane>) = lanes.values.forEach { it.clear() }

    private fun Spread.now() = SpreadNow(count, within(0.5f), within(0.95f), worst)
    private fun Frames.now() = FramesNow(drawn, slowShare, droppedShare, times.within(0.95f), times.worst)
}
