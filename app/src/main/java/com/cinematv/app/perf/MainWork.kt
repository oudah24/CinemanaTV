package com.cinematv.app.perf

import android.os.Looper
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.io.RandomAccessFile

// What the app's own thread is doing when it holds the screen up (1.67, Stage C): seen, not guessed. Plain parts first
// (the tests check them), then the watch itself.

/** What a look at the app's thread found it doing: the app's own function nearest to the work, and what kind of work it was. */
data class Work(val kind: WorkKind, val own: String)

enum class WorkKind { AHEAD, TREE, CARDS, REMAKING, PLACING, DRAWING, KEYS, COROUTINE, OTHER }

/** [stack] as the thread stood, the innermost call first; null: it was waiting for something to do. */
internal fun workIn(stack: Array<StackTraceElement>, merged: (String) -> Boolean = ::mergedInBuild): Work? {
    if (stack.isEmpty() || stack.take(3).any { it.methodName == "nativePollOnce" }) return null
    fun any(vararg names: String) = stack.any { f -> names.any { it in f.className } }
    val kind = when {
        // (made between frames, before it's in sight: everything under it is that)
        any("PrefetchHandleProvider", "PrefetchScheduler") -> WorkKind.AHEAD
        any("Accessibility", "SemanticsOwner", "SemanticsNode", "ContentCapture") -> WorkKind.TREE
        any("SubcomposeLayout", "LazyLayoutMeasure", "LazyListMeasure", "LazyGridMeasure") -> WorkKind.CARDS
        any("runtime.Recomposer", "runtime.Composer", "runtime.CompositionImpl", "runtime.GapComposer") -> WorkKind.REMAKING
        any("MeasureAndLayoutDelegate", "node.LayoutNode") && !any("graphics.layer.GraphicsLayer") -> WorkKind.PLACING
        any("FocusOwner", "FocusTargetNode", "FocusTransactions") || stack.any { it.methodName == "dispatchKeyEvent" } -> WorkKind.KEYS
        any("graphics.layer.GraphicsLayer", "drawscope.CanvasDrawScope") || stack.any { it.methodName == "dispatchDraw" } -> WorkKind.DRAWING
        any("DispatchedTask", "AndroidUiDispatcher") -> WorkKind.COROUTINE
        else -> WorkKind.OTHER
    }
    return Work(kind, stack.firstNotNullOfOrNull { ownName(it, merged) } ?: stack.first { !it.className.startsWith("java.") }.let { it.className.substringAfterLast('.').substringBefore('$') + "." + it.methodName })
}

/** The app's function [f] is in, as it's called in the code ("BannerArt", "HomeViewModel.load"); null: not the app's, or a part with no name ([merged]: several
 * put in one by the build, under the name of any of them: 247 named the player's classes while Home was open). */
internal fun ownName(f: StackTraceElement, merged: (String) -> Boolean = ::mergedInBuild): String? {
    if (!f.className.startsWith("com.cinematv.app.") || ".perf." in f.className || "$$" in f.className || merged(f.className)) return null
    val parts = f.className.substringAfterLast('.').split('$').filter { p -> p.isNotEmpty() && p.any { it.isLetter() } && "Lambda" !in p && "Singletons" !in p && p != "Companion" && "lambda" !in p }
    val method = f.methodName.substringBefore('$').substringBefore('-').takeIf { it !in PLAIN_METHODS && it.isNotEmpty() }
    val first = parts.firstOrNull() ?: return method
    // (a file's functions are in a class named after it: the function says more)
    return if (first.endsWith("Kt")) parts.getOrNull(1) ?: method
        else listOfNotNull(first, parts.getOrNull(1) ?: method).joinToString(".")
}
/** Whether the build put several classes in the one called [name]: it then marks it with a field of its own (R8's "$r8$classId"). */
private fun mergedInBuild(name: String): Boolean = mergedKnown.getOrPut(name) {
    runCatching { Class.forName(name, false, Work::class.java.classLoader).declaredFields.any { "r8\$classId" in it.name } }.getOrDefault(false)
}
private val mergedKnown = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

private val PLAIN_METHODS = setOf("invoke", "invokeSuspend", "run", "emit", "<init>", "<clinit>", "access", "create")

/** A tick of the watch: the time up to [until] (ns), [ms] long, of which the thread ran [ran] and waited for a processor [queued]. */
class Tick(val until: Long, val ms: Float, val ran: Float, val queued: Float, val work: Work?)

/** The last few seconds, tick by tick. */
class Ticks(private val most: Int = 160) {
    private val kept = ArrayDeque<Tick>()
    @Synchronized fun add(t: Tick) { kept.addLast(t); if (kept.size > most) kept.removeFirst() }

    /** Between [from] and [to] (ns): what the thread was seen at the longest (null: not looked at), and how long it waited for a processor. */
    @Synchronized fun between(from: Long, to: Long): Pair<Work?, Int> {
        val seen = HashMap<Work, Float>()
        var queued = 0f
        for (t in kept) {
            val start = t.until - (t.ms * 1e6f).toLong()
            val share = (minOf(t.until, to) - maxOf(start, from)) / 1e6f
            if (share <= 0f || t.ms <= 0f) continue
            queued += t.queued * (share / t.ms)
            t.work?.let { seen[it] = (seen[it] ?: 0f) + share }
        }
        return seen.maxByOrNull { it.value }?.key to queued.toInt()
    }
}

/** What the thread was seen at while it was busy without a break, added up (ms) by moment. */
class WorkSums(private val most: Int = 120) {
    private val sums = HashMap<Work, FloatArray>()
    fun add(w: Work, m: Moment, ms: Float) {
        if (w !in sums && sums.size >= most) return
        sums.getOrPut(w) { FloatArray(Moment.values().size) }[m.ordinal] += ms
    }
    /** The [n] that took the most: each with its time by moment (ms), in [Moment]'s order. */
    fun top(n: Int): List<Pair<Work, List<Int>>> =
        sums.entries.sortedByDescending { it.value.sum() }.take(n).map { (w, a) -> w to a.map { it.toInt() } }
}

/**
 * Looks at the app's thread every 30 ms or so while the app is on screen (not over a video): how much it ran and how long
 * it waited for a processor since the last look, which Android counts (reading it costs the app's thread nothing). Only when
 * it did nothing else for a whole stretch is it looked at closely: where it stands in the code.
 */
internal class MainWatch(private val on: () -> Boolean, private val seen: (Tick) -> Unit) {
    private val main = Looper.getMainLooper().thread
    private val counts = runCatching { RandomAccessFile(File("/proc/self/task/${Process.myPid()}/schedstat"), "r") }.getOrNull()
    private val buffer = ByteArray(96)
    /** Each start's own number: a watch stopped and started again at once ends, whatever it was waiting for. */
    private val turn = java.util.concurrent.atomic.AtomicInteger(0)
    private var running = false

    /** What the watching itself has cost the processor (ms): part of what measuring costs. */
    @Volatile var costMs = 0L; private set

    /** Whether Android tells how the thread's time was spent (some TVs don't: then nothing is seen). */
    val works: Boolean = read() != null

    private fun read(): Pair<Long, Long>? = runCatching {
        val f = counts ?: return null
        f.seek(0)
        val n = f.read(buffer)
        val p = String(buffer, 0, n, Charsets.US_ASCII).trim().split(' ')
        p[0].toLong() to p[1].toLong()
    }.getOrNull()

    fun start() {
        if (!works || running) return
        running = true
        val mine = turn.incrementAndGet()
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
            var at = System.nanoTime(); var last = read() ?: (0L to 0L); var lookedAt = 0L
            val before = costMs
            while (turn.get() == mine) {
                if (!on()) { Thread.sleep(400); at = System.nanoTime(); last = read() ?: last; continue }
                Thread.sleep(STEP_MS)
                val now = System.nanoTime()
                val cur = read() ?: continue
                val ms = (now - at) / 1e6f; val ran = (cur.first - last.first) / 1e6f; val queued = (cur.second - last.second) / 1e6f
                at = now; last = cur
                val busy = ms > 0f && ran + queued >= ms * 0.85f
                // (a look stops the thread for a moment: at most one in 50 ms)
                val work = if (busy && now - lookedAt > 50_000_000L) { lookedAt = now; workIn(main.stackTrace) } else null
                seen(Tick(now, ms, ran, queued, work))
                costMs = before + SystemClock.currentThreadTimeMillis()
            }
        }, "watch").apply { isDaemon = true }.start()
    }

    fun stop() { running = false; turn.incrementAndGet() }

    private companion object { const val STEP_MS = 30L }
}
