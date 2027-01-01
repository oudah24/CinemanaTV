package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * What else TMDB knows about a title, asked for when its page shows: its story (when Cinemana has none), its cast's
 * photos and full names, its trailers. Kept for the session. Until 1.65 part of Backdrops.
 */
internal class TitleExtras(private val tmdb: Tmdb, private val matcher: TmdbMatcher) {
    /** Titles' stories on TMDB ("e:"/"a:" + show id; "" = none), asked only when Cinemana has none. */
    private val stories = ConcurrentHashMap<String, String>()

    /** Known now (no waiting): the title's story on TMDB, when it was asked for this session. */
    fun cachedStory(video: Video, arabic: Boolean): String? = stories[(if (arabic) "a:" else "e:") + video.showId]?.ifEmpty { null }

    /**
     * A title's story from TMDB, for a title Cinemana has none for ([arabic]: in Arabic, else in English).
     * Null when there's none (or TMDB can't be reached).
     */
    suspend fun story(video: Video, isShow: Boolean, arabic: Boolean): String? {
        if (tmdb.noKey) return null
        val k = (if (arabic) "a:" else "e:") + video.showId
        stories[k]?.let { return it.ifEmpty { null } }
        val found = tmdb.gate.withPermit {
            withContext(Dispatchers.IO) {
                attempt {
                    val (kind, id) = matcher.findOnTmdb(video, isShow) ?: return@attempt ""
                    fun overview(lang: String) = tmdb.get("https://api.themoviedb.org/3/$kind/$id?language=$lang")
                        ?.let { JSONObject(it).optString("overview").trim().takeIf { o -> o != "null" } }.orEmpty()
                    overview(if (arabic) "ar" else "en").ifEmpty { if (arabic) overview("en") else "" }
                }.getOrNull()
            }
        } ?: return null
        stories[k] = found
        return found.ifEmpty { null }
    }


    private val castPhotoCache = ConcurrentHashMap<String, Map<String, String>>()

    private val castNameCache = ConcurrentHashMap<String, Map<String, String>>()

    /**
     * Photos of the title's cast and crew on TMDB, by [personKey] of their names, for the people Cinemana
     * has no photo of. Empty = none found; null = no key in this build, or TMDB not reachable. Their full
     * names come with them ([castNames]).
     */
    suspend fun castPhotos(video: Video, isShow: Boolean): Map<String, String>? {
        if (tmdb.noKey) return null
        castPhotoCache[video.showId]?.let { return it }
        return tmdb.gate.withPermit {
            withContext(Dispatchers.IO) {
                val names = HashMap<String, String>()
                attempt {
                    val (kind, id) = matcher.findOnTmdb(video, isShow) ?: return@attempt emptyMap<String, String>()
                    val url = when (kind) {
                        "tv" -> "https://api.themoviedb.org/3/tv/$id/aggregate_credits"
                        "movie" -> "https://api.themoviedb.org/3/movie/$id/credits"
                        else -> return@attempt emptyMap<String, String>()
                    }
                    val j = JSONObject(tmdb.get(url) ?: return@attempt emptyMap<String, String>())
                    val out = HashMap<String, String>()
                    for (part in listOf("cast", "crew")) {
                        val a = j.optJSONArray(part) ?: continue
                        for (i in 0 until a.length()) {
                            val p = a.optJSONObject(i) ?: continue
                            val own = listOf(p.optString("name"), p.optString("original_name")).filter { it.isNotBlank() && it != "null" }
                            // names of two words or more (a name Cinemana splits in two is joined into it: joinSplitNames)
                            own.forEach { n -> if (' ' in n.trim()) personKey(n).takeIf { it.isNotEmpty() }?.let { names.putIfAbsent(it, n.trim()) } }
                            val photo = p.optString("profile_path").takeIf { it.startsWith("/") } ?: continue
                            for (n in own) {
                                personKey(n).takeIf { it.isNotEmpty() }?.let { out.putIfAbsent(it, "https://image.tmdb.org/t/p/$PERSON_SIZE$photo") }
                            }
                        }
                    }
                    findSplitNames(video, names, out)
                    out as Map<String, String>
                }.getOrNull()?.also {
                    if (castPhotoCache.size > 60) { castPhotoCache.clear(); castNameCache.clear() }
                    castPhotoCache[video.showId] = it
                    castNameCache[video.showId] = names
                }
            }
        }
    }

    /** The full names of the title's cast and crew on TMDB, by [personKey] (looked up with [castPhotos]); null: not yet. */
    fun castNames(showId: String): Map<String, String>? = castNameCache[showId]

    /**
     * Cinemana's people listed in two halves that the title's credits on TMDB don't name (a series keeps its
     * directors per episode there: Gundam The Origin's "Imanishi" and "Takashi"): two one-word names of the same
     * role side by side are looked up as one person on TMDB, both ways round (a few at most per title). A person of
     * that very name, known there for that kind of work, joins them ([names], and their photo in [photos]).
     */
    private fun findSplitNames(video: Video, names: MutableMap<String, String>, photos: MutableMap<String, String>) {
        val department = mapOf("Director" to "Directing", "Actor" to "Acting")
        fun oneWord(n: String) = n.isNotBlank() && ' ' !in n.trim()
        val people = video.cast
        val pairs = people.zipWithNext()
            .filter { (a, b) -> a.role == b.role && a.role in department && oneWord(a.name) && oneWord(b.name) }
            .filter { (a, b) -> personKey(a.name + " " + b.name) !in names }
            .take(3)
        for ((a, b) in pairs) {
            val key = personKey(a.name + " " + b.name)
            val wanted = department.getValue(a.role)
            for (query in listOf(a.name.trim() + " " + b.name.trim(), b.name.trim() + " " + a.name.trim())) {
                val found = runCatching {
                    val res = JSONObject(tmdb.get("https://api.themoviedb.org/3/search/person?include_adult=false&query=" +
                        java.net.URLEncoder.encode(query, "UTF-8")) ?: return@runCatching null).optJSONArray("results")
                    (0 until minOf(res?.length() ?: 0, 5)).mapNotNull { res?.optJSONObject(it) }.firstOrNull { p ->
                        personKey(p.optString("name")) == key && p.optString("known_for_department") == wanted
                    }
                }.getOrNull() ?: continue
                names[key] = found.optString("name").trim()
                found.optString("profile_path").takeIf { it.startsWith("/") }?.let { photos.putIfAbsent(key, "https://image.tmdb.org/t/p/$PERSON_SIZE$it") }
                break
            }
        }
    }


    /**
     * The title's trailers and teasers on YouTube, as TMDB lists them: in English or Arabic, else (when
     * there are none of those) in the title's own language (a Korean or Turkish show…).
     * Empty = none; null = no key in this build, or TMDB not reachable (asked again next time).
     */
    suspend fun trailerVideos(video: Video, isShow: Boolean): List<TmdbVideo>? {
        if (tmdb.noKey) return null
        return tmdb.gate.withPermit { withContext(Dispatchers.IO) { attempt { tmdbVideos(video, isShow) }.getOrNull() } }
    }

    private fun tmdbVideos(video: Video, isShow: Boolean): List<TmdbVideo> {
        val (found, foundId) = matcher.findOnTmdb(video, isShow)
            ?: video.takeIf { !it.isEpisode && imdbOf(it) == null }?.let { matcher.findOnTmdb(it, !isShow) }
            ?: return emptyList()
        // a collection: its first film's trailers
        val (kind, tmdbId) = if (found != "collection") found to foundId
            else "movie" to (matcher.collectionParts(foundId).firstOrNull()?.optInt("id") ?: return emptyList())
        val base = "https://api.themoviedb.org/3/$kind/$tmdbId"
        // the details come along: they say the title's own language
        val j = JSONObject(tmdb.get("$base?append_to_response=videos&include_video_language=en,ar,null") ?: return emptyList())
        youtubeTrailers(j.optJSONObject("videos")).takeIf { it.isNotEmpty() }?.let { return it }
        val own = j.optString("original_language").takeIf { it.length == 2 && it != "en" && it != "ar" } ?: return emptyList()
        return youtubeTrailers(JSONObject(tmdb.get("$base/videos?language=$own") ?: return emptyList()))
    }

    private fun youtubeTrailers(j: JSONObject?): List<TmdbVideo> {
        val arr = j?.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { o ->
            val type = o.optString("type")
            val id = o.optString("key")
            if (!o.optString("site").equals("YouTube", ignoreCase = true) || (type != "Trailer" && type != "Teaser") ||
                !YOUTUBE_ID.matches(id)) null
            else TmdbVideo(id, o.optString("iso_639_1"), type == "Trailer", o.optBoolean("official"), o.optInt("size"), o.optString("published_at"))
        }
    }

    private companion object {
        val YOUTUBE_ID = Regex("""[A-Za-z0-9_-]{11}""")
    }
}

/** TMDB's size of a person's photo: wider than a card draws it (w185, until 1.67, was stretched a little). */
private const val PERSON_SIZE = "h632"

/** One of a title's YouTube trailers or teasers, as TMDB lists it ([published]: an ISO date). */
class TmdbVideo(
    val key: String, val language: String, val trailer: Boolean, val official: Boolean, val size: Int, val published: String,
)

/**
 * Cinemana sometimes lists one person as two, their name in two halves ("Imanishi" and "Takashi", the same photo
 * on both at times): two one-word names of the same role that together make a name TMDB lists for the title
 * ([tmdbNames]: [TitleExtras.castNames]) are one person, with that name, where the first half was (the half with a
 * photo is kept); so are two side by side that share a photo nobody else has (as Cinemana lists them, TMDB not
 * knowing them: "Yasuhiko Yoshikazu").
 */
fun joinSplitNames(people: List<com.cinematv.app.data.model.Person>, tmdbNames: Map<String, String>?): List<com.cinematv.app.data.model.Person> {
    fun oneWord(n: String) = n.isNotBlank() && ' ' !in n.trim()
    // a photo that two one-word names side by side share, and nobody else has: one person in two halves
    val photoCount = people.mapNotNull { it.image?.takeIf { u -> u.isNotBlank() } }.groupingBy { it }.eachCount()
    fun samePhoto(a: com.cinematv.app.data.model.Person, b: com.cinematv.app.data.model.Person) =
        !a.image.isNullOrBlank() && a.image == b.image && photoCount[a.image] == 2
    val used = BooleanArray(people.size)
    val out = ArrayList<com.cinematv.app.data.model.Person>(people.size)
    for (i in people.indices) {
        if (used[i]) continue
        val a = people[i]
        var joined: com.cinematv.app.data.model.Person? = null
        if (oneWord(a.name)) for (j in i + 1 until people.size) {
            val b = people[j]
            if (used[j] || b.role != a.role || !oneWord(b.name)) continue
            val full = tmdbNames?.get(personKey(a.name + " " + b.name))
                ?: (a.name.trim() + " " + b.name.trim()).takeIf { j == i + 1 && samePhoto(a, b) }
                ?: continue
            used[j] = true
            joined = (if (a.image.isNullOrBlank() && !b.image.isNullOrBlank()) b else a).copy(name = full)
            break
        }
        out += joined ?: a
    }
    return out
}
