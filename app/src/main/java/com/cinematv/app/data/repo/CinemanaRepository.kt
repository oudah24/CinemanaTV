package com.cinematv.app.data.repo

import com.cinematv.app.data.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first

/** id = the list id the official app uses for "See all" (first item's list_id, falling back to groupsID). */
data class Row(val id: String, val title: String, val items: List<Video>, val pageable: Boolean = false, val wide: Boolean = false)

/** One card in History / Recently watched. `video` is the newest watched item of that show (or the movie). */
data class WatchedItem(val video: Video, val showId: String, val watchedAt: Long)

class CinemanaRepository(
    private val net: Network,
    private val stores: Stores,
    private val auth: AuthRepository,
) {
    private val api get() = net.cinemana
    private suspend fun level() = stores.currentSettings().parentalLevel

    private val infoCache = HashMap<String, Video>()
    /** Items shown in each home row, so "See all" is never empty even if the server returns nothing. */
    private val rowItems = HashMap<String, List<Video>>()

    suspend fun home(): List<Row> = coroutineScope {
        auth.ensureFresh()
        val s = stores.currentSettings()
        val banner = async { runCatching { api.banner(s.parentalLevel) }.getOrDefault(emptyList()) }
        val groups = async { runCatching { api.homeGroups(s.contentLang, s.parentalLevel).groups }.getOrNull().orEmpty() }
        val rows = mutableListOf<Row>()
        banner.await().takeIf { it.isNotEmpty() }?.let { rows += Row("banner", "Featured", it, wide = true) }
        groups.await().forEach { g ->
            val items = g.content.orEmpty().filter { !it.nb.isNullOrBlank() }
            val listId = items.firstNotNullOfOrNull { it.listId?.takeIf { l -> l.isNotBlank() && l != "0" } } ?: g.groupsID.orEmpty()
            // every row gets "See all"; the page falls back to the row's own items if the server has nothing more
            if (items.isNotEmpty()) {
                rows += Row(listId, g.title.orEmpty(), items, pageable = listId.isNotBlank())
                rowItems[listId] = items
            }
        }
        if (rows.isEmpty()) throw IllegalStateException("Couldn't load Cinemana. Check your connection (the service is only reachable from some networks).")
        rows
    }

    /**
     * "See all" for a home row, exactly like the official app: videoListPagination with the row's
     * list_id, pages from 0, 12 per page. Collections that don't page fall back to getCollection.
     */
    suspend fun groupPage(listId: String, page: Int): List<Video> {
        val lvl = level()
        val paged = safe { api.groupPage(listId, lvl, "12", page) }
        if (paged.isNotEmpty() || page > 0) return paged
        val collection = safe { api.collection(listId, lvl).flatMap { it.content.orEmpty() } }
        if (collection.isNotEmpty()) return collection
        return rowItems[listId].orEmpty()
    }

    /** kind: "1" movies, "2" series. */
    /**
     * "All" uses video/V/2 exactly like the official app. A genre runs every request shape the
     * official app uses for genres (video/V/2 by category, per-language variants of the category,
     * and AdvancedSearch by category_id) and merges the results.
     */
    /**
     * Genre pages, based on what the server actually answers (verified on device):
     *  - movies: only AdvancedSearch with category_id returns results
     *  - series: video/V/2 by categoryNb (AdvancedSearch merged in as a safety net)
     */
    suspend fun browse(kind: String, category: String, page: Int, sort: SortOption = SortOption.ADDED): List<Video> = coroutineScope {
        val lvl = level()
        if (category.isBlank() || category == "0") {
            return@coroutineScope api.browse("", kind, "", "30", page.toString(), lvl, sort.server)
        }
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val type = if (kind == "2") "series" else "movies"
        // AdvancedSearch can't sort on the server: when a sort is chosen, fetch 3 pages per step
        // and sort them here so each loaded block is in order.
        val span = if (sort == SortOption.ADDED) 1 else 3
        val searches = (0 until span).map { k ->
            async { safe { api.search(null, null, type, "1900,${year + 1}", page * span + k, lvl, category) } }
        }
        val listing = if (kind == "2") async { safe { api.browse(category, kind, "", "30", page.toString(), lvl, sort.server) } } else null
        val merged = (searches.flatMap { it.await() } + (listing?.await() ?: emptyList())).distinctBy { it.id }
        sort.local(merged)
    }

    /** Like runCatching, but lets coroutine cancellation through (so stale loads can't post "empty"). */
    private suspend fun <T> safe(block: suspend () -> List<T>): List<T> =
        try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }

    /** Genres, biggest first (the server lists tiny niche tags before Action, Drama, …). */
    suspend fun categories(): List<Category> =
        runCatching { api.categories() }.getOrDefault(emptyList())
            .sortedByDescending { c -> c.langs.sumOf { it.langFreq?.toLongOrNull() ?: 0L } }

    /**
     * Runs the official AdvancedSearch for movies and series plus the title-search
     * endpoint in parallel, then merges: exact/starts-with title matches first.
     */
    /** type: "all" | "movies" | "series" */
    suspend fun search(query: String, type: String = "all"): List<Video> = coroutineScope {
        val lvl = level()
        val years = "1900," + (java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1)
        val movies = type != "series"
        val series = type != "movies"
        val calls = buildList {
            if (movies) {
                add(async { safe { api.search(query, null, "movies", years, 0, lvl) } })
                add(async { safe { api.titleSearch("1", query) } })
                add(async { safe { api.search(null, query, "movies", years, 0, lvl) } })   // by actor / director
            }
            if (series) {
                add(async { safe { api.search(query, null, "series", years, 0, lvl) } })
                add(async { safe { api.titleSearch("2", query) } })
            }
        }
        val all = calls.flatMap { it.await() }.filter { !it.nb.isNullOrBlank() }.distinctBy { it.id }
            .filter { v -> when (type) { "movies" -> !v.isSeries; "series" -> v.isSeries || v.episodeNo > 0; else -> true } }
        val q = query.trim().lowercase()
        fun score(v: Video): Int {
            val titles = listOf(v.title(false), v.title(true), v.enTitle.orEmpty(), v.arTitle.orEmpty()).map { it.lowercase() }
            return when {
                titles.any { it == q } -> 0
                titles.any { it.startsWith(q) } -> 1
                titles.any { it.contains(q) } -> 2
                else -> 3
            }
        }
        all.sortedBy { score(it) }
    }

    suspend fun info(id: String, force: Boolean = false): Video {
        if (!force) infoCache[id]?.let { return it }
        return api.videoInfo(id).also { infoCache[id] = it }
    }

    /** All episodes of a series, sorted by season / episode. */
    suspend fun episodes(rootId: String): List<Video> =
        api.seasons(rootId)
            .filter { !it.nb.isNullOrBlank() }
            .sortedWith(compareBy({ it.seasonNo }, { it.episodeNo }))

    /** Streams for a video, best quality first. */
    suspend fun streams(id: String): List<TranscodedFile> =
        api.transcodedFiles(id).filter { !it.videoUrl.isNullOrBlank() }.sortedByDescending { it.height }

    // ---------------- user lists (server side) ----------------
    private fun userId(): String? = stores.cachedSession?.userId?.takeIf { it.isNotBlank() }

    suspend fun userList(kind: UserListKind, maxPages: Int = 5): List<Video> {
        val uid = userId() ?: return emptyList()
        auth.ensureFresh()
        val out = LinkedHashMap<String, Video>()
        for (page in 0 until maxPages) {
            val items = safe { api.userList(page.toString(), uid, kind.code).data.orEmpty() }
            val before = out.size
            items.forEach { v -> v.nb?.let { out.putIfAbsent(it, v) } }
            if (items.isEmpty() || out.size == before) break
        }
        return out.values.toList()
    }

    suspend fun addTo(kind: UserListKind, videoId: String): Boolean {
        val uid = userId() ?: return false
        return runCatching { api.addToList(uid, videoId, kind.code); true }.getOrDefault(false)
    }

    suspend fun removeFrom(kind: UserListKind, videoId: String): Boolean {
        val uid = userId() ?: return false
        return runCatching { api.removeFromList(uid, videoId, kind.code); true }.getOrDefault(false)
    }

    suspend fun isInList(kind: UserListKind, videoId: String): Boolean =
        userList(kind, maxPages = 3).any { it.nb == videoId }

    // ---------------- history: server + this TV, newest first ----------------
    /**
     * Everything watched, newest first. Items played on this TV are ordered by when they were
     * played here; the rest follow in the server's order. Works even if the server log failed.
     */
    suspend fun watchHistory(): List<WatchedItem> {
        val server = if (userId() != null) userList(UserListKind.WATCHED, maxPages = 25) else emptyList()
        val log = stores.historyLog.first()
        val progress = stores.progress.first().filterValues { !it.upNext && it.durationMs > 0 }
        val byId = server.associateBy { it.id }
        val localTimes = HashMap<String, Long>()
        log.forEach { (id, t) -> localTimes[id] = maxOf(localTimes[id] ?: 0, t) }
        progress.forEach { (id, e) -> localTimes[id] = maxOf(localTimes[id] ?: 0, e.updatedAt) }
        val local = localTimes.entries.sortedByDescending { it.value }.mapNotNull { (id, t) ->
            val v = byId[id] ?: progress[id]?.let { videoFromProgress(it) } ?: return@mapNotNull null
            WatchedItem(v, v.showId, t)
        }
        val seen = local.map { it.video.id }.toHashSet()
        val rest = server.filter { it.id !in seen }.map { WatchedItem(it, it.showId, 0L) }
        return local + rest
    }

    private fun videoFromProgress(e: ProgressEntry) = Video(
        nb = e.videoId, enTitle = e.title, imgObjUrl = e.image,
        kind = if (e.seriesId != null) "2" else "1", rootSeries = e.seriesId,
        season = e.season.takeIf { it > 0 }?.toString(), episodeNummer = e.episode.takeIf { it > 0 }?.toString(),
    )

    /** One card per show (newest episode of each), movies as they are. */
    fun groupByShow(items: List<WatchedItem>): List<WatchedItem> = items.distinctBy { it.showId }

    /** Logs a play to the Cinemana history, retrying until the server accepts it. */
    suspend fun logWatched(videoId: String) {
        stores.logWatched(videoId)
        val uid = userId() ?: return
        var wait = 2_000L
        repeat(6) {
            val ok = try { api.addToList(uid, videoId, UserListKind.WATCHED.code); true }
                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }
            if (ok) return
            kotlinx.coroutines.delay(wait); wait = (wait * 2).coerceAtMost(60_000)
        }
    }

    // ---------------- people & recommendations ----------------
    suspend fun person(id: String): StaffPage = api.staff(id, level())

    /** Shabakaty's own recommendations; empty (row hidden) unless there are at least 3 real titles. */
    suspend fun similar(v: Video): List<Video> {
        val id = v.showId
        val list = safe {
            net.cinemana.recommendations(Endpoints.RECOMMEND, RecommendationsRequest(id, v.enTitle.orEmpty())).recommendations.orEmpty()
        }.filter { !it.nb.isNullOrBlank() && it.id != id && it.showId != id }.distinctBy { it.showId }
        return if (list.size >= 3) list.take(20) else emptyList()
    }

    // ---------------- new season / new episode alerts ----------------
    /** Called when the last available episode of a show has been watched. */
    suspend fun rememberFinishedShow(showId: String, title: String, image: String?, lastEpisodeId: String, count: Int) {
        stores.updateSeriesWatch(showId) { SeriesWatch(showId, title, image, lastEpisodeId, count, checkedAt = System.currentTimeMillis()) }
    }

    /** Checks finished shows (at most every 6 hours each) for episodes added since. */
    suspend fun checkNewEpisodes() {
        val now = System.currentTimeMillis()
        val due = stores.seriesWatch.first().values
            .filter { it.newEpisodeId == null && now - it.checkedAt > 6 * 3600_000L }
            .sortedByDescending { it.checkedAt }.take(12)
        for (w in due) {
            val eps = safe { episodes(w.seriesId) }
            if (eps.isEmpty()) continue
            val idx = eps.indexOfFirst { it.id == w.lastEpisodeId }
            val next = if (idx >= 0) eps.getOrNull(idx + 1) else null
            val last = eps.getOrNull(idx)
            stores.updateSeriesWatch(w.seriesId) { cur ->
                val c = cur ?: return@updateSeriesWatch null
                if (next != null && eps.size > c.episodeCount) c.copy(
                    newEpisodeId = next.id, newSeason = next.seasonNo > (last?.seasonNo ?: 0),
                    newSeasonNo = next.seasonNo, newEpisodeNo = next.episodeNo, checkedAt = now,
                ) else c.copy(checkedAt = now, episodeCount = eps.size)
            }
        }
    }

    /** Once the new episode is played, the alert is cleared. */
    suspend fun clearNewEpisode(videoId: String) {
        stores.seriesWatch.first().values.filter { it.newEpisodeId == videoId }.forEach { stores.updateSeriesWatch(it.seriesId) { null } }
    }
}
