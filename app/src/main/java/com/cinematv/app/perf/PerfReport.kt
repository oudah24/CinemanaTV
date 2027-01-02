package com.cinematv.app.perf

import com.cinematv.app.player.inOrder
import com.cinematv.app.ui.t
import java.util.Locale

data class SpreadNow(val count: Int = 0, val typical: Float? = null, val slow: Float? = null, val worst: Float = 0f)
data class FramesNow(val drawn: Int = 0, val slowShare: Float = 0f, val droppedShare: Float = 0f, val slow: Float? = null, val worst: Float = 0f)

private val WORK_MOMENTS = listOf(Moment.IDLE, Moment.BACK, Moment.OPENING, Moment.MOVING, Moment.STARTED, Moment.STARTING)

/** What [Perf] has counted, at one moment. */
data class PerfNow(
    val version: String, val android: String, val tv: String, val at: Long, val usedMs: Long, val refreshHz: Float, val starts: List<Start>,
    val answers: SpreadNow, val pages: SpreadNow, val moving: FramesNow, val frames: List<Pair<String, FramesNow>>, val frozen: Int,
    val heapMb: Int, val peakHeapMb: Int, val limitMb: Int, val nativeMb: Int, val peakNativeMb: Int,
    val totalMb: Int, val peakTotalMb: Int, val graphicsMb: Int,
    val gcCount: Long, val gcMs: Long, val gcWaitedMs: Long, val cpuShare: Float, val ownShare: Float, val threads: Int,
    val stretches: List<Stretch>,
    val pictures: List<Pair<String, LaneNow>>, val pictureMemoryMb: Pair<Int, Int>, val pictureTvMb: Int,
    val requests: List<Pair<String, LaneNow>>, val connections: Int, val repeated: Int, val repeatedTop: List<Pair<String, Int>>,
    val stalls: List<Stall> = emptyList(), val moments: List<MomentNow> = emptyList(),
    val works: List<Pair<Work, List<Int>>> = emptyList(), val watched: Boolean = true, val downloadedAgain: Int = 0, val picturesDownloaded: Int = 0,
    val rests: List<Rest> = emptyList(),
)

/** The frames of a [moment]: as counted, refreshes missed, and its stalls ([Stalls.of]). */
data class MomentNow(val moment: Moment, val frames: FramesNow, val missed: Int, val stalls: List<Int>)

/** A part of the page: lines (what, how much), or a table (its first line the columns' names). */
sealed interface Part {
    val title: String
    data class Lines(override val title: String, val lines: List<Pair<String, String>>) : Part
    data class Table(override val title: String, val head: List<String>, val rows: List<List<String>>) : Part
}

/** One of the page's tabs, each made to fit the screen whole (one photo of it): its left half and its right, and what's under both. */
data class Tab(val name: String, val left: List<Part>, val right: List<Part>, val under: List<Part> = emptyList(), val small: Boolean = false)

internal fun timeText(ms: Float?): String = when {
    ms == null -> "—"
    ms < 1_000f -> "${ms.toInt()} ms"
    else -> String.format(Locale.US, "%.1f s", ms / 1_000f)
}
internal fun share(part: Float): String = (part * 100f).let { p -> if (p == 0f || p >= 10f) "${Math.round(p)} %" else String.format(Locale.US, "%.1f %%", p) }
internal fun sizeText(bytes: Long): String = String.format(Locale.US, if (bytes < 100L shl 20) "%.1f MB" else "%.0f MB", bytes / 1_048_576f)

/** How long in all: "45 s", "12 min", "2 h 05 min". */
internal fun lasted(ms: Long): String = when {
    ms < 60_000 -> "${ms / 1_000} s"
    ms < 3_600_000 -> "${ms / 60_000} min"
    else -> "${ms / 3_600_000} h " + String.format(Locale.US, "%02d min", ms / 60_000 % 60)
}

/** "0:42", "3:05": hours and minutes. */
internal fun clock(ms: Long): String = "${ms / 3_600_000}:" + String.format(Locale.US, "%02d", ms / 60_000 % 60)

private fun pageName(id: String): String = when (id) {
    "" -> t("All pages"); "mylist" -> t("My List"); "favorites" -> t("Favourites"); "title" -> t("A title's page")
    "player" -> t("Player"); "person" -> t("Person"); "list" -> t("Lists"); "login" -> t("Sign in"); "starting" -> t("While starting")
    else -> t(id.replaceFirstChar { it.uppercase() })
}

private fun startRow(name: String, kind: Char, starts: List<Start>): List<String> {
    val all = starts.filter { it.kind == kind }.map { it.ready }
    return listOf(name, timeText(all.lastOrNull()?.toFloat()), timeText(middle(all)?.toFloat()), "${all.size}")
}

private fun spreadRow(name: String, s: SpreadNow) = listOf(name, timeText(s.typical), timeText(s.slow), timeText(if (s.count == 0) null else s.worst), "${s.count}")

private fun framesRow(name: String, f: FramesNow) =
    listOf(name, "${f.drawn}", share(f.slowShare), share(f.droppedShare), timeText(f.slow), timeText(if (f.drawn == 0) null else f.worst))

private fun laneRow(name: String, l: LaneNow): List<String> {
    fun of(n: Int) = if (l.asked == 0) "—" else share(n.toFloat() / l.asked)
    return listOf(name, "${l.asked}", of(l.memory), of(l.tv), of(l.internet), "${l.failed}", timeText(l.typical))
}

private fun momentName(m: Moment): String = when (m) {
    Moment.STARTING -> t("Starting"); Moment.STARTED -> t("Just started"); Moment.BACK -> t("After Back")
    Moment.OPENING -> t("Opening a page"); Moment.MOVING -> t("Moving"); Moment.IDLE -> t("Nothing pressed")
}

private fun partNames() = listOf(t("Other work"), t("Making"), t("Placing, drawing"), t("Handing over"), t("Graphics"), t("No processor"))

private fun workName(w: Work): String = w.own + " · " + when (w.kind) {
    WorkKind.AHEAD -> t("made ahead"); WorkKind.TREE -> t("for accessibility"); WorkKind.CARDS -> t("a list's cards"); WorkKind.REMAKING -> t("remade")
    WorkKind.PLACING -> t("placed"); WorkKind.DRAWING -> t("drawn"); WorkKind.KEYS -> t("a key's"); WorkKind.COROUTINE -> t("the app's own"); WorkKind.OTHER -> t("Android's")
}

/** The longest stalls: all of it measured; last, what the app's thread was seen doing meanwhile. */
private fun stallTable(stalls: List<Stall>, n: Int) = Part.Table(
    t("Longest stalls") + " (ms) · " + t("last: what the app's thread was seen doing"),
    listOf(t("Page"), t("When"), t("In all")) + partNames() + t("Seen at"),
    stalls.take(n).map { s ->
        listOf(pageName(s.page), momentName(s.moment) + if (s.after >= 0) String.format(Locale.US, " +%.1f s", s.after / 1_000f) else "", "${s.total}") +
            s.parts.map { "$it" } + "${s.queued}" + (s.work?.let(::workName) ?: "—")
    },
)

/** The whole page's words, from what was counted. */
fun report(n: PerfNow): List<Tab> {
    val cold = n.starts.lastOrNull { it.kind == 'C' }
    fun step(ms: Int?) = timeText(ms?.takeIf { it > 0 }?.toFloat())
    val minutes = n.usedMs / 60_000f
    return listOf(
        Tab(
            t("Speed"),
            left = listOf(
                Part.Table(t("Starting, until Home answers"), listOf("", t("Last"), t("Typical"), t("How many")), listOf(
                    startRow(t("Cold (app closed)"), 'C', n.starts), startRow(t("Warm (in memory)"), 'W', n.starts), startRow(t("Coming back to it"), 'R', n.starts),
                )),
                Part.Lines(t("The last cold start"), listOf(
                    t("Window made") to step(cold?.window), t("First picture") to step(cold?.picture),
                    t("Home's rows") to step(cold?.rows), t("Ready for the remote") to step(cold?.ready),
                )),
                Part.Table(t("Answering the remote"), listOf("", t("Typical"), "95 %", t("Worst"), t("How many")), listOf(
                    spreadRow(t("Arrow to picture"), n.answers), spreadRow(t("Opening a page"), n.pages),
                )),
            ),
            right = listOf(
                Part.Table(
                    t("Smoothness") + " · " + shown(String.format(Locale.US, "%.2f Hz", n.refreshHz)),
                    listOf("", t("Frames"), t("Slow"), t("Missed"), "95 %", t("Worst")),
                    (listOf(framesRow(t("While moving"), n.moving)) + n.frames.map { framesRow(pageName(it.first), it.second) }).take(12),
                ),
                Part.Lines("", listOf(t("Froze over 0.7 s") to "${n.frozen}")),
            ),
            under = listOf(stallTable(n.stalls, 6)), small = true,
        ),
        Tab(
            t("Memory and long use"),
            left = listOf(
                Part.Lines(t("Memory (now, highest)"), listOf(
                    t("The app's own") to "${n.heapMb} MB, ${n.peakHeapMb} MB / ${n.limitMb} MB",
                    t("Outside its limit") to "${n.nativeMb} MB, ${n.peakNativeMb} MB",
                    t("In all, on the TV") to "${n.totalMb} MB, ${n.peakTotalMb} MB",
                    t("Of it, graphics") to if (n.graphicsMb > 0) "${n.graphicsMb} MB" else "—"      // (the Cube doesn't tell),
                )),
                Part.Lines(t("Memory clean-ups"), listOf(
                    t("How many") to "${n.gcCount}" + if (minutes >= 1f) String.format(Locale.US, " (%.1f / min)", n.gcCount / minutes) else "",
                    t("Took in all") to timeText(n.gcMs.toFloat()), t("Held the app up") to timeText(n.gcWaitedMs.toFloat()),
                )),
                Part.Lines(t("Processor"), listOf(
                    t("The app (100 % is one core)") to share(n.cpuShare / 100f), t("Of it, this measuring") to String.format(Locale.US, "%.2f %%", n.ownShare),
                    t("Threads") to "${n.threads}",
                )),
            ),
            right = listOf(
                Part.Table(
                    t("Over the session"),
                    listOf(t("Until"), t("Memory"), t("In all"), t("Processor"), t("Missed"), t("Internet")),
                    n.stretches.map { s -> listOf(clock(s.untilMs), "${s.heapMb} MB", if (s.totalMb > 0) "${s.totalMb} MB" else "—", "${s.cpu} %", share(s.droppedShare), sizeText(s.bytes)) },
                ),
            ),
        ),
        Tab(
            t("Pictures and internet"),
            left = listOf(
                Part.Table(
                    t("Pictures: where they came from"),
                    listOf("", t("Asked"), t("Memory"), t("The TV"), t("Internet"), t("Failed"), t("Typical")),
                    n.pictures.map { laneRow(t(it.first), it.second) },
                ),
                Part.Lines(t("Kept pictures"), listOf(
                    t("In memory") to "${n.pictureMemoryMb.first} / ${n.pictureMemoryMb.second} MB", t("On the TV") to "${n.pictureTvMb} MB",
                    t("Downloaded, and of them before") to "${n.picturesDownloaded}, ${n.downloadedAgain}",
                )),
                Part.Lines(t("Pictures that failed"), n.pictures.map { it.second }.let { all ->
                    val gone = all.sumOf { it.gone }; val unreadable = all.sumOf { it.unreadable }
                    listOf(t("Not there") to "$gone", t("Not readable") to "$unreadable" + (all.flatMap { it.why.entries }.groupBy({ it.key }, { it.value }).maxByOrNull { it.value.sum() }?.let { " · " + it.key } ?: ""), t("On the way") to "${all.sumOf { it.failed } - gone - unreadable}")
                }),
            ),
            right = listOf(
                Part.Table(
                    t("Internet"),
                    listOf("", t("Asked"), "MB", t("The TV"), t("Failed"), t("Typical"), "95 %"),
                    n.requests.map { (name, l) -> listOf(t(name), "${l.asked}", String.format(Locale.US, "%.1f", l.bytes / 1_048_576f), "${l.tv}", "${l.failed}", timeText(l.typical), timeText(l.slow)) },
                ),
                Part.Lines(t("Asked again within 10 minutes"), listOf(t("In all") to "${n.repeated}") + n.repeatedTop.map { it.first to "${it.second}" }),
                Part.Lines("", listOf(t("New connections") to "${n.connections}")),
            ),
        ),
        Tab(
            t("Stalls"), left = emptyList(), right = emptyList(), small = true,
            under = listOf(
                Part.Table(
                    t("By moment: refreshes missed, and the stalls (80 ms or more) with the time in them, each counted once"),
                    listOf("", t("Frames"), t("Missed"), t("Stalls")) + partNames(),
                    n.moments.map { m -> listOf(momentName(m.moment), "${m.frames.drawn}", "${m.missed}", "${m.stalls[0]}") + m.stalls.drop(1).map { timeText(it.toFloat()) } },
                ),
                Part.Table(
                    if (n.watched) t("What the app's thread was seen doing while busy without a break (ms)") else t("This TV doesn't tell what the app's thread does"),
                    listOf(t("Work"), t("In all")) + WORK_MOMENTS.map(::momentName),
                    n.works.map { (w, ms) -> listOf(workName(w), "${ms.sum()}") + WORK_MOMENTS.map { "${ms[it.ordinal]}" } },
                ),
            ),
        ),
        // (a page drawn on and on with nothing pressed: what it's at, and what changes)
        n.rests.take(2).let { rests ->
            Tab(
                t("At rest"), small = true,
                left = if (rests.isEmpty()) listOf(Part.Lines(t("Rest on a page for 20 seconds without pressing anything, then come back here"), emptyList())) else rests.map { r ->
                    Part.Table(
                        pageName(r.page) + " · " + shown("${r.frames}") + " " + t("frames a second") + " · " + t("drawing in") + " " + shown("${r.busy} / ${r.looks}"), listOf(t("Seen at"), "%"),
                        r.seen.map { (w, part) -> listOf(w?.let(::workName) ?: t("nothing to do"), "$part") },
                    )
                },
                right = rests.map { r ->
                    Part.Table(
                        shown("${r.changes}") + " " + t("changes a second") + " · " + t("moving:") + " " + r.moving.joinToString(", ").ifEmpty { "—" }, listOf(t("Changed by"), t("a second")),
                        listOf(listOf(t("Something waiting for the next frame"), shown("${r.waiting} %"))) + r.asked.map { (view, many) -> listOf(view + " · " + t("asked to be drawn"), "$many") } +
                            r.by.map { (who, many) -> listOf(who, "$many") },
                    )
                },
            )
        },
    )
}

/** A value in reading order, in Arabic too. */
internal fun shown(value: String): String = inOrder(value)
