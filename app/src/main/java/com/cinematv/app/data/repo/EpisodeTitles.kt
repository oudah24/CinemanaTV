package com.cinematv.app.data.repo

import com.cinematv.app.attempt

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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private val SHOW_IN_LINK = Regex("""/shows/(\d+)""")
private val APOSTROPHES = Regex("""['’`]""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")


/** Lines Cinemana's episodes up with another site's "season:number" list (see SeasonMatch). */
typealias Matcher = (List<Video>, Set<String>) -> Map<String, String>

/** Names and stills of a show's episodes, by Cinemana episode id, and what comes next on TV. */
data class EpisodeExtras(
    val names: Map<String, String> = emptyMap(),
    val images: Map<String, String> = emptyMap(),
    val airing: Airing? = null,
) {
    fun isEmpty() = names.isEmpty() && images.isEmpty() && airing == null
}

/**
 * The next episode of a show still on air, as TVmaze lists it: [season] / [episode] in Cinemana's own
 * numbering, [at] when it airs on TV (ms). [aired]: it aired already but isn't on Cinemana yet
 * ([count] such episodes). The date is the TV's own; Cinemana adds episodes when it can, often later.
 */
data class Airing(val season: Int, val episode: Int, val at: Long, val aired: Boolean, val count: Int = 1)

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
/**
 * A background picture and its width in pixels (0 = not known). [writing]: the title is written on it
 * (TMDB marks those with a language); not wanted behind a page's own logo.
 */
data class Pic(val url: String, val width: Int, val writing: Boolean = false)

class EpisodeTitles(private val http: OkHttpClient, cacheDir: File?) {
    private val dir = cacheDir?.resolve("episode_info")?.apply { mkdirs() }
    /** show id -> its TVmaze episodes ("season:number" -> name / still) */
    private val memory = BoundedCache<String, ShowEpisodes>(SHOWS_HELD)      // (the others' are read from the TV again)
    /** One lookup per show at a time; different shows are looked up side by side. */
    private val inflight = ConcurrentHashMap<String, Deferred<ShowEpisodes?>>()
    private val refreshing = ConcurrentHashMap<String, Deferred<ShowEpisodes?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(4)          // TVmaze allows ~20 requests per 10 s
    /** The lookup by IMDb id answers with a redirect; its target (the TVmaze number) is read, not followed. */
    private val noRedirect: OkHttpClient by lazy { http.newBuilder().followRedirects(false).followSslRedirects(false).build() }

    private data class ShowEpisodes(
        val names: Map<String, String>,
        val images: Map<String, String>,
        val tvId: Int = 0,
        val backdrops: List<Pic> = emptyList(),
        /** false for copies saved before background pictures were looked up this way */
        val picsChecked: Boolean = true,
        /** "season:number" -> when it airs or aired on TV (ms), announced episodes included */
        val airs: Map<String, Long> = emptyMap(),
    ) {
        val keys: Set<String> get() = names.keys + images.keys
    }

    /**
     * Starts fetching a show's episodes from TVmaze (needs only the show, not Cinemana's episode list),
     * e.g. while its card is highlighted or while its page loads its own episodes.
     */
    fun warm(show: Video) {
        if (memory[show.id] != null) return
        scope.launch { attempt { byNumber(show) } }
    }

    /** For the episodes whose numbering matches. Empty when nothing reliable is found. */
    suspend fun forShow(show: Video, episodes: List<Video>, matcher: Matcher? = null): EpisodeExtras {
        if (episodes.isEmpty()) return EpisodeExtras()
        val data = byNumber(show) ?: return EpisodeExtras()
        return extras(data, episodes, matcher)
    }

    /** Already known (no network): for drawing straight away. */
    fun cached(show: Video, episodes: List<Video>, matcher: Matcher? = null): EpisodeExtras =
        memory[show.id]?.let { extras(it, episodes, matcher) } ?: EpisodeExtras()

    /**
     * The show's own background pictures on TVmaze (no episode stills), sharpest first.
     * Empty = none; null = TVmaze couldn't be asked right now.
     */
    suspend fun backdrops(show: Video): List<Pic>? {
        val d = byNumber(show) ?: return null
        if (d.picsChecked) return d.backdrops
        // a copy saved before the pictures were looked up this way: wait for the fresh one
        return refreshAsync(show, dir?.resolve("${show.id}.json"), d.tvId).await()?.takeIf { it.picsChecked }?.backdrops
    }

    /** What TVmaze has for a show's card ([cardPictures]): its name there, background pictures and early episodes' stills. */
    internal class CardPictures(val name: String = "", val backgrounds: List<String> = emptyList(), val stills: List<String> = emptyList())

    /**
     * A show's pictures on TVmaze for its card, when TMDB has none: its backgrounds, the smallest file first (a card needs
     * no more than 780 pixels; TVmaze has no size between its small one and the original), and the stills of the first
     * three episodes of season 1 (nothing later: a still can give the story away). Only when the show found there is
     * surely this one (the same IMDb id, or one of its names: [namesSame]): a name search can bring up another show of
     * the same year. Empty: none, or not sure; null: TVmaze couldn't be asked now.
     */
    internal suspend fun cardPictures(show: Video): CardPictures? {
        val backgrounds = backdrops(show) ?: return null
        val data = memory[show.id] ?: return null
        val stills = (1..3).mapNotNull { data.images["1:$it"] }.filter { "/medium_" !in it }
        if (data.tvId <= 0 || (backgrounds.isEmpty() && stills.isEmpty())) return CardPictures()
        val about = kotlinx.coroutines.withContext(Dispatchers.IO) {
            gate.withPermit { attempt { get("https://api.tvmaze.com/shows/${data.tvId}?embed=akas") ?: "" }.getOrNull() }
        } ?: return null
        val j = runCatching { JSONObject(about) }.getOrNull() ?: return CardPictures()
        if (!isThisShow(show, j)) return CardPictures()
        return CardPictures(
            j.optString("name").takeIf { it != "null" && latinName(it) }.orEmpty(),
            backgrounds.sortedBy { if (it.width > 0) it.width else Int.MAX_VALUE }.map { it.url }, stills,
        )
    }

    /** Whether TVmaze's show [j] (with its other names) is [show]: the same IMDb id, or one of its names. */
    private fun isThisShow(show: Video, j: JSONObject): Boolean {
        val imdb = j.optJSONObject("externals")?.optString("imdb").orEmpty()
        if (imdb.startsWith("tt") && imdb == imdbOf(show)) return true
        val name = show.enTitle?.let(::tidyName)?.takeIf { it.isNotBlank() } ?: return false
        return namesOf(j).any { namesSame(name, it, japanese = j.optString("language") == "Japanese") }
    }

    /** A TVmaze show's name and its other names. */
    private fun namesOf(j: JSONObject): List<String> = listOf(j.optString("name")) + (j.optJSONObject("_embedded")?.optJSONArray("akas")
        ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") } }.orEmpty())

    private fun extras(data: ShowEpisodes, episodes: List<Video>, matcher: Matcher?): EpisodeExtras {
        if (data.keys.isEmpty() && data.airs.isEmpty()) return EpisodeExtras()
        val keyOf = matcher?.invoke(episodes, data.keys) ?: match(data.keys + data.airs.keys, episodes)
        return EpisodeExtras(
            names = keyOf.mapNotNull { (id, k) -> data.names[k]?.let { id to it } }.toMap(),
            images = keyOf.mapNotNull { (id, k) -> data.images[k]?.let { id to it } }.toMap(),
            airing = airing(data, episodes, keyOf),
        )
    }

    /**
     * What comes after Cinemana's last episode: an episode that aired on TV but isn't on Cinemana yet,
     * else the next one announced. Only when Cinemana's last season lines up with one of TVmaze's (else
     * nothing is said), told in Cinemana's numbering, and only for news: aired within the last two months,
     * or announced for the next four.
     */
    private fun airing(data: ShowEpisodes, episodes: List<Video>, keyOf: Map<String, String>): Airing? {
        if (data.airs.isEmpty()) return null
        val last = episodes.filter { it.episodeNo > 0 && it.seasonNo > 0 }
            .maxWithOrNull(compareBy({ it.seasonNo }, { it.episodeNo })) ?: return null
        val lastKey = keyOf[last.id] ?: return null
        val ls = lastKey.substringBefore(':').toIntOrNull() ?: return null
        val le = lastKey.substringAfter(':').toIntOrNull() ?: return null
        val shift = ls - last.seasonNo                   // TVmaze's season number - Cinemana's (SeasonMatch)
        val now = System.currentTimeMillis()
        val day = 24 * 3600_000L
        val after = data.airs.mapNotNull { (k, at) ->
            val s = k.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
            val n = k.substringAfter(':').toIntOrNull() ?: return@mapNotNull null
            if (s > ls || (s == ls && n > le)) Triple(s, n, at) else null
        }.sortedWith(compareBy({ it.third }, { it.first }, { it.second }))
        val aired = after.filter { it.third <= now }
        if (aired.isNotEmpty()) {
            val first = aired.first()
            return if (now - first.third <= 60 * day) Airing(first.first - shift, first.second, first.third, aired = true, count = aired.size) else null
        }
        val next = after.firstOrNull() ?: return null
        return if (next.third - now <= 120 * day) Airing(next.first - shift, next.second, next.third, aired = false) else null
    }

    /** Cinemana episode id -> TVmaze "season:number", where the numbering lines up. */
    private fun match(keys: Set<String>, episodes: List<Video>): Map<String, String> {
        // 1) season by season (shifted when the seasons' episode counts say so: SeasonMatch)
        val out = HashMap(SeasonMatch.byId(episodes, keys))
        val bySeason = episodes.filter { it.episodeNo > 0 }.groupBy { it.seasonNo }
        val tvSeasons = keys.mapNotNull { it.substringBefore(':').toIntOrNull() }.toSet()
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

    /**
     * The show's TVmaze episodes: from memory, else the copy on the TV (shown at once even when it is
     * old; an old copy is refreshed in the background), else TVmaze. null = offline (asked again later).
     */
    private suspend fun byNumber(show: Video): ShowEpisodes? {
        memory[show.id]?.let { return it }
        // (shared until it ends: until 1.67 it was let go as soon as one who waited left, as a card does when the highlight
        // moves on, and the next one asked TVmaze again beside it)
        val job = inflight.getOrPut(show.id) { scope.async(start = CoroutineStart.LAZY) { load(show) } }
        job.invokeOnCompletion { inflight.remove(show.id, job) }
        job.start()
        return try { job.await() } finally { inflight.remove(show.id, job) }
    }

    private suspend fun load(show: Video): ShowEpisodes? {
        val file = dir?.resolve("${show.id}.json")
        val saved = readFile(file)
        if (saved != null) {
            memory[show.id] = saved.first
            if (saved.second) refreshAsync(show, file, saved.first.tvId)   // old: refresh quietly
            return saved.first
        }
        return refresh(show, file, 0)
    }

    /** One refresh per show at a time (a quiet refresh and someone waiting for it share it). */
    private fun refreshAsync(show: Video, file: File?, knownTvId: Int): Deferred<ShowEpisodes?> {
        val job = refreshing.getOrPut(show.id) { scope.async(start = CoroutineStart.LAZY) { refresh(show, file, knownTvId) } }
        job.start()
        job.invokeOnCompletion { refreshing.remove(show.id, job) }
        return job
    }

    private suspend fun refresh(show: Video, file: File?, knownTvId: Int): ShowEpisodes? {
        val fetched = gate.withPermit { attempt { fetch(show, knownTvId) }.getOrNull() } ?: return null
        memory[show.id] = fetched
        writeFile(file, fetched)
        return fetched
    }

    private fun JSONObject.toStringMap(): Map<String, String> =
        keys().asSequence().associateWith { optString(it) }

    /** (episodes, is it old?) or null when there is no copy. */
    private fun readFile(file: File?): Pair<ShowEpisodes, Boolean>? = runCatching {
        if (file == null || !file.exists()) return null
        val j = JSONObject(file.readText())
        val age = System.currentTimeMillis() - j.optLong("at")
        val names = (j.optJSONObject("names") ?: JSONObject()).toStringMap()
        val images = (j.optJSONObject("images") ?: JSONObject()).toStringMap()
        // found: refreshed after a week (a show still on air: after a day, for its next episode);
        // "nothing found": asked again after 3 days (TVmaze may add it)
        val found = names.isNotEmpty() || images.isNotEmpty()
        val airs = (j.optJSONObject("air") ?: JSONObject()).let { o -> o.keys().asSequence().associateWith { o.optLong(it) } }
        val onAir = airs.values.any { it > System.currentTimeMillis() - 14 * 24 * 3600_000L }
        // copies saved before background pictures (or air dates) were looked up this way are refreshed once
        val picsChecked = !found || j.has("bg2")
        val old = age > (if (!found) 3 * 24 else if (onAir) 20 else 7 * 24) * 3600_000L || !picsChecked || (found && !j.has("air"))
        val bgs = j.optJSONArray("bg2")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                .mapNotNull { o -> o.optString("u").takeIf { it.startsWith("http") }?.let { Pic(it, o.optInt("w")) } }
        }.orEmpty()
        ShowEpisodes(names, images, j.optInt("tv"), bgs, picsChecked, airs) to old
    }.getOrNull()

    private fun writeFile(file: File?, data: ShowEpisodes) {
        runCatching {
            file ?: return
            val j = JSONObject()
                .put("at", System.currentTimeMillis())
                .put("tv", data.tvId)
                .put("names", JSONObject(data.names as Map<*, *>))
                .put("images", JSONObject(data.images as Map<*, *>))
                .put("air", JSONObject(data.airs as Map<*, *>))
            if (data.picsChecked) j.put("bg2", JSONArray(data.backdrops.map { JSONObject().put("u", it.url).put("w", it.width) }))
            file.writeText(j.toString())
        }
    }

    /** Empty = TVmaze has no matching show (remembered, so it isn't asked again for a while). */
    private fun fetch(show: Video, knownTvId: Int): ShowEpisodes {
        val none = ShowEpisodes(emptyMap(), emptyMap())
        val tvId = knownTvId.takeIf { it > 0 } ?: findShow(show) ?: return none
        val arr = JSONArray(get("https://api.tvmaze.com/shows/$tvId/episodes") ?: return none)
        val names = LinkedHashMap<String, String>()
        val images = LinkedHashMap<String, String>()
        val airs = LinkedHashMap<String, Long>()
        val generic = Regex("""(?i)^(episode|chapter|part)\s*\d+$""")
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            if (e.isNull("number")) continue
            val season = e.optInt("season"); val number = e.optInt("number")
            if (season <= 0 || number <= 0) continue
            val key = "$season:$number"
            val name = e.optString("name").trim()
            if (name.isNotBlank() && name != "null" && !generic.matches(name)) names[key] = name
            airedAt(e)?.let { airs[key] = it }
            e.optJSONObject("image")?.let { img ->
                (img.optString("original").takeIf { it.startsWith("http") } ?: img.optString("medium").takeIf { it.startsWith("http") })
                    ?.let { images[key] = it.replace("http://", "https://") }
            }
        }
        // only the show's own background pictures: however few there are, nothing else is added
        val backgrounds = runCatching { findBackdrops(tvId) }        // failed: asked again next time
        return ShowEpisodes(names, images, tvId, backgrounds.getOrDefault(emptyList()), picsChecked = backgrounds.isSuccess, airs = airs)
    }

    /** When an episode airs on TV (ms): its exact time ("airstamp"), else noon UTC of its day. */
    private fun airedAt(e: JSONObject): Long? {
        val stamp = e.optString("airstamp").takeIf { it.length >= 19 && it != "null" }
        if (stamp != null) runCatching {
            // "2024-12-12T01:00:00+00:00" (the offset's colon removed for every Android version)
            val fixed = Regex("""([+-]\d{2}):?(\d{2})$""").replace(stamp.replace("Z", "+00:00")) { m -> m.groupValues[1] + m.groupValues[2] }
            val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", java.util.Locale.US)
            return f.parse(fixed)?.time
        }
        val date = e.optString("airdate").takeIf { it.length == 10 } ?: return null
        return runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                .parse("$date 12:00")?.time
        }.getOrNull()
    }

    /**
     * The show's background pictures at their original size, sharpest first; ones smaller than
     * 1280 pixels wide (blurry on a TV) are left out.
     */
    private fun findBackdrops(tvId: Int): List<Pic> {
        val arr = JSONArray(get("https://api.tvmaze.com/shows/$tvId/images") ?: return emptyList())
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optString("type") == "background" }
            .mapNotNull { img ->
                val o = img.optJSONObject("resolutions")?.optJSONObject("original") ?: return@mapNotNull null
                val url = o.optString("url").takeIf { it.startsWith("http") }?.replace("http://", "https://") ?: return@mapNotNull null
                Triple(url, o.optInt("width"), img.optBoolean("main"))
            }
            .filter { it.second == 0 || it.second >= 1280 }          // 0 = size not given
            .sortedWith(compareByDescending<Triple<String, Int, Boolean>> { it.second }.thenByDescending { it.third })
            .distinctBy { it.first }
            .take(10)
            .map { Pic(it.first, it.second) }
    }

    private fun findShow(show: Video): Int? {
        val imdb = Regex("""tt\d{5,10}""").find(show.imdbUrlRef.orEmpty())?.value
        if (imdb != null) {
            // answered with a redirect to /shows/<number>: read the number, don't follow it
            val req = Request.Builder().url("https://api.tvmaze.com/lookup/shows?imdb=$imdb").header("Accept", "application/json").build()
            noRedirect.newCall(req).execute().use { r ->
                if (r.code in 300..399) {
                    SHOW_IN_LINK.find(r.header("Location").orEmpty())?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
                } else if (r.isSuccessful) {
                    r.body?.string()?.let { body -> JSONObject(body).optInt("id").takeIf { it > 0 }?.let { return it } }
                } else if (r.code != 404) throw java.io.IOException("HTTP ${r.code}")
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

    /**
     * A show TMDB couldn't find by its name on Cinemana: TVmaze's search (it looks in shows' other names
     * too) gives its IMDb id and TheTVDB number. Only when the show it finds has that name (or one of
     * its other names), or a name close to it in the right years. Null when nothing fits. Blocking.
     */
    fun externalIds(show: Video): Pair<String?, Int?>? {
        val name = show.enTitle?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val year = show.year?.take(4)?.toIntOrNull() ?: return null
        val body = get("https://api.tvmaze.com/singlesearch/shows?embed=akas&q=" + java.net.URLEncoder.encode(name, "UTF-8")) ?: return null
        val j = JSONObject(body)
        fun plain(t: String) = t.lowercase().replace(APOSTROPHES, "").replace(NON_WORD, " ").trim()
        val want = plain(name)
        val names = namesOf(j)
        val premiered = j.optString("premiered").take(4).toIntOrNull()
        val yearFits = premiered != null && premiered in (year - 15)..(year + 1)
        val own = plain(j.optString("name"))
        val sameName = names.any { plain(it) == want || namesSame(name, it, japanese = j.optString("language") == "Japanese") }
        val close = own.isNotEmpty() && (own.startsWith(want) || want.startsWith(own))
        if (!yearFits || !(sameName || close)) return null
        val ext = j.optJSONObject("externals") ?: return null
        val imdb = ext.optString("imdb").takeIf { Regex("""tt\d{5,10}""").matches(it) }
        val tvdb = ext.optInt("thetvdb").takeIf { it > 0 }
        return if (imdb == null && tvdb == null) null else imdb to tvdb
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

/** The shows whose TVmaze episodes are held in memory at most: those used last. */
private const val SHOWS_HELD = 150
