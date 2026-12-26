package com.cinematv.app.player

/**
 * Whether the TV decodes the video as fast as it plays (1.66). A TV can show 4K, say it decodes it, and still drop frames
 * all through one file; a slow connection never looks like that (it stops to load). Judged on proof only: a tenth of
 * the frames dropped in each of six stretches of five seconds in a row, all while playing on undisturbed with enough
 * loaded. A few dropped frames, a start, a jump, a stop, a change of screen mode: none of them count.
 */
internal class DecoderWatch {
    private var from = 0L
    private var shown = 0
    private var dropped = 0
    private var bad = 0
    /** It couldn't keep up with the file playing. */
    var behind = false
        private set

    /** Another file, or place in it. */
    fun newFile() { behind = false; bad = 0; from = 0L }

    /**
     * The decoder's counts so far ([shown] on screen, [dropped] too late for it) at [now] (ms, a steady clock).
     * [undisturbed]: playing, at normal speed or slower, with seconds loaded ahead. True once it's proven it can't keep up.
     */
    fun step(now: Long, shown: Int, dropped: Int, undisturbed: Boolean): Boolean {
        // (fewer than before: another decoder has started)
        if (!undisturbed || from == 0L || shown < this.shown || dropped < this.dropped) {
            bad = 0
            begin(now + SETTLE_MS, shown, dropped)
            return false
        }
        if (now < from) { begin(from, shown, dropped); return false }
        if (now - from < STRETCH_MS) return false
        val late = dropped - this.dropped
        val all = late + shown - this.shown
        bad = if (all >= ENOUGH_FRAMES && late * 10 >= all) bad + 1 else 0
        begin(now, shown, dropped)
        if (bad < STRETCHES) return false
        bad = 0
        behind = true
        return true
    }

    private fun begin(at: Long, shown: Int, dropped: Int) { from = at; this.shown = shown; this.dropped = dropped }

    private companion object {
        const val SETTLE_MS = 5_000L
        const val STRETCH_MS = 5_000L
        const val STRETCHES = 6
        const val ENOUGH_FRAMES = 50
    }
}

/** The quality to go to when the TV can't decode [current] smoothly: the next one down, never below 720p; null: none. */
internal fun easierFor(heights: List<Int>, current: Int): Int? {
    val height = heights.getOrNull(current) ?: return null
    return heights.indices.filter { heights[it] in 720 until height }.maxByOrNull { heights[it] }
}

/** Is the decoder [name] the TV's own chip, or a program (Google's names for those; both old and new)? */
internal fun hardware(name: String): Boolean =
    !name.startsWith("OMX.google.", ignoreCase = true) && !name.startsWith("c2.android.", ignoreCase = true) && !name.contains(".sw.", ignoreCase = true)
