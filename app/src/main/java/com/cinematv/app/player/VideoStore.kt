@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan

// What the videos on the TV (MediaCache) hold, in which order they come and which go first: each a plain decision, or
// tested without a player (VideoStoreTest).

/** Storage always left to the TV, whatever the videos would like. */
internal const val LEFT_FREE = 300L shl 20

/** The room for videos: half of what's free (counting what they hold), at most 6 GB, [LEFT_FREE] never touched. */
internal fun roomFor(free: Long, used: Long): Long =
    minOf((free + used) / 2, free + used - LEFT_FREE).coerceIn(0L, 6L shl 30)

/**
 * Makes room among the videos: those not needed now go first, the longest unread of them; then what has been watched of
 * the file playing, the earliest first; then the next episodes, the furthest first; what's coming of the file playing
 * last. Until 1.66 only how long ago counted, with a room set once when the app opened. Called by the cache, under its
 * own lock.
 */
internal class RoomEvictor(private val free: () -> Long, private val now: () -> Long) : CacheEvictor {
    @Volatile var needed: List<String> = emptyList()
        set(keys) {
            if (keys.firstOrNull() != field.firstOrNull()) { watchedAt = 0L; readAt = 0L; fromInternet = -1L }
            field = keys
        }
    /** About which byte of the first of them is being watched. */
    @Volatile var watchedAt = 0L
        private set
    /** Where in it the player last read, from the TV's copy or the internet: exact, but as far as it has loaded. */
    @Volatile private var readAt = 0L
    @Volatile private var fromInternet = -1L
    private val spans = java.util.TreeSet<CacheSpan>(compareBy<CacheSpan> { it.lastTouchTimestamp }.then(Comparator { a, b -> a.compareTo(b) }))
    @Volatile private var used = 0L
    @Volatile private var ready = false
    private var room = 0L
    private var lookedAt = Long.MIN_VALUE

    @Synchronized fun room(): Long {
        val t = now()
        if (lookedAt == Long.MIN_VALUE || t - lookedAt >= 60_000L) { lookedAt = t; room = roomFor(free(), used) }
        return room
    }

    /** The first of [needed] is watched at about byte [at]; the player has read to byte [read] from the internet (-1: not known). */
    fun watching(at: Long, read: Long) {
        watchedAt = at
        // (only when it has moved: it stands still while the TV's copy is read, further on)
        if (read != fromInternet) { fromInternet = read; if (read >= INDEX_MAX) readAt = read }
    }

    /** The cache starts over, empty. */
    @Synchronized fun restart() { spans.clear(); used = 0L; ready = false; lookedAt = Long.MIN_VALUE }

    override fun requiresCacheSpanTouches() = true
    // (while the cache reads what it holds, the sum isn't known: nothing goes before it is)
    override fun onCacheInitialized() { ready = true; synchronized(this) { lookedAt = Long.MIN_VALUE } }
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) { if (length > 0) makeRoom(cache, length) }
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        synchronized(this) { if (spans.add(span)) used += span.length }
        makeRoom(cache, 0L)
    }
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) { synchronized(this) { if (spans.remove(span)) used -= span.length } }
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        // (its start is read for the index, too: that says nothing about where it's watched)
        if (newSpan.position >= INDEX_MAX && newSpan.key == needed.firstOrNull()) readAt = newSpan.position
        onSpanRemoved(cache, oldSpan)
        synchronized(this) { if (spans.add(newSpan)) used += newSpan.length }
    }

    private fun makeRoom(cache: Cache, more: Long) {
        if (!ready) return
        while (used + more > room()) cache.removeSpan(first() ?: return)
    }

    /** The one to go first. */
    @Synchronized private fun first(): CacheSpan? {
        val order = needed
        fun rank(s: CacheSpan) = order.indexOf(s.key).let { if (it < 0) Int.MAX_VALUE else it }
        spans.firstOrNull { rank(it) == Int.MAX_VALUE }?.let { return it }
        // What's been watched of the file playing. Its first [INDEX_MAX] bytes, with its index, stay (any reload reads all of it), and a
        // little for a jump back. [watchedAt] is only about right, so nothing the player hasn't read yet goes by it.
        val playing = order.firstOrNull()
        val behind = minOf(watchedAt, readAt) - room / 20
        spans.filter { it.key == playing && it.position >= INDEX_MAX && it.position + it.length <= behind }
            .minByOrNull { it.position }?.let { return it }
        spans.filter { it.key != playing }.maxByOrNull(::rank)?.let { return it }
        return spans.maxByOrNull { it.position }
    }
}

/** A stretch of a file to have on the TV. */
internal enum class Part { INDEX, AHEAD, REST, START, WHOLE }

/** [part] of the file playing ([episode] 0) or of the [episode]th after it. */
internal data class Piece(val episode: Int, val part: Part)

/**
 * What's downloaded while watching, in order: the file playing for the next quarter of an hour, then the next episode's
 * beginning (so it starts at once even when nothing else gets done), then the rest of this one. Whole episodes after that
 * only when they play by themselves: the next one, the beginnings of the ones after it, then those.
 */
internal fun fillPlan(next: Int, autoplay: Boolean): List<Piece> = buildList {
    add(Piece(0, Part.INDEX)); add(Piece(0, Part.AHEAD))
    if (next > 0) add(Piece(1, Part.START))
    add(Piece(0, Part.REST))
    if (!autoplay || next <= 0) return@buildList
    add(Piece(1, Part.WHOLE))
    for (i in 2..next) add(Piece(i, Part.START))
    for (i in 2..next) add(Piece(i, Part.WHOLE))
}

/** The start of a file, where its index usually is; and the largest index read ahead. */
internal const val INDEX_BYTES = 4L shl 20
internal const val INDEX_MAX = 12L shl 20

/** How many bytes [part] is of a file [total] long that plays for about [durationMs]. */
internal fun partBytes(part: Part, total: Long, durationMs: Long): Long {
    fun of(ms: Long) = if (durationMs <= 0) total else (total.toDouble() * ms / durationMs).toLong()
    return when (part) {
        Part.INDEX -> INDEX_BYTES
        Part.AHEAD -> of(15 * 60_000L)
        Part.START -> of(90_000L).coerceIn(2 * INDEX_BYTES, 16 * INDEX_BYTES)
        Part.REST, Part.WHOLE -> total
    }.coerceAtMost(total)
}

/**
 * The byte the background download of the file playing goes on from: the first one missing after what the player has read
 * itself ([loadedTo]; -1: not known) or, once that's behind what's being watched ([watched], about), after that.
 * [cached]: how much is on the TV from a byte on.
 */
internal fun fillFrom(loadedTo: Long, watched: Long, total: Long, cached: (Long) -> Long): Long {
    if (loadedTo in 1..total) {
        val end = loadedTo + cached(loadedTo)
        if (end >= watched) return end
    }
    val on = cached(watched)
    // (not there: a little before, as where a second is in the file is only about right)
    return if (on > 0) watched + on else watched - watched / 32
}

/** About which byte of a file [total] long is at [positionMs] (its bitrate varies: not exact). */
internal fun byteAt(positionMs: Long, durationMs: Long, total: Long): Long =
    if (durationMs <= 0) 0L else (total.toDouble() * positionMs / durationMs).toLong().coerceIn(0L, total)

/** Up to where (ms) a file is on the TV, given [kept] bytes of it from byte [at]; 0 = not there. To its end: its length. */
internal fun keptEndMs(at: Long, kept: Long, total: Long, durationMs: Long): Long = when {
    total <= 0 || durationMs <= 0 -> 0L
    at + kept.coerceAtLeast(0L) >= total -> durationMs
    kept <= 0 -> 0L
    else -> ((at + kept).toDouble() / total * durationMs).toLong()
}

/**
 * Where an MP4's index ("moov": where each picture and sound is in the file; the player needs all of it before anything
 * plays) is, from the file's first bytes [head]: near the start, or after the pictures. Null: another kind of file.
 */
internal fun indexRange(head: ByteArray, total: Long): LongRange? {
    fun int(i: Int) = (0..3).fold(0L) { n, k -> (n shl 8) or (head[i + k].toLong() and 0xff) }
    var at = 0L
    var seen = false
    while (at + 16 <= head.size) {
        val i = at.toInt()
        val type = String(head, i + 4, 4, Charsets.ISO_8859_1)
        if (!seen && type != "ftyp") return null
        seen = true
        var size = int(i)
        if (size == 1L) size = (int(i + 8) shl 32) or int(i + 12)
        if (size == 0L) size = total - at
        if (size < 8 || at + size > total) return null
        if (type == "moov") return at until at + size
        at += size
        // past the pictures: the index is what follows them
        if (type == "mdat") return if (at < total) at until total else null
    }
    return null
}
