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
 * Kept on the TV for two weeks (an old copy shows at once and is refreshed quietly). An empty list
 * means "none found": the title keeps Cinemana's own picture.
 */
class Backdrops(
    private val http: OkHttpClient,
    cacheDir: File?,
    private val tvmaze: EpisodeTitles,
) {
    private val dir = cacheDir?.resolve("backdrops")?.apply { mkdirs() }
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
        val fromTvmaze = if (isShow) runCatching { tvmaze.backdrops(video) }.getOrDefault(emptyList()) else emptyList()
        val fromTmdb = gate.withPermit { runCatching { tmdb(video, isShow) }.getOrNull() }
        // offline (TMDB not reachable and nothing from TVmaze): don't remember "none", ask again later
        if (fromTmdb == null && fromTvmaze.isEmpty()) return null
        // TVmaze's main picture first (it matches the show best), then TMDB's best rated
        val list = (fromTvmaze.take(1) + fromTmdb.orEmpty() + fromTvmaze.drop(1)).distinct().take(10)
        memory[video.id] = list
        runCatching { f?.writeText(JSONObject().put("at", System.currentTimeMillis()).put("urls", JSONArray(list)).toString()) }
        return list
    }

    /** (pictures, is the copy old?) or null when there's no copy. */
    private fun read(f: File?): Pair<List<String>, Boolean>? = runCatching {
        if (f == null || !f.exists()) return null
        val j = JSONObject(f.readText())
        val a = j.optJSONArray("urls") ?: JSONArray()
        val list = (0 until a.length()).mapNotNull { a.optString(it).takeIf { u -> u.startsWith("http") } }
        val age = System.currentTimeMillis() - j.optLong("at")
        list to (age > (if (list.isNotEmpty()) 14 else 2) * 24 * 3600_000L)
    }.getOrNull()

    // ------------------------------------------------------------ posters (TMDB)

    /** Title id -> sharp poster address ("" = none found). All kept in one small file on the TV. */
    private val posters = ConcurrentHashMap<String, String>()
    private val posterFile = cacheDir?.resolve("posters.json")
    @Volatile private var postersLoaded = false
    @Volatile private var postersDirty = false

    /** Known now (no waiting): the address, "" for none, null when not looked up yet. */
    fun cachedPoster(id: String): String? = posters[id]

    /** Reads the saved posters (once, at start) so cards can show them straight away. */
    suspend fun loadPosters() {
        if (postersLoaded) return
        postersLoaded = true
        withContext(Dispatchers.IO) { readPosters() }
    }

    private fun readPosters() {
        runCatching {
            val j = JSONObject(posterFile?.takeIf { it.exists() }?.readText() ?: return@runCatching)
            if (System.currentTimeMillis() - j.optLong("at") > 30L * 24 * 3600_000L) return@runCatching   // a month: look again
            val m = j.optJSONObject("p") ?: return@runCatching
            m.keys().forEach { k -> posters.putIfAbsent(k, m.optString(k)) }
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
        savePostersSoon()
        return found.ifEmpty { null }
    }

    private var saveJob: kotlinx.coroutines.Job? = null
    @Synchronized private fun savePostersSoon() {
        if (saveJob?.isActive == true) return
        saveJob = scope.launch {
            kotlinx.coroutines.delay(5_000)
            if (!postersDirty) return@launch
            postersDirty = false
            runCatching {
                val m = JSONObject(); posters.entries.toList().takeLast(3000).forEach { (k, v) -> m.put(k, v) }
                posterFile?.writeText(JSONObject().put("at", System.currentTimeMillis()).put("p", m).toString())
            }
        }
    }

    /** "" when TMDB has no poster for it. */
    private fun tmdbPoster(video: Video): String {
        val found = findOnTmdbWithPoster(video, video.isSeries) ?: return ""
        return found.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w500$it" }.orEmpty()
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

    /** Background pictures from TMDB, best first; empty = none / no key; null = not reachable. */
    private fun tmdb(video: Video, isShow: Boolean): List<String>? {
        if (key.isBlank()) return emptyList()
        val kind = findOnTmdb(video, isShow) ?: return emptyList()
        val body = get("https://api.themoviedb.org/3/${kind.first}/${kind.second}/images?include_image_language=null,en,ar")
            ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("backdrops") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optInt("width") >= 1280 }
            // pictures without any writing first (a title written on them looks odd behind our own)
            .sortedWith(compareBy<JSONObject> { if (it.isNull("iso_639_1")) 0 else 1 }.thenByDescending { it.optDouble("vote_average") })
            .mapNotNull { it.optString("file_path").takeIf { p -> p.startsWith("/") } }
            .take(8)
            .map { "https://image.tmdb.org/t/p/w1280$it" }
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
