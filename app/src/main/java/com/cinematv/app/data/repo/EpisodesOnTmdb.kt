package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.Facts.EPNAMES
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A show's episodes on TMDB: their lengths, names and pictures (a show made of films: its collection's films), kept on
 * the TV for a week; and how its episode names are lined up, chosen per show (Episode names). Until 1.65 part of
 * Backdrops.
 */
internal class EpisodesOnTmdb(cacheDir: File?, private val tmdb: Tmdb, private val matcher: TmdbMatcher, private val keeper: FactKeeper) : Kept {

    private val episodeData = ConcurrentHashMap<String, TmdbEpisodes>()

    private val minutesDir = cacheDir?.resolve("lengths")?.apply { mkdirs() }

    /**
     * How long a show's episodes run, in minutes ("season:episode"), as TMDB lists them, for its
     * [seasons]. Empty = none known; null = no key in this build, or TMDB not reachable (asked again next time).
     */
    suspend fun episodeMinutes(show: Video, seasons: Set<Int>): Map<String, Int>? = episodes(show, seasons)?.minutes

    /** Known now (no waiting): the lengths already looked up for [showId] while the app runs. */
    fun cachedMinutes(showId: String): Map<String, Int>? = episodeData[showId]?.minutes

    /**
     * A show's episodes on TMDB, for its [seasons]: their lengths, names and pictures ("season:episode";
     * a show made of films: its collection's films in order, as season 1). One question per season, kept
     * on the TV for a week. Null = no key in this build, or TMDB not reachable (asked again next time).
     */
    suspend fun episodes(show: Video, seasons: Set<Int>): TmdbEpisodes? {
        val wanted = seasons.filter { it > 0 }.toSet()
        if (tmdb.noKey || wanted.isEmpty()) return null
        episodeData[show.id]?.let { return it }
        return withContext(Dispatchers.IO) {
            val f = minutesDir?.resolve("${show.id}.json")
            val saved = attempt { f?.takeIf { it.exists() }?.let { JSONObject(it.readText()) } }.getOrNull()
            val asked = saved?.optJSONArray("s")?.let { a -> (0 until a.length()).map { a.optInt(it) }.toSet() }.orEmpty()
            fun map(name: String) = saved?.optJSONObject(name)?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty()
            val savedData = TmdbEpisodes(
                map("m").mapNotNull { (k, v) -> v.toIntOrNull()?.let { k to it } }.toMap(),
                map("n"), map("i").mapValues { unpack(it.value) },
            )
            // (copies from before names and pictures were kept, or before the seasons around Cinemana's were
            // asked too, are asked again once)
            val fresh = saved != null && saved.optInt("v") >= 4 && System.currentTimeMillis() - saved.optLong("at") < 7 * 24 * 3600_000L
            if (fresh && asked.containsAll(wanted)) { episodeData[show.id] = savedData; return@withContext savedData }
            val got = attempt { fetchEpisodes(show, wanted) }.getOrNull()
                ?: return@withContext savedData.takeIf { saved != null }
            episodeData[show.id] = got
            attempt {
                f?.writeText(
                    JSONObject().put("at", System.currentTimeMillis()).put("v", 4).put("s", JSONArray(wanted.toList()))
                        .put("m", JSONObject(got.minutes as Map<*, *>)).put("n", JSONObject(got.names as Map<*, *>))
                        .put("i", JSONObject(got.stills.mapValues { pack(it.value) } as Map<*, *>)).toString(),
                )
            }
            got
        }
    }

    /** Known now (no waiting): the episodes already looked up for [showId] while the app runs. */
    fun cachedEpisodes(showId: String): TmdbEpisodes? = episodeData[showId]

    /**
     * TMDB's episodes, all seasons at once (a few at a time), so a show with many seasons isn't slower. The
     * seasons TMDB has around Cinemana's come too (up to 3 either side), so a shifted numbering can be lined
     * up (SeasonMatch).
     */
    private suspend fun fetchEpisodes(show: Video, seasons: Set<Int>): TmdbEpisodes = kotlinx.coroutines.coroutineScope {
        val none = TmdbEpisodes(emptyMap(), emptyMap(), emptyMap())
        val (kind, tmdbId) = tmdb.gate.withPermit { matcher.findOnTmdb(show, true) } ?: return@coroutineScope none
        if (kind == "collection") return@coroutineScope tmdb.gate.withPermit { collectionEpisodes(tmdbId) }
        if (kind != "tv") return@coroutineScope none
        val listed = tmdb.gate.withPermit { tmdb.get("https://api.themoviedb.org/3/tv/$tmdbId") }
            ?.let { body -> attempt { JSONObject(body).optJSONArray("seasons") }.getOrNull() }
            ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("season_number", -1) }.filter { it > 0 } }
        val low = seasons.min() - 3
        val high = seasons.max() + 3
        val ask = listed?.filter { it in low..high }?.toSet() ?: seasons
        val minutes = HashMap<String, Int>(); val names = HashMap<String, String>(); val stills = HashMap<String, String>()
        val count = HashMap<Int, Int>()
        ask.sorted().take(40).map { s ->
            async(Dispatchers.IO) {
                val body = tmdb.gate.withPermit { tmdb.get("https://api.themoviedb.org/3/tv/$tmdbId/season/$s") }
                s to body?.let { attempt { JSONObject(it).optJSONArray("episodes") }.getOrNull() }
            }
        }.forEach { part ->
            val (s, arr) = part.await()
            if (arr != null) for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val n = e.optInt("episode_number").takeIf { it > 0 } ?: continue
                val k = "$s:$n"
                count[s] = (count[s] ?: 0) + 1
                e.optInt("runtime").takeIf { it > 0 }?.let { minutes[k] = it }
                e.optString("name").trim().takeIf { it.isNotBlank() && it != "null" && latinName(it) && !GENERIC_NAME.matches(it) }?.let { names[k] = it }
                e.optString("still_path").takeIf { it.startsWith("/") }?.let { stills[k] = "https://image.tmdb.org/t/p/w780$it" }
            }
        }
        // seasons with (almost) no English names (an anime TMDB names only in Japanese: Captain Tsubasa): their
        // Arabic names, when TMDB has them
        count.filter { (s, n) -> names.keys.count { it.startsWith("$s:") } * 2 < n }.keys.map { s ->
            async(Dispatchers.IO) {
                val body = tmdb.gate.withPermit { attempt { tmdb.get("https://api.themoviedb.org/3/tv/$tmdbId/season/$s?language=ar") }.getOrNull() }
                s to body?.let { attempt { JSONObject(it).optJSONArray("episodes") }.getOrNull() }
            }
        }.forEach { part ->
            val (s, arr) = part.await()
            if (arr != null) for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val n = e.optInt("episode_number").takeIf { it > 0 } ?: continue
                e.optString("name").trim().takeIf { it.isNotBlank() && arabicName(it) && !GENERIC_NAME_AR.matches(it) }
                    ?.let { names.putIfAbsent("$s:$n", it) }
            }
        }
        TmdbEpisodes(minutes, names, stills)
    }

    /** A collection's films as a show's episodes: season 1, in the order they came out (names, pictures). */
    private fun collectionEpisodes(id: Int): TmdbEpisodes {
        val base = collectionName(matcher.collection(id) ?: return TmdbEpisodes(emptyMap(), emptyMap(), emptyMap()))
        val names = HashMap<String, String>(); val stills = HashMap<String, String>()
        matcher.collectionParts(id).forEachIndexed { i, part ->
            val k = "1:${i + 1}"
            part.optString("title").trim().takeIf { it.isNotBlank() && it != "null" }?.let { names[k] = partName(it, base) }
            part.optString("backdrop_path").takeIf { it.startsWith("/") }?.let { stills[k] = "https://image.tmdb.org/t/p/w780$it" }
        }
        return TmdbEpisodes(emptyMap(), names, stills)
    }

    /** Show id -> how its episode names are lined up (Episode names; none: automatic). */
    private val episodeNameModes = ConcurrentHashMap<String, String>()

    /** Goes up when a show's Episode names choice changes (its page shows the names again). */
    val episodeNamesChanged = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun episodeNames(showId: String): EpisodeNames =
        episodeNameModes[showId]?.let { m -> EpisodeNames.entries.firstOrNull { it.name == m } } ?: EpisodeNames.AUTOMATIC

    fun setEpisodeNames(showId: String, mode: EpisodeNames) {
        if (mode == EpisodeNames.AUTOMATIC) episodeNameModes.remove(showId) else episodeNameModes[showId] = mode.name
        changed(EPNAMES, showId)
        episodeNamesChanged.update { it + 1 }
    }

    /** Notes a change to keep ([key] in [name]): saved a few seconds later ([FactKeeper]). */
    private fun changed(name: String, key: String) = keeper.changed(name, key)

    // ------------------------------------------------------------ kept in the small database

    override val stores = setOf(EPNAMES)

    override fun row(store: String, key: String) = SavedStore.Change(store, key, episodeNameModes[key], System.currentTimeMillis())

    override fun read(db: SavedStore) {
        db.read(EPNAMES, 2000).forEach { episodeNameModes.putIfAbsent(it.key, it.value) }
    }

    private companion object {
        /** An episode name that's only its number ("Episode 4"): not a name. */
        val GENERIC_NAME = Regex("""(?i)^(episode|chapter|part)\s*\d+$""")
        /** The same in Arabic ("الحلقة 1"). */
        val GENERIC_NAME_AR = Regex("""^(الحلقة|حلقة|الجزء)\s*[\d٠-٩]+$""")
    }
}

/**
 * How a show's episode names and pictures are lined up with TVmaze's and TMDB's (chosen per show from an episode's
 * menu): the automatic matching, counted on in order whatever the seasons, as Cinemana numbers them, or none.
 */
enum class EpisodeNames { AUTOMATIC, IN_ORDER, AS_NUMBERED, OFF }

/** A show's episodes on TMDB, by "season:episode": lengths (minutes), English names, pictures. */
class TmdbEpisodes(val minutes: Map<String, Int>, val names: Map<String, String>, val stills: Map<String, String>)
