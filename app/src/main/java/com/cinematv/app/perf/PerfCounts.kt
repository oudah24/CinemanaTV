package com.cinematv.app.perf

import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

// What the measuring adds up (1.67): plain counting, no Android in it, so the tests can check it. The measuring itself: Perf.kt.

/** How long something took, many times over: how often, the slowest, and what share was within how much. A fixed size, whatever comes. */
class Spread {
    private val buckets = IntArray(FINE + MIDDLE + COARSE)
    var count = 0; private set
    var worst = 0f; private set

    fun add(ms: Float) {
        val v = ms.coerceAtLeast(0f)
        buckets[when {
            v < 100f -> v.toInt()
            v < 1_000f -> FINE + ((v - 100f) / 10f).toInt()
            else -> min(FINE + MIDDLE + ((v - 1_000f) / 100f).toInt(), buckets.lastIndex)
        }]++
        count++
        if (v > worst) worst = v
    }

    /** The time [share] of them stayed within (0.5: the typical one), to 1 ms under 100 ms, 10 ms under a second, 0.1 s above; null: none yet. */
    fun within(share: Float): Float? {
        if (count == 0) return null
        val wanted = ceil(count * share).toInt().coerceIn(1, count)
        var sum = 0
        for (i in buckets.indices) {
            sum += buckets[i]
            if (sum >= wanted) return min(worst, when {
                i < FINE -> i + 1f
                i < FINE + MIDDLE -> 100f + (i - FINE + 1) * 10f
                else -> 1_000f + (i - FINE - MIDDLE + 1) * 100f
            })
        }
        return worst
    }

    private companion object { const val FINE = 100; const val MIDDLE = 90; const val COARSE = 90 }
}

/** The pictures the app drew of itself (its pages; a video's are the player's, Playback details). */
class Frames {
    val times = Spread()
    /** The app's own part of it longer than one refresh of the screen. */
    var slow = 0
    /** Refreshes of the screen that came and went while one was still being drawn. */
    var dropped = 0
    val drawn: Int get() = times.count
    /** The share of refreshes missed, of all it should have drawn. */
    val droppedShare: Float get() = if (drawn == 0) 0f else dropped.toFloat() / (drawn + dropped)
    val slowShare: Float get() = if (drawn == 0) 0f else slow.toFloat() / drawn
}

/**
 * Refreshes missed between two frames, on a screen refreshed every [refreshNs]: the first kept the app busy for [workNs],
 * the next was drawn for a refresh [gapNs] later, [lateNs] after the one it was due for (the app busy with something else
 * besides). A frame a little over its time costs nothing when the next came right on time (Android draws two at once); a
 * pause after a frame (nothing moving) isn't a miss, beyond what the frame itself ran over.
 */
fun missed(workNs: Long, gapNs: Long, lateNs: Long, refreshNs: Long): Int {
    if (refreshNs <= 0) return 0
    val over = ceil(workNs.toDouble() / refreshNs).toInt() - 1
    val skipped = (gapNs.toDouble() / refreshNs).roundToInt() - 1
    return maxOf(min(over, skipped), (lateNs.toDouble() / refreshNs).roundToInt(), 0)
}

/** Frames as they come, each counted under every [Frames] it belongs to; a miss is known once the next has begun. */
class FrameRun {
    private var beganAt = 0L
    private var worked = 0L
    private var into: Array<out Frames> = emptyArray()

    /** [began]: the refresh it was drawn for, [lateNs] after the one it was due for; [workNs]: the app's own work on it from there. */
    fun next(began: Long, workNs: Long, lateNs: Long, refreshNs: Long, vararg to: Frames) {
        if (into.isNotEmpty() && began > beganAt) {
            val m = missed(worked, began - beganAt, lateNs, refreshNs)
            if (m > 0) into.forEach { it.dropped += m }
        }
        val all = lateNs + workNs
        to.forEach { it.times.add(all / 1e6f); if (all > refreshNs) it.slow++ }
        beganAt = began; worked = workNs; into = to
    }

    /** The page left, the counts cleared: the last frame says nothing of the next. */
    fun cut() { into = emptyArray() }
}

/** One start of the app: from its process ('C', cold), its window with the app still in memory ('W', warm), or coming back to it ('R'). In ms. */
data class Start(val kind: Char, val ready: Int, val window: Int = 0, val picture: Int = 0, val rows: Int = 0) {
    fun kept() = "$kind,$ready,$window,$picture,$rows"

    companion object {
        fun from(kept: String): Start? {
            val p = kept.split(',')
            if (p.size != 5 || p[0].length != 1) return null
            val n = p.drop(1).map { it.toIntOrNull() ?: return null }
            return Start(p[0][0], n[0], n[1], n[2], n[3])
        }
        fun list(kept: String?): List<Start> = kept.orEmpty().split(';').mapNotNull(::from)
    }
}

/** The middle one of [ms] (of an even number, the later of the two in the middle). */
fun middle(ms: List<Int>): Int? = ms.sorted().getOrNull(ms.size / 2)

/** What was asked of the internet before, and is asked again soon after: by kind, never the address itself. */
class Repeats(private val withinMs: Long = 10 * 60_000L, private val most: Int = 1_500) {
    private val asked = object : LinkedHashMap<Long, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Long>?) = size > most
    }
    private val kinds = HashMap<String, Int>()
    var count = 0; private set

    fun asked(what: Long, kind: String, now: Long) {
        val before = asked.put(what, now) ?: return
        if (now - before > withinMs) return
        count++
        if (kind in kinds || kinds.size < 80) kinds[kind] = (kinds[kind] ?: 0) + 1
    }

    fun top(n: Int): List<Pair<String, Int>> = kinds.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(n).map { it.key to it.value }
}

/** The kind of a request, for the list of repeated ones: its server and the fixed words of its path; numbers, names and files as "#". */
fun kindOf(host: String, path: List<String>): String {
    val server = host.split('.').firstOrNull { it !in PLAIN_HOSTS } ?: host
    val words = path.filter { it.isNotEmpty() && it != "api" && it != "android" }.take(2)
        .map { w -> if (w.length > 24 || w.any { !(it in 'a'..'z' || it in 'A'..'Z' || it == '_' || it == '-') }) "#" else w }
    return (listOf(server) + words).joinToString("/")
}
private val PLAIN_HOSTS = setOf("www", "api", "image", "static", "cdn", "m")

/** A stretch of the session: how much memory at its end (the app's own at its highest), what it used. */
data class Stretch(
    val untilMs: Long, val lastedMs: Long, val heapMb: Int, val totalMb: Int, val cpuMs: Long, val drawn: Int, val dropped: Int, val bytes: Long,
) {
    val cpu: Int get() = if (lastedMs <= 0) 0 else (cpuMs * 100 / lastedMs).toInt()
    val droppedShare: Float get() = if (drawn + dropped == 0) 0f else dropped.toFloat() / (drawn + dropped)

    fun and(next: Stretch) = Stretch(
        next.untilMs, lastedMs + next.lastedMs, maxOf(heapMb, next.heapMb), if (next.totalMb > 0) next.totalMb else totalMb,
        cpuMs + next.cpuMs, drawn + next.drawn, dropped + next.dropped, bytes + next.bytes,
    )
}

/** The session from its start, in never more than [most] stretches: a minute each at first; when full, two become one. */
class Timeline(private val most: Int = 12, firstMs: Long = 60_000L) {
    var stretchMs = firstMs; private set
    private val kept = ArrayList<Stretch>()
    val stretches: List<Stretch> get() = kept.toList()

    fun add(s: Stretch) {
        val last = kept.lastOrNull()
        // (the last one, until it is about as long as the others are now: a "minute" is up to five seconds more)
        if (last != null && last.lastedMs + s.lastedMs / 2 <= stretchMs) { kept[kept.lastIndex] = last.and(s); return }
        if (kept.size == most) {
            val pairs = kept.chunked(2) { p -> if (p.size == 2) p[0].and(p[1]) else p[0] }
            kept.clear(); kept += pairs
            stretchMs *= 2
            add(s)
            return
        }
        kept += s
    }
}

/** Pictures or requests of one kind. */
class Lane {
    var asked = 0; var memory = 0; var tv = 0; var internet = 0; var failed = 0; var bytes = 0L
    /** Of the failed: not there (the server says so), not readable; the others, the way to it. */
    var gone = 0; var unreadable = 0
    /** What the not readable ones said, by kind. */
    val why = HashMap<String, Int>()
    var times = Spread(); private set
    fun clear() { asked = 0; memory = 0; tv = 0; internet = 0; failed = 0; bytes = 0L; gone = 0; unreadable = 0; why.clear(); times = Spread() }
    fun copy() = LaneNow(asked, memory, tv, internet, failed, bytes, times.within(0.5f), times.within(0.95f), gone, unreadable, why.toMap())
}
data class LaneNow(
    val asked: Int = 0, val memory: Int = 0, val tv: Int = 0, val internet: Int = 0, val failed: Int = 0, val bytes: Long = 0,
    val typical: Float? = null, val slow: Float? = null, val gone: Int = 0, val unreadable: Int = 0, val why: Map<String, Int> = emptyMap(),
)

/** What was going on when a frame was made, by what came just before it (told by its time, not by what it did). */
enum class Moment { STARTING, STARTED, BACK, OPENING, MOVING, IDLE }

/** The times the moment of a frame is told from, all on one clock (ns; 0: never). */
class Before(val starting: Boolean, val startedAt: Long, val pageAt: Long, val pageByBack: Boolean, val arrowAt: Long) {
    /** The moment of a frame whose making ended at [made], and how long after what it's named for (ms; -1: nothing). */
    fun momentOf(made: Long): Pair<Moment, Int> {
        fun after(at: Long, within: Long) = at > 0 && made - at in 0..within * 1_000_000L
        fun ms(at: Long) = ((made - at) / 1_000_000L).toInt()
        return when {
            starting -> Moment.STARTING to -1
            after(pageAt, PAGE_MS) && pageAt > startedAt -> (if (pageByBack) Moment.BACK else Moment.OPENING) to ms(pageAt)
            after(startedAt, STARTED_MS) -> Moment.STARTED to ms(startedAt)
            after(arrowAt, ARROW_MS) -> Moment.MOVING to ms(arrowAt)
            else -> Moment.IDLE to -1
        }
    }
    private companion object { const val PAGE_MS = 1_500L; const val STARTED_MS = 3_000L; const val ARROW_MS = 600L }
}

/**
 * A frame that took long, and its parts as Android measured them (ms): [wait]: due, but the app's thread was busy with
 * something else (the frame before it isn't counted: [Stall.own]); [build]: keys and the page being made (Compose makes what
 * changed here); [layout]: placed, lists making their cards, and the drawing written down (Compose does all of it in
 * Android's drawing step); [sync]: handed over, new pictures with it. [render] is what's left of [total]: drawn by the
 * graphics chip, and waiting for the screen. [queued]: how long of it the app's thread wanted a processor and had none.
 * [work]: what the thread was seen doing the longest ([MainWatch]); null: not looked at.
 */
data class Stall(
    val moment: Moment, val after: Int, val page: String, val total: Int,
    val wait: Int, val build: Int, val layout: Int, val sync: Int, val queued: Int = 0, val work: Work? = null,
) {
    val render: Int get() = (total - wait - build - layout - sync).coerceAtLeast(0)
    val parts: List<Int> get() = listOf(wait, build, layout, sync, render)

    companion object {
        /** From how long a frame counts as a stall (ms): three refreshes more than the Cube's easiest. */
        const val FROM_MS = 80

        /**
         * How much of a frame's wait was for the one before it (ns): that one's work went on until [beforeEnded], this
         * one was due at [due] and waited [wait]. It's the other's time, counted there (until 1.67's Stage C it was
         * counted in both).
         */
        fun ofBefore(beforeEnded: Long, due: Long, wait: Long): Long = (beforeEnded - due).coerceIn(0L, wait.coerceAtLeast(0L))
    }
}

/** The longest stalls, longest first, and all of them added up by moment. */
class Stalls(private val most: Int = 12) {
    private val kept = ArrayList<Stall>()
    private val sums = java.util.EnumMap<Moment, IntArray>(Moment::class.java)     // how many, each part, no processor (ms)
    val longest: List<Stall> get() = kept.toList()

    fun add(s: Stall) {
        val sum = sums.getOrPut(s.moment) { IntArray(7) }
        sum[0]++
        s.parts.forEachIndexed { i, ms -> sum[i + 1] += ms }
        sum[6] += s.queued
        val at = kept.indexOfFirst { it.total < s.total }.let { if (it < 0) kept.size else it }
        if (at < most) { kept.add(at, s); if (kept.size > most) kept.removeAt(kept.lastIndex) }
    }

    /** How many at [m], the time each part took in them all together, and how long no processor was free (ms). */
    fun of(m: Moment): List<Int> = sums[m]?.toList() ?: List(7) { 0 }
}
