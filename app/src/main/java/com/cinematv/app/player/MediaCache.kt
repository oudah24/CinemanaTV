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
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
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
 * drops) and fetches only what isn't. Meanwhile a [Filler] downloads the rest of the file whenever the
 * player doesn't need the connection (its buffer is full, or it's paused), and gives way the moment
 * the player loads. The room it may use follows the TV's free storage; the videos watched longest ago
 * make room for new ones.
 */
object MediaCache {
    private val app get() = CinemaApp.instance

    /** The player registers here while it loads; the background download waits for it. */
    val priority = PriorityTaskManager()

    private val dir: File by lazy { File(app.cacheDir, "video") }

    /** Half of the TV's free storage (counting what the videos already use), 200 MB to 6 GB. */
    val maxBytes: Long by lazy {
        val used = runCatching { dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
        val free = runCatching { app.cacheDir.usableSpace }.getOrDefault(0L)
        ((free + used) / 2).coerceIn(200L shl 20, 6L shl 30)
    }

    val cache: SimpleCache by lazy {
        dir.mkdirs()
        SimpleCache(dir, LeastRecentlyUsedCacheEvictor(maxBytes), StandaloneDatabaseProvider(app))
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

    /**
     * Roughly how much of the video (ms) after [positionMs] the TV already has without a gap: the
     * timeline's "loaded" part grows with it while the rest downloads (paused too).
     */
    fun keptAhead(key: String, positionMs: Long, durationMs: Long): Long {
        if (durationMs <= 0) return 0L
        val total = knownLength(key) ?: return 0L
        val at = (total * (positionMs.toDouble() / durationMs)).toLong().coerceIn(0L, total)
        val len = runCatching { cache.getCachedLength(key, at, total - at) }.getOrDefault(0L)
        return if (len > 0) (len.toDouble() / total * durationMs).toLong() else 0L
    }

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

    internal fun lowOnSpace(): Boolean = runCatching { app.cacheDir.usableSpace < (150L shl 20) }.getOrDefault(true)
}

/** What one kind of reading (the player's, the downloads') brings in from the internet; on its loading threads. */
class NetworkCount : TransferListener {
    private val total = java.util.concurrent.atomic.AtomicLong()
    val bytes: Long get() = total.get()
    /** Reading from the internet now, or asking for it (the TV's copy is being read otherwise). */
    @Volatile var active = false
        private set

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) { active = true }
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) { active = true }
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        total.addAndGet(bytesTransferred.toLong())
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
 * Downloads the rest of the video being watched to the TV, in the background: its first part (the
 * player reads it again on any reload), then from a little before where it's being watched to the end,
 * as far as the room for videos allows. Once it's all there, the next episodes (#121): the next one, then
 * the ones after it ([EPISODES_AHEAD] in all), each from its start, as far as the room left allows: the
 * next episode then starts from the TV's copy and plays on through internet drops. It runs only while the
 * player isn't loading, and stops when another video starts or the player closes.
 *
 * [fileFor] finds the file an episode will play when its turn comes (picked as the player will pick it);
 * fresh = asked from Cinemana again (its address stopped working: they don't last forever). null: none.
 */
class Filler(
    private val scope: CoroutineScope,
    private val fileFor: suspend (id: String, fresh: Boolean) -> FileToKeep? = { _, _ -> null },
) {
    private var run: Run? = null

    /** The episodes after the one playing, the next one first: got ready once its own file is on the TV. */
    var next: List<String> = emptyList()

    /** Fills [key] (the file at [url]) from [fraction] of the way in (0..1). Already filling it: goes on. */
    fun start(url: String, key: String, fraction: Double) {
        val cur = run
        if (cur != null && cur.key == key && cur.active && fraction <= cur.reached + 0.01) return
        stop()
        if (!MediaCache.canKeep(url)) return
        val after = next
        run = Run(url, key, fraction.coerceIn(0.0, 1.0)).also { r ->
            r.job = scope.launch {
                attempt {
                    if (runInterruptible(Dispatchers.IO) { r.fill() }) withContext(Dispatchers.IO) { r.fillNext(after, fileFor) }
                }
            }
        }
    }

    /** After a jump: further than the download has got → it carries on from there instead. */
    fun moveTo(fraction: Double) {
        val cur = run ?: return
        if (cur.active && fraction > cur.reached + 0.01) start(cur.url, cur.key, fraction)
    }

    fun stop() {
        run?.cancel()
        run = null
    }

    /** How a download ended. */
    private enum class Ended { DONE, STOPPED, FULL, GONE, FAILED }

    private class Run(val url: String, val key: String, val from: Double) {
        var job: Job? = null
        @Volatile var stopped = false
        @Volatile private var full = false
        @Volatile private var writer: CacheWriter? = null
        /** How far into the file the download has got (0..1). */
        @Volatile var reached = from
        val active get() = !stopped && job?.isActive == true

        fun cancel() { stopped = true; writer?.cancel(); job?.cancel() }

        /** This file; true once it's on the TV to its end (from where it's being watched). */
        fun fill(): Boolean {
            if (MediaCache.lowOnSpace()) return false
            val total = MediaCache.knownLength(key) ?: MediaCache.remoteLength(url)?.also { MediaCache.rememberLength(key, it) } ?: return false
            val uri = Uri.parse(url)
            // a video takes at most most of the room: the oldest ones are what make way for it
            val budget = (MediaCache.maxBytes * 4 / 5).coerceAtLeast(1L)
            MediaCache.priority.add(C.PRIORITY_DOWNLOAD)
            try {
                write(uri, key, 0L, minOf(HEAD_BYTES, total), total, Long.MAX_VALUE, track = false)
                val start = (total * from * 0.97).toLong().coerceIn(0L, total)
                return write(uri, key, start, C.LENGTH_UNSET.toLong(), total, budget, track = true) == Ended.DONE
            } finally {
                MediaCache.priority.remove(C.PRIORITY_DOWNLOAD)
            }
        }

        /**
         * The next episodes ([ids], the next one first), each from its start, in the room left after this file
         * ([roomForNext]); one that doesn't fit whole is kept from its start as far as the room goes. A file
         * whose address stopped working is asked for again, once.
         */
        suspend fun fillNext(ids: List<String>, fileFor: suspend (String, Boolean) -> FileToKeep?) {
            val own = MediaCache.knownLength(key) ?: return
            var room = roomForNext(MediaCache.maxBytes, own)
            for (id in ids.take(EPISODES_AHEAD)) {
                if (stopped || room < HEAD_BYTES || MediaCache.lowOnSpace()) return
                var file = fileFor(id, false) ?: continue
                var ended = runInterruptible(Dispatchers.IO) { keep(file, room) }
                if (ended == Ended.GONE && !stopped) {
                    file = fileFor(id, true) ?: continue
                    ended = runInterruptible(Dispatchers.IO) { keep(file, room) }
                }
                // no room, no connection, or stopped: none further
                if (ended != Ended.DONE) return
                room -= MediaCache.knownLength(file.key) ?: return
            }
        }

        /** [f] from its start, at most [room] bytes of it. */
        private fun keep(f: FileToKeep, room: Long): Ended {
            if (MediaCache.lowOnSpace()) return Ended.FAILED
            val total = MediaCache.knownLength(f.key) ?: MediaCache.remoteLength(f.url)?.also { MediaCache.rememberLength(f.key, it) }
                ?: return Ended.GONE
            MediaCache.priority.add(C.PRIORITY_DOWNLOAD)
            try {
                return write(Uri.parse(f.url), f.key, 0L, minOf(total, room), total, Long.MAX_VALUE, track = false)
            } finally {
                MediaCache.priority.remove(C.PRIORITY_DOWNLOAD)
            }
        }

        private fun write(uri: Uri, key: String, position: Long, length: Long, total: Long, budget: Long, track: Boolean): Ended {
            if (stopped) return Ended.STOPPED
            if (full) return Ended.FULL
            val spec = DataSpec.Builder().setUri(uri).setKey(key).setPosition(position).setLength(length)
                .setFlags(DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION).build()
            val w = CacheWriter(MediaCache.downloadSource(), spec, null) { _, cached, _ ->
                if (track) reached = ((position + cached).toDouble() / total).coerceIn(0.0, 1.0)
                if (cached > budget) { full = true; writer?.cancel() }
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
        /** The start of the file (where its index usually is). */
        const val HEAD_BYTES = 4L shl 20
    }
}
