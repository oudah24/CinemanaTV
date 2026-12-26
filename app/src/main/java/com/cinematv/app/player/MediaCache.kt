@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import com.cinematv.app.attempt

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PriorityTaskManager
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.PriorityDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.cinematv.app.CinemaApp
import com.cinematv.app.data.model.TranscodedFile
import com.cinematv.app.data.model.Video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException

/**
 * Videos kept on the TV while they're watched.
 *
 * The player reads what is already on the TV from there (at once, and it plays on when the internet
 * drops) and fetches only what isn't. Meanwhile a [Filler] downloads what's next whenever the
 * player doesn't need the connection (its buffer is full, or it's paused), and gives way the moment
 * the player loads. The room it may use follows the TV's free storage; the videos watched longest ago
 * make room for new ones.
 */
object MediaCache {
    private val app get() = CinemaApp.instance

    /** The player registers here while it loads; the background download waits for it. */
    val priority = PriorityTaskManager()

    private val dir: File by lazy { File(app.cacheDir, "video") }

    /** The room the videos may take now ([roomFor]), looked at again every minute: storage fills and empties meanwhile. */
    fun room(): Long = evictor.room()

    private val evictor = RoomEvictor(
        free = { runCatching { app.cacheDir.usableSpace }.getOrDefault(0L) },
        now = { android.os.SystemClock.elapsedRealtime() },
    )

    /** The files that make room last, the most needed first: the one playing, then the next episodes'. */
    fun keepLongest(keys: List<String>) { evictor.needed = keys }

    /** [key] is the file playing. (Taken up again: the next episodes' files already on the TV stay needed.) */
    fun playing(key: String) { if (evictor.needed.firstOrNull() != key) keepLongest(listOf(key)) }

    /** Where the file playing is watched ([RoomEvictor.watching]): what's behind it makes room before what's ahead. */
    fun watching(at: Long, read: Long) = evictor.watching(at, read)

    val cache: SimpleCache by lazy {
        dir.mkdirs()
        val db = StandaloneDatabaseProvider(app)
        val c = SimpleCache(dir, evictor, db)
        // a damaged index (the TV lost power while it was written) would leave every video uncached for good: the
        // videos are dropped and it starts empty
        try { c.checkInitialization(); c } catch (e: androidx.media3.datasource.cache.Cache.CacheException) {
            runCatching { c.release() }
            runCatching { SimpleCache.delete(dir, db) }
            evictor.restart()
            dir.mkdirs()
            SimpleCache(dir, evictor, db)
        }
    }

    /** Opens the cache in the background (the first video then doesn't wait for it). */
    fun warm() { app.appScope.launch(Dispatchers.IO) { attempt { cache } } }

    /**
     * What the player reads through: the TV's copy where there is one, else the internet. The player
     * itself writes nothing (that would lock the rest of the file against the background download). [count]: what it
     * reads from the internet (the TV's copy isn't counted).
     */
    fun playerSource(count: NetworkCount): DataSource.Factory = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(app.network.videoHttp).setTransferListener(count))
        .setCacheWriteDataSinkFactory(null)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** One file of a title (its quality): the same key every time, whatever the web address carries. */
    fun key(videoId: String, stream: TranscodedFile): String =
        "v:" + videoId + ":" + (stream.fileName?.takeIf { it.isNotBlank() } ?: stream.resolution?.takeIf { it.isNotBlank() } ?: stream.height.toString())

    /** Only whole files are kept (a live stream's pieces are not). */
    fun canKeep(url: String): Boolean = url.startsWith("http") && !url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

    fun has(key: String): Boolean = runCatching { cache.getCachedBytes(key, 0L, C.LENGTH_UNSET.toLong()) > 0 }.getOrDefault(false)

    /** A copy that doesn't play (damaged, or the file changed on Cinemana) is dropped. */
    fun forget(key: String) { runCatching { cache.removeResource(key) } }

    /** The whole file is on the TV. */
    fun whole(key: String): Boolean = knownLength(key)?.let { n -> runCatching { cache.isCached(key, 0L, n) }.getOrDefault(false) } == true

    /** Roughly how much of the video (ms) after [positionMs] the TV already has without a gap. */
    fun keptAhead(key: String, positionMs: Long, durationMs: Long): Long {
        val total = knownLength(key) ?: return 0L
        val at = byteAt(positionMs, durationMs, total)
        return (keptTo(key, at, durationMs, total) - positionMs).coerceAtLeast(0L)
    }

    /** How many bytes of the file are on the TV without a gap from byte [at]. */
    internal fun cachedFrom(key: String, at: Long, total: Long): Long =
        if (at >= total) 0L else runCatching { cache.getCachedLength(key, at, total - at) }.getOrDefault(0L).coerceAtLeast(0L)

    /** Up to where (ms) the TV has the file without a gap from byte [at]; 0 = it doesn't have it there. */
    internal fun keptTo(key: String, at: Long, durationMs: Long, total: Long): Long =
        keptEndMs(at, cachedFrom(key, at, total), total, durationMs)

    internal fun knownLength(key: String): Long? =
        runCatching { ContentMetadata.getContentLength(cache.getContentMetadata(key)) }.getOrNull()?.takeIf { it > 0 }

    /** Noted with the file's copy: the player and the timeline know its size from the start. */
    internal fun rememberLength(key: String, length: Long) {
        runCatching {
            cache.applyContentMetadataMutations(key, ContentMetadataMutations.setContentLength(ContentMetadataMutations(), length))
        }
    }

    /** The file's size, asked from the server (one byte requested). */
    internal fun remoteLength(url: String): Long? = runCatching {
        app.network.videoHttp.newCall(Request.Builder().url(url).header("Range", "bytes=0-0").build()).execute().use { r ->
            if (!r.isSuccessful) return@use null
            r.header("Content-Range")?.substringAfter('/', "")?.trim()?.toLongOrNull()
                ?: r.body?.contentLength()?.takeIf { r.code == 200 && it > 0 }
        }
    }.getOrNull()

    /** What the background downloads read from the internet. */
    internal val downloads = NetworkCount()

    internal fun downloadSource(): CacheDataSource = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(PriorityDataSource.Factory(OkHttpDataSource.Factory(app.network.videoHttp).setTransferListener(downloads), priority, C.PRIORITY_DOWNLOAD))
        .createDataSourceForDownloading()

    /** What's read of a file's index ahead ([IndexReader]). */
    internal val indexReads = NetworkCount()

    /** Reads through the cache, keeping what it reads, beside the player (it doesn't give way: a few MB at most). */
    internal fun indexSource(): CacheDataSource = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(app.network.videoHttp).setTransferListener(indexReads))
        .createDataSource()

    /**
     * Where the index of the file at [url] is, from its first bytes (kept on the TV as they're read, through [source]);
     * null when it can't be told. Blocks: off the main thread.
     */
    internal fun indexOf(url: String, key: String, total: Long, source: CacheDataSource = indexSource()): LongRange? {
        val head = ByteArray(minOf(total, 4_096L).toInt())
        var got = 0
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse(url)).setKey(key).setPosition(0L).setLength(head.size.toLong()).build())
            while (got < head.size) { val n = source.read(head, got, head.size - got); if (n < 0) break; got += n }
        } finally { runCatching { source.close() } }
        return indexRange(head.copyOf(got), total)
    }

    internal fun lowOnSpace(): Boolean = runCatching { app.cacheDir.usableSpace < (150L shl 20) }.getOrDefault(true)
}

/** What one kind of reading (the player's, the downloads') brings in from the internet; on its loading threads. */
class NetworkCount : TransferListener {
    private val total = java.util.concurrent.atomic.AtomicLong()
    val bytes: Long get() = total.get()
    /** Reading from the internet now, or asking for it (the TV's copy is being read otherwise). */
    @Volatile var active = false
        private set
    /** The file's byte it has read to from the internet; -1: none since [forgetPlace]. */
    @Volatile var at = -1L
        private set

    /** Another file, or another place in it: where the reading was says nothing any more. */
    fun forgetPlace() { at = -1L }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) { active = true }
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) { active = true; at = dataSpec.position }
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        total.addAndGet(bytesTransferred.toLong())
        val a = at
        if (a >= 0) at = a + bytesTransferred
    }
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) { active = false }
}

/** A file to keep on the TV: its web address, and its key in the video cache ([MediaCache.key]). */
class FileToKeep(val url: String, val key: String)

/** How many episodes after the one playing are got ready on the TV (#121). */
internal const val EPISODES_AHEAD = 3

/** The episodes after [currentId] among the show's [episodes] (in order), the next one first: at most [count]. */
internal fun episodesAfter(episodes: List<Video>, currentId: String, count: Int = EPISODES_AHEAD): List<String> {
    val at = episodes.indexOfFirst { it.id == currentId }
    return if (at < 0) emptyList() else episodes.drop(at + 1).take(count).map { it.id }
}

/**
 * The room (bytes) the next episodes may take: 90 % of the videos' room, less the file playing. As long as they
 * fit in it, what makes way for them is only older videos, never the rest of the file being watched.
 */
internal fun roomForNext(maxBytes: Long, playing: Long): Long = maxBytes * 9 / 10 - playing

/**
 * Downloads to the TV while a video is watched, in the background, in the order [fillPlan] gives: the next stretch of
 * the file playing, the next episode's beginning, then the rest. The file playing goes on from where the player's own
 * loading has got (what the player holds isn't downloaded a second time). It runs only while the player isn't loading,
 * and stops when another video starts, a jump begins or the player closes.
 *
 * [fileFor] finds the file an episode will play when its turn comes (picked as the player will pick it);
 * fresh = asked from Cinemana again (its address stopped working: they don't last forever). null: none.
 */
class Filler(
    private val scope: CoroutineScope,
    private val fileFor: suspend (id: String, fresh: Boolean) -> FileToKeep? = { _, _ -> null },
) {
    private var run: Run? = null

    /**
     * Fills [key] (the file at [url], [durationMs] long) from [fraction] of the way in (0..1), or from the byte the
     * player has loaded to ([loadedTo], asked when the download's turn comes; -1: not known), with the episodes after it
     * ([next], the next one first), whole ones only when they'll play by themselves ([autoplay]). Already under way: goes on.
     */
    fun start(url: String, key: String, durationMs: Long, fraction: Double, loadedTo: () -> Long, next: List<String>, autoplay: Boolean) {
        val cur = run
        if (cur != null && cur.key == key && cur.active && fraction <= cur.reached + 0.01) return
        stop()
        if (!MediaCache.canKeep(url) || durationMs <= 0) return
        run = Run(url, key, durationMs, fraction.coerceIn(0.0, 1.0), loadedTo, next, autoplay).also { r ->
            r.job = scope.launch { attempt { withContext(Dispatchers.IO) { r.run(fileFor) } } }
        }
    }

    fun stop() {
        run?.cancel()
        run = null
    }

    /**
     * It ended a while ago with more to get: its share of the room was full (it has played on since: there's room ahead
     * again), or the connection or the storage failed it. Worth starting again.
     */
    fun endedEarly(): Boolean = run?.endedEarly(android.os.SystemClock.elapsedRealtime()) == true

    /** How a download ended. */
    private enum class Ended { DONE, STOPPED, FULL, GONE, FAILED }

    private class Run(
        val url: String, val key: String, val durationMs: Long, val from: Double,
        val loadedTo: () -> Long, val next: List<String>, val autoplay: Boolean,
    ) {
        var job: Job? = null
        @Volatile var stopped = false
        @Volatile private var full = false
        @Volatile private var writer: CacheWriter? = null
        /** How far into the file the download has got (0..1). */
        @Volatile var reached = from
        val active get() = !stopped && job?.isActive == true
        /** Everything that fits is on the TV; and when the download ended, done or not. */
        @Volatile private var finished = false
        @Volatile private var endedAt = 0L

        fun endedEarly(now: Long) = !stopped && !finished && endedAt > 0 && now - endedAt >= GO_ON_AFTER_MS

        suspend fun run(fileFor: suspend (String, Boolean) -> FileToKeep?) {
            try { finished = fill(fileFor) } finally { endedAt = android.os.SystemClock.elapsedRealtime() }
        }

        fun cancel() { stopped = true; writer?.cancel(); job?.cancel() }

        /** True when all of [fillPlan] that fits is on the TV. */
        private suspend fun fill(fileFor: suspend (String, Boolean) -> FileToKeep?): Boolean {
            val own = runInterruptible { if (MediaCache.lowOnSpace()) null else length(url, key) } ?: return false
            val watched = byteAt((durationMs * from).toLong(), durationMs, own)
            MediaCache.playing(key)
            MediaCache.watching(watched, loadedTo())
            val files = HashMap<Int, FileToKeep>()
            val taken = HashMap<Int, Long>()
            var start = -1L
            for (p in fillPlan(next.size, autoplay)) {
                if (stopped) return false
                if (p.episode == 0) {
                    if (p.part != Part.INDEX && start < 0) {
                        // asked now, when the player rests: it has loaded further since this began
                        start = fillFrom(loadedTo(), watched, own) { MediaCache.cachedFrom(key, it, own) }
                    }
                    // Ahead of where it's watched, a video takes at most most of the room: old videos make way for it,
                    // then what has been watched of it.
                    val here = (start - watched).coerceAtLeast(0L)
                    val budget = MediaCache.room() * 4 / 5 - here
                    if (p.part != Part.INDEX && budget <= 0) return false
                    val ended = runInterruptible {
                        when (p.part) {
                            Part.INDEX -> index(url, key, own)
                            Part.AHEAD -> write(url, key, start, (partBytes(p.part, own, durationMs) - here).coerceAtMost(own - start), own, budget, track = true)
                            else -> write(url, key, start, own - start, own, budget, track = true)
                        }
                    }
                    if (ended != Ended.DONE) return false
                    continue
                }
                val id = next[p.episode - 1]
                val room = roomForNext(MediaCache.room(), own) - taken.filterKeys { it != p.episode }.values.sum()
                if (MediaCache.lowOnSpace()) return false
                if (room < INDEX_BYTES) return true                  // (counted with all of this one: later is no better)
                var file = files[p.episode] ?: fileFor(id, false) ?: continue
                var ended = runInterruptible { keep(file, p.part, room) }
                if (ended == Ended.GONE && !stopped) {
                    file = fileFor(id, true) ?: continue
                    ended = runInterruptible { keep(file, p.part, room) }
                }
                // no room, no connection, or stopped: none further
                if (ended != Ended.DONE) return false
                files[p.episode] = file
                MediaCache.keepLongest(listOf(key) + files.toSortedMap().values.map { it.key })
                val total = MediaCache.knownLength(file.key) ?: return false
                taken[p.episode] = if (p.part == Part.WHOLE) total else partBytes(p.part, total, durationMs)
            }
            return true
        }

        private fun length(url: String, key: String): Long? =
            MediaCache.knownLength(key) ?: MediaCache.remoteLength(url)?.also { MediaCache.rememberLength(key, it) }

        /** The next episode's file [f]: its beginning (with its index), or all of it, at most [room] bytes. */
        private fun keep(f: FileToKeep, part: Part, room: Long): Ended {
            if (MediaCache.lowOnSpace()) return Ended.FAILED
            val total = length(f.url, f.key) ?: return Ended.GONE
            val ended = index(f.url, f.key, total)
            if (ended != Ended.DONE) return ended
            return write(f.url, f.key, 0L, minOf(partBytes(part, total, durationMs), room), total, Long.MAX_VALUE, track = false)
        }

        /** The file's index, wherever it is in it (read again on any reload). */
        private fun index(url: String, key: String, total: Long): Ended {
            val head = write(url, key, 0L, minOf(INDEX_BYTES, total), total, Long.MAX_VALUE, track = false)
            if (head != Ended.DONE) return head
            // (its first bytes are on the TV now: nothing is asked for)
            val at = runCatching { MediaCache.indexOf(url, key, total) }.getOrNull() ?: return Ended.DONE
            if (at.last < INDEX_BYTES || at.last - at.first >= INDEX_MAX) return Ended.DONE
            return write(url, key, at.first, at.last - at.first + 1, total, Long.MAX_VALUE, track = false)
        }

        /** (Each download registers for its own time only: registered while it waits or asks, it holds nothing up.) */
        private fun write(url: String, key: String, position: Long, length: Long, total: Long, budget: Long, track: Boolean): Ended {
            MediaCache.priority.add(C.PRIORITY_DOWNLOAD)
            try { return write(Uri.parse(url), key, position, length, total, budget, track) } finally { MediaCache.priority.remove(C.PRIORITY_DOWNLOAD) }
        }

        private fun write(uri: Uri, key: String, position: Long, length: Long, total: Long, budget: Long, track: Boolean): Ended {
            if (stopped) return Ended.STOPPED
            if (full) return Ended.FULL
            if (length <= 0) return Ended.DONE
            var lookAt = 0L
            val spec = DataSpec.Builder().setUri(uri).setKey(key).setPosition(position).setLength(length)
                .setFlags(DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION).build()
            val w = CacheWriter(MediaCache.downloadSource(), spec, null) { _, cached, _ ->
                if (track) reached = ((position + cached).toDouble() / total).coerceIn(0.0, 1.0)
                // (the TV's storage is looked at as it goes: something else may be filling it)
                // Nor does it go on when what it has just written is what makes room: that would download for nothing.
                val lost = cached >= maxOf(lookAt, LOOK_EVERY) && MediaCache.cachedFrom(key, position + cached - LOOK_EVERY, total) == 0L
                if (cached > budget || lost || (cached >= lookAt && MediaCache.lowOnSpace())) { full = true; writer?.cancel() }
                if (cached >= lookAt) lookAt = cached + LOOK_EVERY
            }
            writer = w
            var failures = 0
            while (!stopped && !full) {
                try {
                    MediaCache.priority.proceed(C.PRIORITY_DOWNLOAD)    // waits while the player is loading
                    w.cache()
                    return Ended.DONE
                } catch (e: PriorityTaskManager.PriorityTooLowException) {
                    // the player needs the connection now: wait until it's done, then carry on
                } catch (e: IOException) {
                    if (stopped || full || (e is InterruptedIOException && e !is java.net.SocketTimeoutException)) break
                    // the file isn't there (any more), or its address stopped working
                    if (e is HttpDataSource.InvalidResponseCodeException && e.responseCode in 400..499) return Ended.GONE
                    // the TV can't store it: no point trying again
                    if (e is androidx.media3.datasource.cache.Cache.CacheException) return Ended.FAILED
                    // the connection dropped, or the server didn't answer: again in a while (not forever)
                    if (++failures > 20 || MediaCache.lowOnSpace()) return Ended.FAILED
                    Thread.sleep(minOf(60_000L, 3_000L * failures))
                }
            }
            return if (full) Ended.FULL else Ended.STOPPED
        }
    }

    private companion object {
        const val LOOK_EVERY = 16L shl 20
        const val GO_ON_AFTER_MS = 60_000L
    }
}
