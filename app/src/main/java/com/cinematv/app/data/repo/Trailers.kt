package com.cinematv.app.data.repo

import com.cinematv.app.attempt

import com.cinematv.app.data.model.Video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a title's trailer can be played from: Cinemana's own copy (a video file on Cinemana's servers,
 * played like the titles themselves), and YouTube videos, the best first (when one can't be played,
 * the next one is).
 */
data class Trailer(val file: String? = null, val youtube: List<String> = emptyList())

/**
 * Finds a title's trailer: the one Cinemana gives (its "trailer" field), then the trailers and teasers
 * TMDB lists on YouTube: trailers before teasers, official ones first, in the app's language when there
 * is one (Arabic for an Arabic title or with the app in Arabic, else English), the newest first.
 * What TMDB said is kept on the TV (two weeks; "none" for two days), so the button is there at once
 * the next time the page opens.
 */
class Trailers(private val backdrops: Backdrops, cacheDir: File?) {
    private val file = cacheDir?.resolve("trailers.json")
    /** title -> (when TMDB was asked, its YouTube videos best first; empty = none) */
    private val known = ConcurrentHashMap<String, Pair<Long, List<String>>>()
    private val readLock = Mutex()
    @Volatile private var read = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    /** Known now (no waiting); null = none, or not looked up yet. */
    fun cached(video: Video): Trailer? = combine(video, known[keyOf(video)]?.second.orEmpty())

    /** The title's trailer; null = none found. [video]: the movie, or the show (not one of its episodes). */
    suspend fun forTitle(video: Video, isShow: Boolean): Trailer? {
        loadSaved()
        val k = keyOf(video)
        val saved = known[k]
        val fresh = saved != null &&
            System.currentTimeMillis() - saved.first < (if (saved.second.isEmpty()) NONE_KEPT else KEPT)
        // TMDB not reachable (or no key in this build): what it said last time, if anything
        val ids = if (fresh) saved.second else lookUp(video, isShow, k) ?: saved?.second.orEmpty()
        return combine(video, ids)
    }

    private suspend fun lookUp(video: Video, isShow: Boolean, k: String): List<String>? {
        val found = backdrops.extras.trailerVideos(video, isShow) ?: return null
        val ids = best(found, arabicFirst(video))
        known[k] = System.currentTimeMillis() to ids
        saveSoon()
        return ids
    }

    private fun arabicFirst(video: Video) = com.cinematv.app.ui.Strings.arabic || backdrops.languages.isArabicVersion(video)

    /** The language matters for the order, so a title is kept once per language it's shown in. */
    private fun keyOf(video: Video) = video.showId + (if (arabicFirst(video)) "|ar" else "")

    private fun combine(video: Video, ids: List<String>): Trailer? {
        val (own, ownYoutube) = cinemanaTrailer(video.trailer)
        val youtube = (listOfNotNull(ownYoutube) + ids).distinct()
        return if (own == null && youtube.isEmpty()) null else Trailer(own, youtube)
    }

    private fun best(videos: List<TmdbVideo>, arabic: Boolean): List<String> {
        val langs = if (arabic) listOf("ar", "en") else listOf("en")
        fun lang(v: TmdbVideo) = langs.indexOf(v.language).let { if (it < 0) langs.size else it }
        return videos.sortedWith(
            compareBy<TmdbVideo>({ !it.trailer }, { !it.official }, { lang(it) })
                .thenByDescending { it.published }          // ISO dates: newest first as text too
                .thenByDescending { it.size }
        ).map { it.key }.distinct().take(MAX)
    }

    // ------------------------------------------------------------ kept on the TV

    private suspend fun loadSaved() {
        if (read) return
        readLock.withLock {
            if (read) return
            withContext(Dispatchers.IO + NonCancellable) {
                attempt {
                    val j = JSONObject(file?.takeIf { it.exists() }?.readText() ?: return@attempt)
                    j.keys().forEach { k ->
                        val o = j.optJSONObject(k) ?: return@forEach
                        val a = o.optJSONArray("ids") ?: JSONArray()
                        val ids = (0 until a.length()).map { a.optString(it) }.filter { YOUTUBE_ID.matches(it) }
                        known.putIfAbsent(k, o.optLong("at") to ids)
                    }
                }
            }
            read = true
        }
    }

    @Synchronized private fun saveSoon() {
        if (saveJob?.isActive == true) return
        saveJob = scope.launch {
            delay(3_000)
            attempt {
                val m = JSONObject()
                known.entries.sortedByDescending { it.value.first }.take(1500).forEach { (k, v) ->
                    m.put(k, JSONObject().put("at", v.first).put("ids", JSONArray(v.second)))
                }
                file?.writeText(m.toString())
            }
        }
    }

    companion object {
        private const val KEPT = 14L * 24 * 3600_000
        private const val NONE_KEPT = 2L * 24 * 3600_000
        /** YouTube videos to try, at most (one that can't be played gives way to the next). */
        private const val MAX = 6
        private val YOUTUBE_ID = Regex("""[A-Za-z0-9_-]{11}""")
        private val YOUTUBE_LINK = Regex(
            """(?:youtube(?:-nocookie)?\.com/(?:watch\?(?:[^#\s]*&)?v=|embed/|shorts/|live/|v/)|youtu\.be/)([A-Za-z0-9_-]{11})""",
            RegexOption.IGNORE_CASE,
        )
        private val VIDEO_FILE = Regex("""^https?://\S+\.(?:mp4|m4v|m3u8|webm|mkv|mov)(?:[?#]\S*)?$""", RegexOption.IGNORE_CASE)

        /**
         * Cinemana's "trailer" field: (a video file's address, a YouTube video id); both null when it has
         * none. It may hold a YouTube link, a bare YouTube id or a video file's address.
         */
        fun cinemanaTrailer(raw: String?): Pair<String?, String?> {
            val s = raw?.trim()?.replace(" ", "%20").orEmpty().let { if (it.startsWith("//")) "https:$it" else it }
            if (s.length < 11) return null to null
            YOUTUBE_LINK.find(s)?.let { return null to it.groupValues[1] }
            if (VIDEO_FILE.matches(s)) return s to null
            // a bare id (letters, digits, - and _), never a word saying there's none ("Unavailable")
            if (YOUTUBE_ID.matches(s) && (s.any { it.isDigit() || it == '-' || it == '_' } || s.count { it.isUpperCase() } >= 2)) return null to s
            return null to null
        }
    }
}
