package com.cinematv.app.player

import com.cinematv.app.data.model.TranscodedFile
import kotlin.math.pow

// Which quality to play as the connection changes (1.66). Plain numbers in, a decision out: no player, no clock and no
// network here, so each case is tested on its own (QualityControlTest); PlayerViewModel reads the player every half
// second and carries the decision out.
//
// Cinemana sends each quality as a whole file of its own, not as short pieces to pick from. Changing quality therefore
// opens another file: what was loaded ahead is thrown away and the picture holds for a moment. So a change has to be
// worth that, and it's compared with the waiting it saves.

/** An average that forgets: what's [halfLifeMs] old counts half. */
internal class Averaged(private val halfLifeMs: Double) {
    private var sum = 0.0
    var ms = 0L
        private set

    fun add(value: Double, forMs: Long) {
        val keep = 0.5.pow(forMs / halfLifeMs)
        sum = sum * keep + value * (1 - keep)
        ms += forMs
    }

    /** (its first seconds aren't pulled down by starting from nothing) */
    val value: Double get() = if (ms <= 0) 0.0 else sum / (1 - 0.5.pow(ms / halfLifeMs))
    fun clear() { sum = 0.0; ms = 0L }
}

/** What a connection keeps up, bits a second: [steady] over its last half minute or so, [sure] the lower of that and now. */
internal class Sustained {
    private val fast = Averaged(4_000.0)
    private val slow = Averaged(30_000.0)
    var lastAt = 0L
        private set
    val sampledMs get() = fast.ms
    val steady: Double get() = slow.value
    val sure: Double get() = minOf(fast.value, slow.value)

    fun add(bytes: Long, forMs: Long, now: Long) {
        val v = bytes * 8_000.0 / forMs
        fast.add(v, forMs); slow.add(v, forMs)
        lastAt = now
    }

    fun clear() { fast.clear(); slow.clear(); lastAt = 0L }
}

/** The player at one moment. Times in ms ([now]: any steady clock), [positionMs]… of the video. */
internal data class Reading(
    val now: Long,
    val positionMs: Long,
    val durationMs: Long,
    /** Loaded in the player without a gap up to here. */
    val bufferedToMs: Long,
    /** On the TV without a gap up to here (0: not). */
    val keptToMs: Long = 0L,
    val speed: Float = 1f,
    /** The player is loading (not resting with enough ahead). */
    val loading: Boolean,
    /** ...from the internet, not from the TV's copy. */
    val fromNetwork: Boolean,
    val wantsToPlay: Boolean = true,
    /** Everything the player's own reads / the background download have brought in from the internet so far. */
    val playerBytes: Long,
    val downloadBytes: Long = 0L,
    /** The stop to load under way: how long (0: none), and whether it's too long; three stops within two minutes. */
    val stoppedMs: Long = 0L,
    val stoppedTooLong: Boolean = false,
    val threeStops: Boolean = false,
    /** How long the last file took to show its picture: what a change costs (-1: not known). */
    val openMs: Long = -1L,
)

/** A file's average bitrate from its size and length; 0 when either isn't known, or they make no sense together. */
internal fun bitrateOf(bytes: Long, durationMs: Long): Long =
    if (bytes <= 0 || durationMs <= 0) 0L
    else (bytes * 8_000.0 / durationMs).toLong().takeIf { it in 100_000L..200_000_000L } ?: 0L

/** The waiting is looked at this far ahead: further, the connection will have changed. */
internal const val LOOK_AHEAD_MS = 300_000L

/**
 * How long playing on in this file would wait for it over the next [LOOK_AHEAD_MS] (or to its end): [fill] seconds of
 * video come in each second, [aheadMs] are here already, [remainingMs] are left to play at [speed].
 */
internal fun waitAhead(fill: Double, aheadMs: Long, remainingMs: Long, speed: Float): Double {
    val h = minOf(remainingMs.toDouble(), LOOK_AHEAD_MS * speed.toDouble())
    if (aheadMs >= h) return 0.0
    if (fill <= 0) return Double.POSITIVE_INFINITY
    return ((h - aheadMs) / fill - h / speed).coerceAtLeast(0.0)
}

/** How long until what's ahead runs out (ms); endless when it isn't shrinking. */
internal fun emptyIn(fill: Double, aheadMs: Long, speed: Float): Double =
    if (fill >= speed) Double.POSITIVE_INFINITY else aheadMs / (speed - fill)

/**
 * Follows one title after another. Lower: before the video would stop (what's ahead is about to run out, and going on
 * would wait longer than a change costs), or at a stop the connection won't soon end. Higher again: only up to the quality
 * the title started in, once the connection has kept up well more than that for a while, and with enough left to watch.
 * Never when the quality was picked by hand; never while nothing comes in at all (another file wouldn't either).
 */
internal class QualityControl {
    /** The player's own loading from the internet; and everything the connection brought (the downloads too). */
    private val playback = Sustained()
    private val link = Sustained()
    /** Seconds of video that came in each second of loading: the file as it is just here, not its average. */
    private val filling = Averaged(4_000.0)

    private var last: Reading? = null
    private var outageMs = 0L
    /** Just opened, or jumped: nothing has come yet (that wait is the asking's, not the connection's speed). */
    private var asking = true
    private var riskSince = 0L
    private var goodSince = 0L
    private var changedAt = 0L
    private var roseAt = 0L
    private var failedRises = 0
    private var highest = 0
    var byHand = false
        private set

    /** Another title, starting [startHeight] tall; [byHand]: a quality picked for its show. The connection is the same. */
    fun newTitle(startHeight: Int, byHand: Boolean, now: Long) {
        highest = startHeight
        this.byHand = byHand
        failedRises = 0
        roseAt = 0L
        changedAt = now
        jumped()
    }

    /** Picked in the Quality panel: it stays, whatever the connection does. */
    fun picked() { byHand = true }

    /** The files above [height] can't be played: never back to them. */
    fun cantPlayAbove(height: Int) { highest = minOf(highest, height) }

    /** Another place in the file: what was measured of its loading there doesn't count here. */
    fun jumped() { last = null; filling.clear(); riskSince = 0L; asking = true }

    /** The connection dropped: what it did before says nothing about when it comes back. */
    fun connectionFailed() { outageMs = OUTAGE_MS }

    /** The quality was changed from [from] to [to] (heights) by the player. */
    fun changed(from: Int, to: Int, now: Long) {
        // went up and had to come down again soon: the next time it waits four times as long
        if (to < from && roseAt > 0 && now - roseAt < SOON_MS) failedRises++
        roseAt = if (to > from) now else 0L
        changedAt = now
        goodSince = 0L
        jumped()
    }

    /** Takes in a new reading; the file (its index in [files]) to change to, or null: stay. [bitrates]: 0 = not known. */
    fun step(r: Reading, files: List<TranscodedFile>, current: Int, bitrates: List<Long>): Int? {
        measure(r)
        val file = files.getOrNull(current)
        if (file == null || byHand || !r.wantsToPlay || r.durationMs <= 0 || wholeHere(r)) {
            riskSince = 0L; goodSince = 0L
            return null
        }
        return lower(r, files, current, bitrates) ?: higher(r, files, current, bitrates, RISE_WORTH_MS)
    }

    /**
     * A jump to [toMs], where nothing is loaded: the file is opened there anyway, so going up again costs nothing more.
     * The file to open instead, or null. (Judged by the last reading: call it before [jumped].)
     */
    fun atJump(toMs: Long, files: List<TranscodedFile>, current: Int, bitrates: List<Long>): Int? {
        val r = last ?: return null
        if (byHand || wholeHere(r)) return null
        return higher(r.copy(positionMs = toMs, bufferedToMs = toMs + ENOUGH_AHEAD_MS), files, current, bitrates, RISE_WORTH_AT_JUMP_MS)
    }

    private fun wholeHere(r: Reading) = r.durationMs > 0 && maxOf(r.bufferedToMs, r.keptToMs) >= r.durationMs - 1_000

    private fun measure(r: Reading) {
        val p = last
        last = r
        if (r.now - playback.lastAt > STALE_MS) playback.clear()
        if (r.now - link.lastAt > STALE_MS) link.clear()
        if (p == null) return
        val ms = r.now - p.now
        if (ms !in 100L..2_000L) return
        val got = (r.playerBytes - p.playerBytes).coerceAtLeast(0L)
        val downloaded = (r.downloadBytes - p.downloadBytes).coerceAtLeast(0L)
        if (p.loading && r.loading && p.fromNetwork && r.fromNetwork) {
            if (got == 0L) outageMs += ms
            else {
                // back after a break: measured afresh (the silence isn't the connection's speed)
                if (outageMs >= OUTAGE_MS) { playback.clear(); link.clear(); filling.clear() }
                outageMs = 0L
                asking = false
            }
            if (outageMs >= OUTAGE_MS || asking) return
            playback.add(got, ms, r.now)
            link.add(got + downloaded, ms, r.now)
            val more = r.bufferedToMs - p.bufferedToMs
            if (more >= 0) filling.add(more.toDouble() / ms, ms)
        } else if (downloaded > 0) {
            // the player rests: the background download shows what the connection can do
            link.add(downloaded, ms, r.now)
        }
    }

    private fun lower(r: Reading, files: List<TranscodedFile>, current: Int, bitrates: List<Long>): Int? {
        val rate = bitrates.getOrElse(current) { 0L }
        val ahead = (maxOf(r.bufferedToMs, r.keptToMs) - r.positionMs).coerceAtLeast(0L)
        val seen = filling.value.takeIf { filling.ms >= 4_000 }
        // on average (the file's bitrate), and just here
        val average = if (rate > 0 && playback.sampledMs > 0) playback.steady / rate else seen
        val here = seen ?: average
        val cost = r.openMs.coerceIn(1_000L, 8_000L) + LOWER_COST_MS
        val waits = average != null && waitAhead(average, ahead, r.durationMs - r.positionMs, r.speed) > cost
        val runsOut = here != null && emptyIn(here, ahead, r.speed) <= LEAD_MS
        if (!(waits && runsOut && r.loading && r.fromNetwork)) riskSince = 0L else if (riskSince == 0L) riskSince = r.now

        if (outageMs >= OUTAGE_MS) return null
        val ample = average != null && average >= AMPLE * r.speed
        val change = when {
            // it did stop: too long, or again and again (unless the connection is fast between its breaks)
            r.stoppedTooLong || r.threeStops -> playback.sampledMs >= 3_000 && !ample
            r.stoppedMs >= 2_000 -> playback.sampledMs >= 5_000 && waits
            // it's about to
            else -> riskSince > 0 && r.now - riskSince >= 2_000 && playback.sampledMs >= 8_000 && r.now - changedAt >= SETTLE_MS
        }
        return if (change) lowerFor(playback.steady, r.speed, files, current, bitrates) else null
    }

    private fun higher(r: Reading, files: List<TranscodedFile>, current: Int, bitrates: List<Long>, worthMs: Long): Int? {
        val height = files.getOrNull(current)?.height ?: return null
        val to = if (link.sampledMs < 10_000 || r.now - link.lastAt > FRESH_MS) null
            else files.indices.filter {
                val b = bitrates.getOrElse(it) { 0L }
                files[it].height in height + 1..highest && b > 0 && b * r.speed * RISE_ROOM <= link.sure
            }.maxByOrNull { files[it].height }
        if (to == null) { goodSince = 0L; return null }
        if (goodSince == 0L) goodSince = r.now
        val wait = RISE_AFTER_MS shl (2 * failedRises).coerceAtMost(8)
        return to.takeIf {
            r.now - goodSince >= STEADY_MS && r.now - changedAt >= wait &&
                (r.durationMs - r.positionMs) / r.speed >= worthMs &&
                r.bufferedToMs - r.positionMs >= ENOUGH_AHEAD_MS && !r.threeStops && r.stoppedMs == 0L
        }
    }

    private companion object {
        /** Nothing at all for this long while loading: a break, not a slow connection. */
        const val OUTAGE_MS = 3_000L
        /** What was measured this long ago is forgotten; going up needs it this fresh. */
        const val STALE_MS = 120_000L
        const val FRESH_MS = 60_000L
        /** Changes when about this much time is left (what's loaded ahead is lost by it, so not sooner). */
        const val LEAD_MS = 10_000.0
        /** After a change (or a title's start), this long before a stop is predicted again. */
        const val SETTLE_MS = 10_000L
        /** What a lower picture is worth, on top of the moment the change takes. */
        const val LOWER_COST_MS = 4_000L
        /** This much faster than needed, and it still stops: breaks, which a lower quality wouldn't mend. */
        const val AMPLE = 2.0
        /** Up: this much more than the quality needs, kept for this long, this long after the last change. */
        const val RISE_ROOM = 1.5
        const val STEADY_MS = 60_000L
        const val RISE_AFTER_MS = 120_000L
        const val SOON_MS = 300_000L
        const val ENOUGH_AHEAD_MS = 20_000L
        /** Up only with this much left to watch; less at a jump, where it costs nothing. */
        const val RISE_WORTH_MS = 600_000L
        const val RISE_WORTH_AT_JUMP_MS = 120_000L
    }
}

/**
 * The quality to go down to from [current] when [bps] come in: the highest that needs a fifth less than that, straight to
 * it (each change interrupts); when none does, the lowest. A file whose bitrate isn't known is tried as it comes. Null:
 * nothing lower.
 */
internal fun lowerFor(bps: Double, speed: Float, files: List<TranscodedFile>, current: Int, bitrates: List<Long>): Int? {
    val cur = files.getOrNull(current) ?: return null
    val below = files.indices.filter { files[it].height in 1 until cur.height }.sortedByDescending { files[it].height }
    return below.firstOrNull { i ->
        val b = bitrates.getOrElse(i) { 0L }
        b <= 0 || b * speed * 1.25 <= bps
    } ?: below.lastOrNull()
}
