package com.cinematv.app.data.repo

import com.cinematv.app.attempt
import com.cinematv.app.data.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Titles like one (its genres, its franchise, what this account watched), and "because you watched". */
class Recommendations internal constructor(
    private val net: Network,
    private val stores: Stores,
    private val catalog: Catalog,
    private val library: Library,
) {
    private val api get() = net.cinemana
    private suspend fun level() = stores.contentLevel()

    private val similarCache = BoundedCache<String, List<Video>>(80)

    /**
     * "More like this". Candidates come from four places — Shabakaty's own recommendations, the
     * same franchise, the same director, and top-rated titles in the same genres — then each one is
     * scored. A title must share at least one genre and be the same type (series with series,
     * movies with movies); sequels of the same franchise always qualify. Things already watched are
     * left out. Fewer than 3 good matches → empty (the row is hidden).
     */
    suspend fun similar(v: Video, limit: Int = 20): List<Video> {
        val showId = v.showId
        similarCache[showId]?.let { return it.take(limit) }
        val src = if (v.id == showId) v else attempt { catalog.info(showId) }.getOrDefault(v)
        val result = withTimeoutOrNull(20_000) { buildSimilar(src) } ?: return emptyList()
        if (result.isNotEmpty()) similarCache[showId] = result
        return result.take(limit)
    }

    private suspend fun buildSimilar(src: Video): List<Video> = coroutineScope {
        val lvl = level()
        val srcId = src.showId
        val series = src.isSeries
        val type = if (series) "series" else "movies"
        val years = "1900," + (java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1)
        val srcGenres = src.genres.map { it.lowercase() }.toSet()
        val core = franchiseCore(src.title(false))

        val shabakaty = async {
            listOrNone {
                net.cinemana.recommendations(Endpoints.RECOMMEND, RecommendationsRequest(srcId, src.enTitle.orEmpty())).recommendations.orEmpty()
            }
        }
        val franchise = async {
            if (core.length < 4) emptyList() else listOrNone { Behind.ask { api.search(core, null, type, years, 0, lvl) } }
                .filter { franchiseCore(it.title(false)) == core }
        }
        val director = async {
            src.directors.mapNotNull { it.id }.take(2).flatMap { id -> listOrNone { listOf(Behind.ask { api.staff(id, lvl) }) }.flatMap { it.items.orEmpty() } }
        }
        val byGenre = async {
            src.genreIds.take(2).map { g -> async { listOrNone { Behind.ask { api.search(null, null, type, years, 0, lvl, g) } } } }.flatMap { it.await() }
        }
        val watched = async {
            val server = attempt { library.watchedServer() }.getOrDefault(emptyList()).map { it.showId }
            val local = attempt { stores.historyLog.first().keys }.getOrDefault(emptySet())
            (server + local).toHashSet()
        }

        val fromShabakaty = shabakaty.await().map { it.showId }.toHashSet()
        val fromFranchise = franchise.await().map { it.showId }.toHashSet()
        val fromDirector = director.await().map { it.showId }.toHashSet()
        val genreList = byGenre.await()
        val fromGenre = genreList.map { it.showId }.toHashSet()
        val seen = watched.await()

        val candidates = (franchise.await() + shabakaty.await() + director.await() + genreList)
            .filter { !it.nb.isNullOrBlank() && it.showId != srcId && it.id != srcId }
            .distinctBy { it.showId }
            .filter { it.showId !in seen && it.id !in seen }
            .take(60)

        // Candidates without genre information get their details (in parallel, cached, capped).
        val needInfo = candidates.filter { (it.genres.isEmpty() && it.showId !in fromGenre) || it.id != it.showId }.take(24)
        val filled = needInfo.map { c -> async { c.showId to attempt { Behind.ask { catalog.info(c.showId) } }.getOrNull() } }
            .associate { it.await() }
        val full = candidates.map { c -> filled[c.showId] ?: c }.filter { it.id == it.showId }   // shows, not single episodes

        val srcYear = src.year?.toIntOrNull()
        val srcActors = src.cast.filter { it.role == "Actor" }.map { it.name.lowercase() }.toSet()
        val srcDirectors = src.directors.map { it.name.lowercase() }.toSet()

        full.mapNotNull { c ->
            val isFranchise = c.showId in fromFranchise
            val sameType = c.isSeries == series || (series && c.isEpisode)
            if (!isFranchise && !sameType) return@mapNotNull null
            val g = c.genres.map { it.lowercase() }.toSet()
            val shared = if (c.showId in fromGenre && g.isEmpty()) 1 else g.intersect(srcGenres).size
            if (!isFranchise && srcGenres.isNotEmpty() && shared == 0) return@mapNotNull null
            var score = 0.0
            if (srcGenres.isNotEmpty()) score += 4.0 * shared / srcGenres.size
            if (isFranchise) score += 6.0
            val sameDirector = c.showId in fromDirector || c.directors.any { it.name.lowercase() in srcDirectors }
            if (sameDirector) score += 2.0
            if (c.showId in fromShabakaty) score += 1.5
            score += (c.stars?.toDoubleOrNull() ?: 0.0) / 10.0 * 1.5
            val y = c.year?.toIntOrNull()
            if (srcYear != null && y != null) {
                val d = kotlin.math.abs(srcYear - y)
                score += when { d <= 5 -> 1.0; d <= 10 -> 0.5; d > 25 -> -1.0; else -> 0.0 }
            }
            val sharedActors = c.cast.count { it.role == "Actor" && it.name.lowercase() in srcActors }
            score += minOf(sharedActors * 0.5, 1.5)
            c to score
        }.sortedByDescending { it.second }.map { it.first }.let { if (it.size >= 3) it.take(20) else emptyList() }
    }

    /** "The Conjuring 2: …" → "conjuring". Only exact core matches count as the same franchise. */
    private fun franchiseCore(title: String): String {
        var t = title.lowercase().trim()
        t = t.substringBefore(':').substringBefore(" - ").trim()
        t = t.removePrefix("the ").trim()
        t = t.replace(PART_AT_END, "").trim()
        t = t.replace(NUMBER_AT_END, "").trim()
        return t
    }

    /** "Because you watched …" rows for Home: up to two recent titles with at least 3 good matches. */
    suspend fun becauseYouWatched(history: List<WatchedItem>): List<Pair<Video, List<Video>>> {
        val out = mutableListOf<Pair<Video, List<Video>>>()
        for (item in history.distinctBy { it.showId }.take(4)) {
            if (out.size >= 2) break
            val show = attempt { catalog.info(item.showId) }.getOrNull() ?: continue
            val recs = attempt { similar(show, 15) }.getOrDefault(emptyList())
            if (recs.size >= 3) out += show to recs
        }
        return out
    }

    /** The titles found like others (search finds them at once). */
    internal fun knownTitles(): List<Video> = buildList { similarCache.values.forEach(::addAll) }
}

private val PART_AT_END = Regex("""\b(part|chapter|season|vol\.?|volume)\s*\w+$""")
private val NUMBER_AT_END = Regex("""\s+(\d+|[ivx]+)$""")
