package com.cinematv.app.player

import kotlinx.coroutines.CoroutineScope

/**
 * The TV's copy of the file playing, and the background download that fills it (#121): the rest of this file while the
 * player rests, then the next episodes' ([Filler]). Until 1.65 its state was six of the player's own fields; 1.66's
 * buffering ahead and next-episode preparation change it here. [fileFor] picks the file an episode will play.
 */
internal class TvCopy(
    scope: CoroutineScope,
    /** What the player itself reads from the internet. */
    private val reads: NetworkCount,
    fileFor: suspend (id: String, fresh: Boolean) -> FileToKeep?,
) {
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
        reads.forgetPlace()
        keptMs = 0L
        keptCheckedAt = 0L
    }

    /** The background download, in [fillPlan]'s order, from [fraction] of this file (or where the player has loaded to). */
    fun fill(fraction: Double, durMs: Long, next: List<String>, autoplay: Boolean) =
        filler.start(url, key, durMs, fraction, { reads.at }, next, autoplay)

    /** The download ended a while ago with more to get ([Filler.endedEarly]): [fill] again. */
    fun endedEarly(): Boolean = filler.endedEarly()

    /** A jump: the download at the old place stops at once; [fill] takes it up at the new one, once it has settled. [loaded]: the player holds that place already. */
    fun jumping(loaded: Boolean) {
        filler.stop()
        if (!loaded) reads.forgetPlace()
        keptCheckedAt = 0L                    // the timeline's "loaded" part is asked again at the new spot
    }

    /** Up to where (ms) the TV has the file without a gap on from what the player holds (asked every 2 seconds); 0 = no further. */
    fun keptUntil(pos: Long, buffered: Long, dur: Long): Long {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - keptCheckedAt > 2_000) {
            keptCheckedAt = now
            val total = if (key.isEmpty() || dur <= 0) null else MediaCache.knownLength(key)
            keptMs = if (total == null) 0L else {
                MediaCache.watching(byteAt(pos, dur, total), reads.at)
                // on from the very byte the player has loaded to, when that's still where it is; else from about here
                val at = reads.at.takeIf { it > 0 && kotlin.math.abs(keptEndMs(it, 1L, total, dur) - buffered) < maxOf(60_000L, dur / 10) }
                at?.let { MediaCache.keptTo(key, it, dur, total) }?.takeIf { it > 0 }
                    ?: MediaCache.keptTo(key, byteAt(pos, dur, total), dur, total)
            }
        }
        return if (keptMs > pos) keptMs.coerceAtMost(dur) else 0L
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
