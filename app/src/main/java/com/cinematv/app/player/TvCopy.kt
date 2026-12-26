package com.cinematv.app.player

import kotlinx.coroutines.CoroutineScope

/**
 * The TV's copy of the file playing, and the background download that fills it (#121): the rest of this file while the
 * player rests, then the next episodes' ([Filler]). Until 1.65 its state was six of the player's own fields; 1.66's
 * buffering ahead and next-episode preparation change it here. [fileFor] picks the file an episode will play.
 */
internal class TvCopy(scope: CoroutineScope, fileFor: suspend (id: String, fresh: Boolean) -> FileToKeep?) {
    private val filler = Filler(scope, fileFor)

    /** The file in the player, as the cache knows it ("" before the first). */
    var key = ""
        private set
    var url = ""
        private set
    /** This title's copy was dropped once already (it didn't play). */
    private var dropped = false
    private var keptMs = 0L
    private var keptCheckedAt = 0L

    /** Another title: the download stops (it starts again once that one plays). */
    fun newTitle() {
        filler.stop()
        dropped = false
    }

    /** The player is given this file. */
    fun playing(url: String, key: String) {
        this.url = url
        this.key = key
        keptMs = 0L
        keptCheckedAt = 0L
    }

    /** The rest of the file, from [fraction] of it, onto the TV; then the episodes [next]. */
    fun fill(fraction: Double, next: List<String>) {
        filler.next = next
        filler.start(url, key, fraction)
    }

    /** After a jump further than the download has got, it carries on from the new spot ([durMs] ≤ 0: not known). */
    fun jumpedTo(ms: Long, durMs: Long) {
        keptCheckedAt = 0L                    // the timeline's "loaded" part is asked again at the new spot
        if (durMs > 0) filler.moveTo(ms.toDouble() / durMs)
    }

    /** Up to where (ms) the TV has the file without a gap from [pos] (asked every 2 seconds); 0 = not known. */
    fun keptUntil(pos: Long, dur: Long): Long {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - keptCheckedAt > 2_000) {
            keptCheckedAt = now
            keptMs = if (key.isEmpty() || dur <= 0) 0L else MediaCache.keptAhead(key, pos, dur)
        }
        return if (keptMs > 0) (pos + keptMs).coerceAtMost(dur) else 0L
    }

    /** The TV has at least half a minute of the file from [ms]: a jump there plays at once. */
    fun hasAt(ms: Long, dur: Long): Boolean = key.isNotEmpty() && dur > 0 && MediaCache.keptAhead(key, ms, dur) >= minOf(30_000L, dur - ms - 1_000)

    /** The file's length in bytes, when the cache knows it. */
    fun knownLength(): Long? = MediaCache.knownLength(key)

    /** There is a copy to drop: the TV has one of this file, not dropped yet for this title (it looks in the cache). */
    fun canDrop(): Boolean = !dropped && key.isNotEmpty() && MediaCache.has(key)

    /** Stops filling and marks the copy dropped; the caller removes it ([MediaCache.forget], off the main thread). */
    fun drop(): String {
        dropped = true
        filler.stop()
        return key
    }

    fun stop() = filler.stop()
}
