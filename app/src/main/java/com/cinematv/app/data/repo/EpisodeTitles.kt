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

/** Names and stills of a show's episodes, by Cinemana episode id. */
data class EpisodeExtras(
    val names: Map<String, String> = emptyMap(),
    val images: Map<String, String> = emptyMap(),
) {
    fun isEmpty() = names.isEmpty() && images.isEmpty()
}

/**
 * Episode names and stills from TVmaze (free, no key), found through the show's IMDb id that
 * Cinemana keeps (or, without one, by name when the year agrees too).
 *
 * Cinemana sometimes numbers seasons differently (two seasons joined into one, specials mixed in…),
 * so they are only used where the numbering clearly lines up:
 *  - season by season, when most of Cinemana's episodes of that season exist there with the same numbers;
 *  - a show Cinemana lists as one long season is matched to TVmaze's episodes in order, when the
 *    counts agree.
 * Anything else keeps Cinemana's own label and picture. Results are kept on the TV for a week.
 */
class EpisodeTitles(private val http: OkHttpClient, cacheDir: File?) {
    private val dir = cacheDir?.resolve("episode_info")?.apply { mkdirs() }
    /** show id -> its TVmaze episodes ("season:number" -> name / still) */
    private val memory = ConcurrentHashMap<String, ShowEpisodes>()
    private val lock = Mutex()

    private data class ShowEpisodes(val names: Map<String, String>, val images: Map<String, String>) {
        val keys: Set<String> get() = names.keys + images.keys
    }

    /** For the episodes whose numbering matches. Empty when nothing reliable is found. */
    suspend fun forShow(show: Video, episodes: List<Video>): EpisodeExtras {
        if (episodes.isEmpty()) return EpisodeExtras()
        val data = byNumber(show) ?: return EpisodeExtras()
        return extras(data, episodes)
    }

    /** Already known (no network): for drawing straight away. */
    fun cached(show: Video, episodes: List<Video>): EpisodeExtras =
        memory[show.id]?.let { extras(it, episodes) } ?: EpisodeExtras()

    private fun extras(data: ShowEpisodes, episodes: List<Video>): EpisodeExtras {
        if (data.keys.isEmpty()) return EpisodeExtras()
        val keyOf = match(data.keys, episodes)
        return EpisodeExtras(
            names = keyOf.mapNotNull { (id, k) -> data.names[k]?.let { id to it } }.toMap(),
            images = keyOf.mapNotNull { (id, k) -> data.images[k]?.let { id to it } }.toMap(),
        )
    }

    /** Cinemana episode id -> TVmaze "season:number", where the numbering lines up. */
    private fun match(keys: Set<String>, episodes: List<Video>): Map<String, String> {
        val out = HashMap<String, String>()
        val bySeason = episodes.filter { it.episodeNo > 0 }.groupBy { it.seasonNo }
        val tvSeasons = keys.mapNotNull { it.substringBefore(':').toIntOrNull() }.toSet()
        // 1) season by season
        for ((season, eps) in bySeason) {
            val hits = eps.count { "$season:${it.episodeNo}" in keys }
            if (hits > 0 && hits >= (eps.size * 0.8f)) {
                eps.forEach { e -> "$season:${e.episodeNo}".takeIf { it in keys }?.let { out[e.id] = it } }
            }
        }
        // 2) one long season here, several there: in order
        if (out.isEmpty() && bySeason.size == 1 && tvSeasons.size > 1) {
            val flat = keys
                .mapNotNull { k -> k.split(':').takeIf { it.size == 2 }?.let { (s, n) -> Triple(s.toIntOrNull() ?: 0, n.toIntOrNull() ?: 0, k) } }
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

    /** The show's TVmaze episodes, from memory, the TV, or TVmaze. null = offline (asked again later). */
    private suspend fun byNumber(show: Video): ShowEpisodes? = lock.withLock {
        memory[show.id]?.let { return@withLock it }
        val file = dir?.resolve("${show.id}.json")
        readFile(file)?.let { memory[show.id] = it; return@withLock it }
        val fetched = withContext(Dispatchers.IO) { runCatching { fetch(show) }.getOrNull() } ?: return@withLock null
        memory[show.id] = fetched
        writeFile(file, fetched)
        fetched
    }

    private fun JSONObject.toStringMap(): Map<String, String> =
        keys().asSequence().associateWith { optString(it) }

    private fun readFile(file: File?): ShowEpisodes? = runCatching {
        if (file == null || !file.exists()) return null
        val j = JSONObject(file.readText())
        val age = System.currentTimeMillis() - j.optLong("at")
        val names = (j.optJSONObject("names") ?: JSONObject()).toStringMap()
        val images = (j.optJSONObject("images") ?: JSONObject()).toStringMap()
        // found: a week; "nothing found": 3 days (TVmaze may add the show later)
        val found = names.isNotEmpty() || images.isNotEmpty()
        if (age > (if (found) 7 else 3) * 24 * 3600_000L) return null
        ShowEpisodes(names, images)
    }.getOrNull()

    private fun writeFile(file: File?, data: ShowEpisodes) {
        runCatching {
            file ?: return
            val j = JSONObject()
                .put("at", System.currentTimeMillis())
                .put("names", JSONObject(data.names as Map<*, *>))
                .put("images", JSONObject(data.images as Map<*, *>))
            file.writeText(j.toString())
        }
    }

    /** Empty = TVmaze has no matching show (remembered, so it isn't asked again for a while). */
    private fun fetch(show: Video): ShowEpisodes {
        val none = ShowEpisodes(emptyMap(), emptyMap())
        val tvId = findShow(show) ?: return none
        val arr = JSONArray(get("https://api.tvmaze.com/shows/$tvId/episodes") ?: return none)
        val names = LinkedHashMap<String, String>()
        val images = LinkedHashMap<String, String>()
        val generic = Regex("""(?i)^(episode|chapter|part)\s*\d+$""")
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            if (e.isNull("number")) continue
            val season = e.optInt("season"); val number = e.optInt("number")
            if (season <= 0 || number <= 0) continue
            val key = "$season:$number"
            val name = e.optString("name").trim()
            if (name.isNotBlank() && name != "null" && !generic.matches(name)) names[key] = name
            e.optJSONObject("image")?.let { img ->
                (img.optString("original").takeIf { it.startsWith("http") } ?: img.optString("medium").takeIf { it.startsWith("http") })
                    ?.let { images[key] = it.replace("http://", "https://") }
            }
        }
        return ShowEpisodes(names, images)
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

/**
 * The picture for an episode: its TVmaze still; else Cinemana's own picture when it really is the
 * episode's (not the same one as other episodes or the show's own); else null (numbered tile).
 */
fun episodePicture(ep: Video, still: String?, shared: Set<String>): String? =
    still ?: ep.thumb?.takeIf { it.isNotBlank() && it !in shared }

/** Pictures that aren't an episode's own: used by more than one episode, or the show's own images. */
fun sharedPictures(show: Video?, episodes: List<Video>): Set<String> {
    val counts = episodes.mapNotNull { it.thumb?.takeIf { t -> t.isNotBlank() } }.groupingBy { it }.eachCount()
    return counts.filterValues { it > 1 }.keys +
        listOfNotNull(show?.imgObjUrl, show?.imgMediumThumbObjUrl, show?.imgThumbObjUrl).filter { it.isNotBlank() }
}
