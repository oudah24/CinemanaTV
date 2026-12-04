package com.cinematv.app.data.repo

import com.cinematv.app.data.model.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Episode names from TVmaze (free, no key), found through the show's IMDb id that Cinemana keeps
 * (or, without one, by name when the year agrees too).
 *
 * Cinemana sometimes numbers seasons differently (two seasons joined into one, specials mixed in…),
 * so names are only used where the numbering clearly lines up:
 *  - season by season, when most of Cinemana's episodes of that season exist there with the same numbers;
 *  - a show Cinemana lists as one long season is matched to TVmaze's episodes in order, when the
 *    counts agree.
 * Anything else keeps Cinemana's own label. Results are kept on the TV for a week.
 */
class EpisodeTitles(private val http: OkHttpClient, cacheDir: File?) {
    private val dir = cacheDir?.resolve("episode_titles")?.apply { mkdirs() }
    private val memory = ConcurrentHashMap<String, Map<String, String>>()   // show id -> (season:episode -> name)
    private val lock = Mutex()

    private data class Ep(val season: Int, val number: Int, val name: String)

    /** Episode id → name, for the episodes whose numbering matches. Empty when nothing reliable is found. */
    suspend fun forShow(show: Video, episodes: List<Video>): Map<String, String> {
        if (episodes.isEmpty()) return emptyMap()
        val names = byNumber(show) ?: return emptyMap()
        if (names.isEmpty()) return emptyMap()
        return match(names, episodes)
    }

    /** Already known (no network): for drawing straight away. */
    fun cached(show: Video, episodes: List<Video>): Map<String, String> =
        memory[show.id]?.let { if (it.isEmpty()) emptyMap() else match(it, episodes) }.orEmpty()

    private fun match(names: Map<String, String>, episodes: List<Video>): Map<String, String> {
        val out = HashMap<String, String>()
        val bySeason = episodes.filter { it.episodeNo > 0 }.groupBy { it.seasonNo }
        val tvSeasons = names.keys.mapNotNull { it.substringBefore(':').toIntOrNull() }.toSet()
        // 1) season by season
        for ((season, eps) in bySeason) {
            val hits = eps.count { names.containsKey("$season:${it.episodeNo}") }
            if (hits > 0 && hits >= (eps.size * 0.8f)) {
                eps.forEach { e -> names["$season:${e.episodeNo}"]?.let { out[e.id] = it } }
            }
        }
        // 2) one long season here, several there: in order
        if (out.isEmpty() && bySeason.size == 1 && tvSeasons.size > 1) {
            val flat = names.entries
                .mapNotNull { (k, v) -> k.split(':').takeIf { it.size == 2 }?.let { (s, n) -> Triple(s.toIntOrNull() ?: 0, n.toIntOrNull() ?: 0, v) } }
                .filter { it.first > 0 && it.second > 0 }
                .sortedWith(compareBy({ it.first }, { it.second }))
            val eps = bySeason.values.first()
            val maxNo = eps.maxOf { it.episodeNo }
            if (maxNo <= flat.size && eps.size >= flat.size * 0.6f) {
                eps.forEach { e -> flat.getOrNull(e.episodeNo - 1)?.let { out[e.id] = it.third } }
            }
        }
        return out
    }

    /** "season:number" → name for the show, from memory, the TV, or TVmaze. null = not found / offline. */
    private suspend fun byNumber(show: Video): Map<String, String>? = lock.withLock {
        memory[show.id]?.let { return@withLock it }
        val file = dir?.resolve("${show.id}.json")
        readFile(file)?.let { memory[show.id] = it; return@withLock it }
        val fetched = withContext(Dispatchers.IO) { runCatching { fetch(show) }.getOrNull() } ?: return@withLock null
        memory[show.id] = fetched
        writeFile(file, fetched)
        fetched
    }

    private fun readFile(file: File?): Map<String, String>? = runCatching {
        if (file == null || !file.exists()) return null
        val j = JSONObject(file.readText())
        val age = System.currentTimeMillis() - j.optLong("at")
        val map = j.optJSONObject("names") ?: JSONObject()
        // found: a week; "nothing found": 3 days (TVmaze may add the show later)
        if (age > (if (map.length() > 0) 7 else 3) * 24 * 3600_000L) return null
        map.keys().asSequence().associateWith { map.optString(it) }
    }.getOrNull()

    private fun writeFile(file: File?, names: Map<String, String>) {
        runCatching {
            file ?: return
            val j = JSONObject().put("at", System.currentTimeMillis()).put("names", JSONObject(names as Map<*, *>))
            file.writeText(j.toString())
        }
    }

    /** Empty map = TVmaze has no matching show (remembered, so it isn't asked again for a while). */
    private fun fetch(show: Video): Map<String, String> {
        val tvId = findShow(show) ?: return emptyMap()
        val arr = JSONArray(get("https://api.tvmaze.com/shows/$tvId/episodes") ?: return emptyMap())
        val out = LinkedHashMap<String, String>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            if (e.isNull("number")) continue
            val season = e.optInt("season"); val number = e.optInt("number")
            val name = e.optString("name").trim()
            if (season <= 0 || number <= 0 || name.isBlank() || name == "null") continue
            if (Regex("""(?i)^(episode|chapter|part)\s*\d+$""").matches(name)) continue   // no real name
            out["$season:$number"] = name
        }
        return out
    }

    private fun findShow(show: Video): Int? {
        val imdb = Regex("""tt\d{5,10}""").find(show.imdbUrlRef.orEmpty())?.value
        if (imdb != null) {
            get("https://api.tvmaze.com/lookup/shows?imdb=$imdb")?.let { body ->
                return JSONObject(body).optInt("id").takeIf { it > 0 }
            }
        }
        // No IMDb id: by name, only when the first year agrees (avoids a different show of the same name).
        val name = show.enTitle?.takeIf { it.isNotBlank() } ?: return null
        val year = show.year?.take(4)?.toIntOrNull() ?: return null
        val body = get("https://api.tvmaze.com/singlesearch/shows?q=" + java.net.URLEncoder.encode(name, "UTF-8")) ?: return null
        val j = JSONObject(body)
        val premiered = j.optString("premiered").take(4).toIntOrNull() ?: return null
        return if (kotlin.math.abs(premiered - year) <= 1) j.optInt("id").takeIf { it > 0 } else null
    }

    /** Body of a successful answer; null for "not found". Throws when TVmaze can't be reached. */
    private fun get(url: String): String? {
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body?.string()
        }
    }
}

/**
 * The name to show for an episode: Cinemana's own when it has a real one (and Arabic titles are
 * preferred, or nothing else is known), otherwise the TVmaze name. null = no name (the show's name).
 */
fun episodeName(own: String?, fromTv: String?, preferArabic: Boolean): String? {
    val real = own?.trim()?.takeIf { it.isNotBlank() && !Regex("""(?i)^(episode|ep\.?|الحلقة|حلقة)?\s*\d+$""").matches(it) }
    return when {
        real != null && (preferArabic || fromTv == null) -> real
        fromTv != null -> fromTv
        else -> real
    }
}
