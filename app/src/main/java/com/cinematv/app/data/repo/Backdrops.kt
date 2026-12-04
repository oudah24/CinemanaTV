package com.cinematv.app.data.repo

import com.cinematv.app.BuildConfig
import com.cinematv.app.data.model.Video
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Sharp background pictures for a title, from two places:
 *  - TMDB (movies and shows, found by the IMDb id Cinemana keeps; needs the key from the GitHub
 *    secret TMDB_API_KEY, otherwise it's simply skipped);
 *  - TVmaze (shows; see [EpisodeTitles]).
 * Only real background pictures, at their original size, the sharpest kept (up to 10); however few
 * there are, nothing else is added. Kept on the TV for two weeks (an old copy shows at once and is
 * refreshed quietly). An empty list means "none found": the title keeps Cinemana's own picture.
 */
class Backdrops(
    private val http: OkHttpClient,
    cacheDir: File?,
    private val tvmaze: EpisodeTitles,
) {
    // "backdrops2": pictures are now picked by size, at full size; older copies are dropped
    private val dir = cacheDir?.resolve("backdrops2")?.apply { mkdirs() }
    private val memory = ConcurrentHashMap<String, List<String>>()
    private val inflight = ConcurrentHashMap<String, Deferred<List<String>?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(4)
    private val key = BuildConfig.TMDB_API_KEY.trim()

    /** Known now (no waiting); null = not known yet. */
    fun cached(id: String): List<String>? = memory[id]

    /** Saved on the TV from an earlier visit (quick disk read); null = never looked up. */
    suspend fun saved(id: String): List<String>? = memory[id] ?: withContext(Dispatchers.IO) {
        read(file(id))?.first?.also { memory[id] = it }
    }

    /** The title's pictures (looked up once, then kept). */
    suspend fun forTitle(video: Video, isShow: Boolean): List<String> {
        memory[video.id]?.let { return it }
        val job = inflight.getOrPut(video.id) { scope.async(start = CoroutineStart.LAZY) { load(video, isShow) } }
        job.start()
        return try { job.await().orEmpty() } finally { inflight.remove(video.id, job) }
    }

    private fun file(id: String) = dir?.resolve("$id.json")

    private suspend fun load(video: Video, isShow: Boolean): List<String>? {
        val f = file(video.id)
        read(f)?.let { (list, old) ->
            memory[video.id] = list
            if (old) scope.launch { fetchAndSave(video, isShow, f) }
            return list
        }
        return fetchAndSave(video, isShow, f)
    }

    private suspend fun fetchAndSave(video: Video, isShow: Boolean, f: File?): List<String>? {
        val fromTvmaze: List<Pic>? = if (isShow) runCatching { tvmaze.backdrops(video) }.getOrNull() else emptyList()
        // null: no key in this build, or TMDB not reachable
        val fromTmdb: List<Pic>? = if (key.isBlank()) null else gate.withPermit { runCatching { tmdb(video, isShow) }.getOrNull() }
        // nothing could be asked: nothing is remembered, it's asked again next time
        if (fromTmdb == null && fromTvmaze.isNullOrEmpty()) return null
        // the sharpest pictures of both; however few there are, nothing else is added
        val list = (fromTvmaze.orEmpty() + fromTmdb.orEmpty())
            .sortedByDescending { it.width }
            .distinctBy { it.url }
            .take(10)
            .map { it.url }
        memory[video.id] = list
        // one of the two couldn't be asked: kept, but asked again the next time it's shown
        val partial = fromTmdb == null || fromTvmaze == null
        runCatching {
            f?.writeText(JSONObject().put("at", System.currentTimeMillis()).put("urls", JSONArray(list)).put("partial", partial).toString())
        }
        return list
    }

    /** (pictures, is the copy old?) or null when there's no copy. */
    private fun read(f: File?): Pair<List<String>, Boolean>? = runCatching {
        if (f == null || !f.exists()) return null
        val j = JSONObject(f.readText())
        val a = j.optJSONArray("urls") ?: JSONArray()
        val list = (0 until a.length()).mapNotNull { a.optString(it).takeIf { u -> u.startsWith("http") } }
        val age = System.currentTimeMillis() - j.optLong("at")
        list to (j.optBoolean("partial") || age > (if (list.isNotEmpty()) 14 else 2) * 24 * 3600_000L)
    }.getOrNull()

    // ------------------------------------------------------------ which picture comes first

    /** Title id -> the picture it started with last time (so the next visit starts with another). */
    private val firstShown = ConcurrentHashMap<String, String>()
    private val firstFile = dir?.resolve("_first.json")
    @Volatile private var firstDirty = false

    /**
     * The order to show a title's pictures in this time: shuffled anew, and never starting with the
     * picture it started with last time. [ready] = is that picture already on the TV (those are
     * preferred for the first one, so it appears at once).
     */
    fun startOrder(id: String, list: List<String>, ready: (String) -> Boolean): List<String> {
        if (list.size < 2) return list
        val last = firstShown[id]
        val others = list.filter { it != last }
        val first = others.filter(ready).ifEmpty { others }.random()
        firstShown[id] = first
        firstDirty = true
        saveSoon()
        return listOf(first) + (list - first).shuffled()
    }

    // ------------------------------------------------------------ posters (TMDB)

    /** Title id -> sharp poster address ("" = none found). All kept in one small file on the TV. */
    private val posters = ConcurrentHashMap<String, String>()
    private val posterFile = cacheDir?.resolve("posters2.json")
    @Volatile private var savedLoaded = false
    @Volatile private var postersDirty = false

    init {
        // copies kept by earlier versions (smaller pictures)
        scope.launch { runCatching { cacheDir?.resolve("backdrops")?.deleteRecursively(); cacheDir?.resolve("posters.json")?.delete() } }
    }

    /** Known now (no waiting): the address, "" for none, null when not looked up yet. */
    fun cachedPoster(id: String): String? = posters[id]

    /** Reads what was saved (once, at start) so cards and backgrounds can use it straight away. */
    suspend fun loadPosters() {
        if (savedLoaded) return
        savedLoaded = true
        withContext(Dispatchers.IO) { readPosters(); readFirst() }
    }

    private fun readPosters() {
        runCatching {
            val j = JSONObject(posterFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            if (System.currentTimeMillis() - j.optLong("at") > 30L * 24 * 3600_000L) return@runCatching   // a month: look again
            val m = j.optJSONObject("p") ?: return@runCatching
            m.keys().forEach { k -> posters.putIfAbsent(k, m.optString(k)) }
        }
    }

    private fun readFirst() {
        runCatching {
            val m = JSONObject(firstFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            m.keys().forEach { k -> firstShown.putIfAbsent(k, m.optString(k)) }
        }
    }

    /** The title's sharp poster (TMDB), looked up once; null = none / not reachable. */
    suspend fun poster(video: Video): String? {
        posters[video.id]?.let { return it.ifEmpty { null } }
        if (key.isBlank() || video.isEpisode) return null
        loadPosters()
        posters[video.id]?.let { return it.ifEmpty { null } }
        val found = gate.withPermit {
            withContext(Dispatchers.IO) { runCatching { tmdbPoster(video) }.getOrElse { return@withContext null } }
        } ?: return null                                   // not reachable: ask again another time
        posters[video.id] = found
        postersDirty = true
        saveSoon()
        return found.ifEmpty { null }
    }

    private var saveJob: kotlinx.coroutines.Job? = null
    @Synchronized private fun saveSoon() {
        if (saveJob?.isActive == true) return
        saveJob = scope.launch {
            kotlinx.coroutines.delay(5_000)
            if (postersDirty) {
                postersDirty = false
                runCatching {
                    val m = JSONObject(); posters.entries.toList().takeLast(3000).forEach { (k, v) -> m.put(k, v) }
                    posterFile?.writeText(JSONObject().put("at", System.currentTimeMillis()).put("p", m).toString())
                }
            }
            if (firstDirty) {
                firstDirty = false
                runCatching {
                    val m = JSONObject(); firstShown.entries.toList().takeLast(2000).forEach { (k, v) -> m.put(k, v) }
                    firstFile?.writeText(m.toString())
                }
            }
        }
    }

    // ------------------------------------------------------------ is TMDB working? (Settings)

    /** "ok", "nokey" (none in this build), "badkey" (not accepted), "images" (pictures blocked) or "net:<reason>". */
    suspend fun check(): String = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext "nokey"
        val body = try {
            get("https://api.themoviedb.org/3/movie/550")
        } catch (e: Exception) {
            val m = e.message.orEmpty()
            return@withContext if ("HTTP 401" in m || "HTTP 403" in m) "badkey"
                else "net:" + (e.message ?: e.javaClass.simpleName).take(90)
        }
        val path = body?.let { runCatching { JSONObject(it).optString("poster_path") }.getOrNull() }
            ?.takeIf { it.startsWith("/") } ?: return@withContext "ok"
        val pictures = runCatching {
            http.newCall(Request.Builder().url("https://image.tmdb.org/t/p/w92$path").build()).execute().use { it.isSuccessful }
        }.getOrDefault(false)
        if (pictures) "ok" else "images"
    }

    /** "" when TMDB has no poster for it. */
    private fun tmdbPoster(video: Video): String {
        val found = findOnTmdbWithPoster(video, video.isSeries)
            // found by name only: a card may not say whether it's a show, so the other kind is tried too
            ?: video.takeIf { Regex("""tt\d{5,10}""").find(it.imdbUrlRef.orEmpty()) == null }?.let { findOnTmdbWithPoster(it, !it.isSeries) }
            ?: return ""
        return found.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w780$it" }.orEmpty()
    }

    /** Like [findOnTmdb], but answers the poster path found in the same request. */
    private fun findOnTmdbWithPoster(video: Video, isShow: Boolean): String? {
        val imdb = Regex("""tt\d{5,10}""").find(video.imdbUrlRef.orEmpty())?.value
        if (imdb != null) {
            val j = JSONObject(get("https://api.themoviedb.org/3/find/$imdb?external_source=imdb_id") ?: return null)
            val tv = j.optJSONArray("tv_results")?.optJSONObject(0)
            val movie = j.optJSONArray("movie_results")?.optJSONObject(0)
            val pick = if (isShow) tv ?: movie else movie ?: tv
            return pick?.optString("poster_path")?.takeIf { it.startsWith("/") }
        }
        val name = video.enTitle?.takeIf { it.isNotBlank() } ?: return null
        val year = video.year?.take(4)?.toIntOrNull() ?: return null
        val type = if (isShow) "tv" else "movie"
        val yearParam = if (isShow) "first_air_date_year" else "year"
        val body = get("https://api.themoviedb.org/3/search/$type?query=" + java.net.URLEncoder.encode(name, "UTF-8") + "&$yearParam=$year")
            ?: return null
        val first = JSONObject(body).optJSONArray("results")?.optJSONObject(0) ?: return null
        val title = first.optString(if (isShow) "name" else "title").lowercase()
        return if (title == name.lowercase()) first.optString("poster_path").takeIf { it.startsWith("/") } else null
    }

    // ------------------------------------------------------------ TMDB

    /**
     * Background pictures from TMDB at their original size, sharpest first (then best rated); only
     * ones at least 1280 pixels wide, and without writing on them (a title written on the picture looks
     * odd behind our own) unless there are no others. Empty = none; throws when TMDB can't be reached.
     */
    private fun tmdb(video: Video, isShow: Boolean): List<Pic> {
        val kind = findOnTmdb(video, isShow) ?: return emptyList()
        val body = get("https://api.themoviedb.org/3/${kind.first}/${kind.second}/images?include_image_language=null,xx,en,ar")
            ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("backdrops") ?: return emptyList()
        val all = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optInt("width") >= 1280 && it.optString("file_path").startsWith("/") }
        fun clean(o: JSONObject) = o.isNull("iso_639_1") || o.optString("iso_639_1").let { it.isBlank() || it == "xx" || it == "null" }
        return all.filter(::clean).ifEmpty { all }
            .sortedWith(compareByDescending<JSONObject> { it.optInt("width") }.thenByDescending { it.optDouble("vote_average") })
            .take(10)
            .map { Pic("https://image.tmdb.org/t/p/original" + it.optString("file_path"), it.optInt("width")) }
    }

    /** ("movie" | "tv", TMDB id), by IMDb id; else by English title when the year matches too. */
    private fun findOnTmdb(video: Video, isShow: Boolean): Pair<String, Int>? {
        val imdb = Regex("""tt\d{5,10}""").find(video.imdbUrlRef.orEmpty())?.value
        if (imdb != null) {
            val j = JSONObject(get("https://api.themoviedb.org/3/find/$imdb?external_source=imdb_id") ?: return null)
            val tv = j.optJSONArray("tv_results")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }
            val movie = j.optJSONArray("movie_results")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }
            return when {
                isShow && tv != null -> "tv" to tv
                !isShow && movie != null -> "movie" to movie
                tv != null -> "tv" to tv
                movie != null -> "movie" to movie
                else -> null
            }
        }
        val name = video.enTitle?.takeIf { it.isNotBlank() } ?: return null
        val year = video.year?.take(4)?.toIntOrNull() ?: return null
        val type = if (isShow) "tv" else "movie"
        val yearParam = if (isShow) "first_air_date_year" else "year"
        val body = get("https://api.themoviedb.org/3/search/$type?query=" + java.net.URLEncoder.encode(name, "UTF-8") + "&$yearParam=$year")
            ?: return null
        val first = JSONObject(body).optJSONArray("results")?.optJSONObject(0) ?: return null
        val title = (first.optString(if (isShow) "name" else "title")).lowercase()
        return if (title == name.lowercase()) type to first.optInt("id") else null
    }

    /**
     * Body of a successful answer; null for "not found". Throws when TMDB can't be reached.
     * Works with either kind of TMDB key: the short "API Key" or the long "Read Access Token".
     */
    private fun get(url: String): String? {
        val token = key.startsWith("eyJ")
        val full = if (token) url else url + (if ('?' in url) "&" else "?") + "api_key=" + key
        val req = Request.Builder().url(full).header("Accept", "application/json")
            .apply { if (token) header("Authorization", "Bearer $key") }
            .build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body?.string()
        }
    }
}
