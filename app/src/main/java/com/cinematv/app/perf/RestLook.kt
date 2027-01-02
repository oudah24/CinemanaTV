package com.cinematv.app.perf

import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshots.Snapshot
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// What keeps the screen being drawn while nothing is pressed (1.67): on the owner's TV Home drew at every refresh at rest (2 Jan 2027), which
// no test here does. Development builds only, like all of Perf.

/** What goes on moving by itself, by name, while it does: a placeholder's pulse, a long name sliding… */
object Moving {
    private val on = ConcurrentHashMap<String, AtomicInteger>()
    fun start(name: String) { on.getOrPut(name) { AtomicInteger() }.incrementAndGet() }
    fun stop(name: String) { on[name]?.decrementAndGet() }
    fun now(): List<String> = on.filterValues { it.get() > 0 }.map { (n, c) -> if (c.get() > 1) "$n ×${c.get()}" else n }.sorted()

    /** [name] moves for as long as [block] runs. */
    suspend inline fun during(name: String, block: () -> Unit) {
        if (!Perf.on) return block()
        start(name)
        try { block() } finally { stop(name) }
    }
}

/** [name] moves for as long as this is on the page. */
@Composable
fun MovingHere(name: String) {
    if (Perf.on) DisposableEffect(name) { Moving.start(name); onDispose { Moving.stop(name) } }
}

/**
 * A page at rest, looked at for a moment: [frames] drawn a second, [changes] to what the pages are made from a second, what the app's thread was
 * at ([seen], in % of the looks), what made the changes ([by], a second), and what says it's [moving].
 */
data class Rest(
    val page: String, val frames: Int, val changes: Int, val seen: List<Pair<Work?, Int>> = emptyList(),
    val by: List<Pair<String, Int>> = emptyList(), val moving: List<String> = emptyList(),
)

/** What made a change, from where the thread stood ([stack]): Compose's own function nearest to it, and the app's, if it's there. */
internal fun changedBy(stack: Array<StackTraceElement>, merged: ((String) -> Boolean)? = null): String {
    val calls = stack.filter { f -> SKIPPED.none { f.className.startsWith(it) } && ".perf." !in f.className }
    val own = calls.firstNotNullOfOrNull { if (merged == null) ownName(it) else ownName(it, merged) }
    val first = calls.firstOrNull { !it.className.startsWith("com.cinematv.app.") }
        ?.let { it.className.substringAfterLast('.').split('$').first() + "." + it.methodName.substringBefore('$') }
    return listOfNotNull(first, own).joinToString(" · ").ifEmpty { "—" }
}
private val SKIPPED = listOf("java.", "dalvik.", "kotlin.", "androidx.compose.runtime.snapshots.", "androidx.compose.runtime.Snapshot", "androidx.compose.runtime.ParcelableSnapshot", "androidx.compose.runtime.ActualAndroid")

/** Looks at the app for [ms] (not on the app's thread): [drawn] counts the frames. */
internal fun lookAtRest(page: String, ms: Long, drawn: () -> Int): Rest {
    val main = Looper.getMainLooper().thread
    val changes = AtomicInteger()
    val noted = AtomicInteger()
    val by = ConcurrentHashMap<String, AtomicInteger>()
    val seen = HashMap<Work?, Int>()
    val frames0 = drawn(); val from = SystemClock.elapsedRealtime()
    val applied = Snapshot.registerApplyObserver { set, _ -> changes.addAndGet(set.size) }
    // (where a change comes from costs a little to ask: of the first few hundred only)
    val written = Snapshot.registerGlobalWriteObserver {
        if (Thread.currentThread() === main && noted.incrementAndGet() <= MOST_NOTED) by.getOrPut(changedBy(Throwable().stackTrace)) { AtomicInteger() }.incrementAndGet()
    }
    var looks = 0
    try {
        while (SystemClock.elapsedRealtime() - from < ms) {
            Thread.sleep(LOOK_EVERY_MS)
            val w = workIn(main.stackTrace)
            seen[w] = (seen[w] ?: 0) + 1; looks++
        }
    } finally { applied.dispose(); written.dispose() }
    val took = (SystemClock.elapsedRealtime() - from).coerceAtLeast(1)
    fun perSecond(n: Int) = (n * 1_000L / took).toInt()
    val share = if (noted.get() > MOST_NOTED) noted.get().toFloat() / MOST_NOTED else 1f
    return Rest(
        page, perSecond(drawn() - frames0), perSecond(changes.get()),
        seen.entries.sortedByDescending { it.value }.map { it.key to it.value * 100 / looks.coerceAtLeast(1) }.take(REST_LINES),
        by.entries.sortedByDescending { it.value.get() }.map { it.key to perSecond((it.value.get() * share).toInt()) }.take(REST_LINES), Moving.now(),
    )
}
private const val MOST_NOTED = 300
private const val LOOK_EVERY_MS = 20L
/** How many lines of each kind are kept for a page. */
internal const val REST_LINES = 6
